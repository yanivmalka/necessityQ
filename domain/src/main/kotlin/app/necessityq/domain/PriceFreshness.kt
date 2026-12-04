package app.necessityq.domain

/** How old a branch's price data is. The server refreshes tracked branches daily, so a few days old means something is wrong. */
object PriceFreshness {
    const val STALE_DAYS = 3L
    private const val DAY = 86_400_000L

    fun days(updatedAtMillis: Long, nowMillis: Long): Long = ((nowMillis - updatedAtMillis) / DAY).coerceAtLeast(0)

    fun isStale(updatedAtMillis: Long?, nowMillis: Long): Boolean = updatedAtMillis == null || days(updatedAtMillis, nowMillis) >= STALE_DAYS

    fun label(updatedAtMillis: Long?, nowMillis: Long): String {
        if (updatedAtMillis == null) return "המחירים עדיין לא נטענו"
        return when (val d = days(updatedAtMillis, nowMillis)) {
            0L -> "המחירים מהיום"
            1L -> "המחירים מאתמול"
            else -> "המחירים מלפני $d ימים"
        }
    }
}
