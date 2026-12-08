package app.necessityq.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.necessityq.BuildConfig
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.ads.mediation.admob.AdMobAdapter
import kotlin.concurrent.thread

/**
 * Whether the household has the "no ads" subscription. For now always false: Google Play Billing (ROADMAP 0.6) will
 * set it, and the banner (real or sample) is then not shown at all.
 */
object AdsFree {
    var active by mutableStateOf(false)
}

/** How ads are requested for this household ([app.necessityq.domain.AdAudience]); set from the family profiles. */
object AdsAudience {
    var current by mutableStateOf(app.necessityq.domain.AdAudience.ADULTS)
        private set

    fun update(audience: app.necessityq.domain.AdAudience) {
        if (audience == current) return
        current = audience
        val rating = when (audience.maxRating) {
            app.necessityq.domain.AdAudience.MaxRating.G -> RequestConfiguration.MAX_AD_CONTENT_RATING_G
            app.necessityq.domain.AdAudience.MaxRating.PG -> RequestConfiguration.MAX_AD_CONTENT_RATING_PG
            app.necessityq.domain.AdAudience.MaxRating.T -> RequestConfiguration.MAX_AD_CONTENT_RATING_T
            app.necessityq.domain.AdAudience.MaxRating.MA -> RequestConfiguration.MAX_AD_CONTENT_RATING_MA
        }
        runCatching {
            MobileAds.setRequestConfiguration(
                MobileAds.getRequestConfiguration().toBuilder().setMaxAdContentRating(rating).build(),
            )
        }
    }

    /** An ad request in step with [current]: "npa" asks AdMob for an ad that is not personalized. */
    fun request(): AdRequest {
        val builder = AdRequest.Builder()
        if (current.nonPersonalized) {
            builder.addNetworkExtrasBundle(AdMobAdapter::class.java, android.os.Bundle().apply { putString("npa", "1") })
        }
        return builder.build()
    }
}

/** Stands where an ad would be while there is no real one (no consent yet, or none came): a sample, with the way to remove ads. */
@Composable
private fun SampleAd(underStatusBar: Boolean = true) {
    var info by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
            .then(if (underStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant).heightIn(min = 50.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("מודעה לדוגמה", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { info = true }) { Text("בלי פרסומות") }
    }
    if (info) NoAdsDialog(onDismiss = { info = false })
}

/** The "בלי פרסומות" plans from Google Play, one tap each to buy; a build Play does not know says where to get it. */
@Composable
fun NoAdsDialog(onDismiss: () -> Unit) {
    val activity = LocalContext.current.let { c ->
        var x: Context? = c
        while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext
        x as? android.app.Activity
    }
    val plans = app.necessityq.platform.Billing.plans
    val ready = app.necessityq.platform.Billing.ready
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("מנוי בלי פרסומות") },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("המנוי מסיר את המודעות בכל הטלפונים של חשבון Google שלכם.")
                when {
                    !ready -> Text("טוען את המחירים מ-Google Play…", style = MaterialTheme.typography.bodySmall)
                    plans.isEmpty() -> Text(
                        "המנוי זמין בגרסה של האפליקציה מחנות Google Play.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> plans.forEach { plan ->
                        androidx.compose.material3.OutlinedButton(
                            onClick = { if (activity != null) { app.necessityq.platform.Billing.buy(activity, plan); onDismiss() } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            androidx.compose.foundation.layout.Column {
                                Text(plan.label)
                                plan.trialLabel?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("סגירה") } },
    )
}

/** True once [initAds] has warmed up the WebView and started the SDK; until then the banner shows the sample. */
object AdsStarted {
    var ready by mutableStateOf(false)
}

/**
 * Starts the ads SDK off the main thread (as Google recommends); called once, after the consent allows ads.
 *
 * The ads SDK builds its first WebView on the main thread, and the first WebView in the app is slow (a freeze of
 * ~0.7 s was reported in 0.8.24). So: wait until the screen is drawn and the main thread is idle, load the WebView
 * code on a background thread first (WebSettings.getDefaultUserAgent loads the WebView provider), and only then start
 * the SDK and let the banner build its AdView.
 */
fun initAds(context: Context) {
    val app = context.applicationContext
    val main = android.os.Handler(android.os.Looper.getMainLooper())
    main.postDelayed({
        android.os.Looper.myQueue().addIdleHandler {
            thread(name = "ads-init") {
                runCatching { android.webkit.WebSettings.getDefaultUserAgent(app) }
                MobileAds.initialize(app) { main.post { AdsStarted.ready = true } }
            }
            false
        }
    }, ADS_START_DELAY_MS)
}

/** How long after the consent the ads start: the first screens are drawn and the first taps answered before it. */
private const val ADS_START_DELAY_MS = 2_000L

/**
 * The ad banner at the top of the screens (ROADMAP 0.6). It sits under the status bar and above the page's own title bar,
 * so it is a full bar's height away from the back arrow and the buttons (Google's rule against accidental taps).
 * An adaptive banner of the screen's width; the space is reserved while it loads, and given back if no ad comes.
 */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    // a subscriber sees no ads; no consent yet (or refused): a sample stands in, and nothing is requested
    if (AdsFree.active) return
    if (!AdsConsent.canRequestAds || !AdsStarted.ready) { SampleAd(); return }
    val context = LocalContext.current
    BoxWithConstraints(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        val width = maxWidth.value.toInt().coerceAtLeast(320)
        val size = remember(width) { AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, width) }
        var failed by remember { mutableStateOf(false) }
        val audience = AdsAudience.current
        val view = remember(size, audience) {
            AdView(context).apply {
                setAdSize(size)
                adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                adListener = object : AdListener() {
                    override fun onAdLoaded() { failed = false }
                    override fun onAdFailedToLoad(error: LoadAdError) { failed = true }
                }
                loadAd(AdsAudience.request())
            }
        }
        DisposableEffect(view) {
            view.resume()
            onDispose { view.destroy() }
        }
        // no ad came: the sample takes its place
        if (failed) SampleAd(underStatusBar = false)
        AndroidView(
            factory = { view },
            modifier = Modifier.fillMaxWidth().height(if (failed) 0.dp else size.height.dp),
        )
    }
}
