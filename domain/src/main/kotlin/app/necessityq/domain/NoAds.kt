package app.necessityq.domain

/**
 * The "בלי פרסומות" subscription (ROADMAP 0.6, Google Play Billing). The products are set up in the Play Console:
 * one subscription [SUBSCRIPTION] with the base plans [MONTHLY] and [YEARLY] (and a free trial offer, when there is
 * one), and the one-time purchase [LIFETIME]. Prices come from Play, in the user's currency; nothing is priced here.
 */
object NoAds {
    const val SUBSCRIPTION = "no_ads"
    const val MONTHLY = "monthly"
    const val YEARLY = "yearly"
    const val LIFETIME = "no_ads_lifetime"

    /** One way to buy it, as shown: "₪7.90 לחודש", with "שבוע ניסיון חינם" when the offer starts free. */
    data class Plan(
        val id: String,
        val price: String,
        /** The ISO-8601 billing period of the price ("P1M", "P1Y"); null for the one-time purchase. */
        val period: String?,
        /** The ISO-8601 period of a free start ("P1W"), or null. */
        val freeTrial: String? = null,
    ) {
        val label: String get() = when (period) {
            null -> "$price, פעם אחת (כל עוד השירות פועל)"
            else -> "$price ${per(period)}"
        }
        val trialLabel: String? get() = freeTrial?.let { "${span(it)} ניסיון חינם" }
    }

    /** "לחודש", "לשנה", "לשבוע", "ל-3 חודשים". */
    fun per(period: String): String {
        val (n, unit) = parse(period) ?: return ""
        val word = when (unit) {
            'D' -> if (n == 1) "יום" else "$n ימים"
            'W' -> if (n == 1) "שבוע" else "$n שבועות"
            'M' -> if (n == 1) "חודש" else "$n חודשים"
            else -> if (n == 1) "שנה" else "$n שנים"
        }
        return if (n == 1) "ל$word" else "ל-$word"
    }

    /** "שבוע", "שבועיים", "חודש", "3 ימים". */
    fun span(period: String): String {
        val (n, unit) = parse(period) ?: return ""
        return when (unit) {
            'D' -> if (n == 1) "יום" else if (n == 2) "יומיים" else "$n ימים"
            'W' -> if (n == 1) "שבוע" else if (n == 2) "שבועיים" else "$n שבועות"
            'M' -> if (n == 1) "חודש" else if (n == 2) "חודשיים" else "$n חודשים"
            else -> if (n == 1) "שנה" else if (n == 2) "שנתיים" else "$n שנים"
        }
    }

    /** Monthly first, then yearly, then any other subscription plan, then the one-time purchase. */
    fun ordered(plans: List<Plan>): List<Plan> = plans.sortedBy {
        when (it.id) { MONTHLY -> 0; YEARLY -> 1; LIFETIME -> 3; else -> 2 }
    }

    private fun parse(period: String): Pair<Int, Char>? {
        val m = Regex("^P(\\d+)([DWMY])$").find(period.trim().uppercase()) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2][0]
    }
}
