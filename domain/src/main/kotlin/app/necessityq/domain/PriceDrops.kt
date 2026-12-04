package app.necessityq.domain

import java.time.LocalDate

/** A product whose price at a branch went down recently: [previous] → [price], since [since] (ISO day). */
data class PriceDrop(val product: BranchProduct, val previous: Double, val price: Double, val since: String) {
    val amount: Double get() = previous - price
    val percent: Double get() = amount / previous
    val label: String get() = "ירד ב-${PriceComparisons.percent(percent)}, מ-${PriceData.formatPrice(previous)} ל-${PriceData.formatPrice(price)}"
}

/**
 * Price-drop detection from the price history the pipeline keeps ([BranchProduct.history] gets a point only when
 * the price changes, so its last point is the day the current price began).
 */
object PriceDrops {
    const val MIN_PERCENT = 0.05
    const val MIN_SHEKELS = 0.5
    const val RECENT_DAYS = 7L

    /**
     * The drop of [p] when its current price began within [recentDays] before [today] (ISO day) and is lower than
     * the one before it by at least [minPercent] and [minShekels]; otherwise null. Needs a price before the current.
     */
    fun of(
        p: BranchProduct,
        today: String,
        recentDays: Long = RECENT_DAYS,
        minPercent: Double = MIN_PERCENT,
        minShekels: Double = MIN_SHEKELS,
    ): PriceDrop? {
        val h = p.history
        if (h.size < 2) return null
        val (since, now) = h.last()
        val (_, before) = h[h.size - 2]
        if (kotlin.math.abs(now - p.price) >= 0.005 || before <= 0) return null
        val age = days(today, since) ?: return null
        if (age < 0 || age > recentDays) return null
        val gap = before - now
        if (gap < minShekels - 0.005 || gap / before < minPercent - 1e-9) return null
        return PriceDrop(p, before, now, since)
    }

    /** Drops among [products], biggest percentage first, those of [sinceExclusive] (an ISO day already told) left out. */
    fun among(products: List<BranchProduct>, today: String, sinceExclusive: String? = null): List<PriceDrop> =
        products.mapNotNull { of(it, today) }
            .filter { sinceExclusive == null || it.since > sinceExclusive }
            .sortedByDescending { it.percent }

    private fun days(today: String, day: String): Long? = runCatching {
        java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(day), LocalDate.parse(today))
    }.getOrNull()
}
