package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ListWidgetTextTest {
    private fun line(id: String, text: String, status: LineStatus = LineStatus.NEEDED, missing: Boolean = false, at: Long = 0): ListLine {
        val i = ItemIdentity.fromText(text)
        return ListLine(id, i.id, i.name, i.variant, i.category, null, null, status, LineSource.MANUAL, "u", at, at, missing = missing)
    }

    @Test fun `the widget shows the count and the first items, missing first`() {
        assertEquals("הרשימה ריקה", ListWidgetText.of(listOf(line("b", "לחם", LineStatus.BOUGHT))).title)
        val many = (1..8).map { line("l$it", "מוצר $it", at = it.toLong()) } + line("m", "חלב", missing = true, at = 100)
        val text = ListWidgetText.of(many)
        assertEquals("9 פריטים ברשימה", text.title)
        val rows = text.items.lines()
        assertEquals("❗ חלב", rows.first())
        assertEquals(ListWidgetText.SHOWN + 1, rows.size)
        assertEquals("ועוד 3", rows.last())
    }
}
