package app.necessityq.platform

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.necessityq.domain.NoAds
import app.necessityq.ui.AdsFree
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * The "בלי פרסומות" subscription through Google Play Billing (ROADMAP 0.6; products in [NoAds]). It sets
 * [AdsFree.active] from the purchases of the phone's Google account, so the ads go away on every phone of that account.
 * Started once from the main activity ([start]); the plans offered come from Play ([plans]), and are empty in a build
 * that Play does not know (the APK from GitHub), which then says the subscription comes with the store version.
 */
object Billing {
    /** The ways to buy, from Play, in the user's currency; empty until Play answers or when it offers none. */
    var plans by mutableStateOf<List<NoAds.Plan>>(emptyList())
        private set
    /** Whether Play answered (so an empty [plans] means none, not "not yet"). */
    var ready by mutableStateOf(false)
        private set

    private var client: BillingClient? = null
    private val details = mutableMapOf<String, Pair<ProductDetails, String?>>()

    private val listener = PurchasesUpdatedListener { result, purchases ->
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) handle(purchases)
        else if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) refreshPurchases()
    }

    fun start(context: Context) {
        if (client != null) return
        val c = BillingClient.newBuilder(context.applicationContext)
            .setListener(listener)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
        client = c
        connect(c)
    }

    private fun connect(c: BillingClient) {
        runCatching {
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode != BillingClient.BillingResponseCode.OK) { ready = true; return }
                    refreshPurchases()
                    loadPlans()
                }

                // the next start or purchase connects again
                override fun onBillingServiceDisconnected() {}
            })
        }.onFailure { ready = true }
    }

    /** What the account already owns: a subscription that is on, or the one-time purchase. */
    fun refreshPurchases() {
        val c = client ?: return
        if (!c.isReady) { connect(c); return }
        var owned = false
        var answered = 0
        fun done(list: List<Purchase>) {
            if (list.any { it.purchaseState == Purchase.PurchaseState.PURCHASED }) owned = true
            handle(list)
            if (++answered == 2) AdsFree.active = owned
        }
        c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { _, list -> done(list) }
        c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, list -> done(list) }
    }

    private fun loadPlans() {
        val c = client ?: return
        val found = mutableListOf<NoAds.Plan>()
        var answered = 0
        fun done() {
            if (++answered == 2) { plans = NoAds.ordered(found.toList()); ready = true }
        }
        fun query(type: String, id: String, read: (ProductDetails) -> Unit) {
            val params = QueryProductDetailsParams.newBuilder().setProductList(
                listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type).build()),
            ).build()
            c.queryProductDetailsAsync(params) { _, result ->
                synchronized(found) { result.productDetailsList.forEach(read) }
                done()
            }
        }
        query(BillingClient.ProductType.SUBS, NoAds.SUBSCRIPTION) { pd ->
            // one plan per base plan: its free-trial offer when there is one, else the base plan itself
            pd.subscriptionOfferDetails.orEmpty().groupBy { it.basePlanId }.forEach { (basePlan, offers) ->
                val offer = offers.firstOrNull { o -> o.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L } } ?: offers.first()
                val phases = offer.pricingPhases.pricingPhaseList
                val paid = phases.lastOrNull { it.priceAmountMicros > 0L } ?: return@forEach
                val trial = phases.firstOrNull { it.priceAmountMicros == 0L }?.billingPeriod
                details[basePlan] = pd to offer.offerToken
                found += NoAds.Plan(basePlan, paid.formattedPrice, paid.billingPeriod, trial)
            }
        }
        query(BillingClient.ProductType.INAPP, NoAds.LIFETIME) { pd ->
            @Suppress("DEPRECATION")
            val price = pd.oneTimePurchaseOfferDetails?.formattedPrice ?: return@query
            details[NoAds.LIFETIME] = pd to null
            found += NoAds.Plan(NoAds.LIFETIME, price, null)
        }
    }

    /** Opens Play's purchase sheet for [plan]; the answer comes back to the listener. */
    fun buy(activity: Activity, plan: NoAds.Plan) {
        val c = client ?: return
        val (pd, token) = details[plan.id] ?: return
        val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd)
            .apply { if (token != null) setOfferToken(token) }
            .build()
        c.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product)).build())
    }

    /** A purchase counts once paid; Play refunds one that is not acknowledged within three days. */
    private fun handle(purchases: List<Purchase>) {
        val c = client ?: return
        purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { p ->
            AdsFree.active = true
            if (!p.isAcknowledged) {
                c.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
            }
        }
    }
}
