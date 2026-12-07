package app.necessityq.domain

/** What the home-screen widget shows: a title with the count, and the first items, one per line. */
data class ListWidgetText(val title: String, val items: String) {
    companion object {
        const val SHOWN = 6

        /** From the list's lines: the ones still needed, missing ones first, then in the list's order. */
        fun of(lines: List<ListLine>): ListWidgetText {
            val needed = lines.filter { it.status == LineStatus.NEEDED }
            if (needed.isEmpty()) return ListWidgetText("הרשימה ריקה", "אין מה לקנות כרגע")
            val ordered = needed.sortedWith(compareBy({ !it.missing }, { it.category.order }, { if (it.position != 0L) it.position else it.addedAtMillis }))
            val shown = ordered.take(SHOWN).map { l ->
                (if (l.missing) "❗ " else "• ") + l.displayName + (l.quantity?.let { " · ${it.format()}" } ?: "")
            }
            val more = needed.size - shown.size
            val title = if (needed.size == 1) "פריט אחד ברשימה" else "${needed.size} פריטים ברשימה"
            return ListWidgetText(title, (shown + listOfNotNull(if (more > 0) "ועוד $more" else null)).joinToString("\n"))
        }
    }
}
