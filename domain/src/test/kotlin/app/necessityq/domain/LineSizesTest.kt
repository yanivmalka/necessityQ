package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LineSizesTest {
    private fun milk(code: String, name: String, brand: String, price: Double) =
        BranchProduct(code, name, brand, null, "", false, false, price, null, "2026-12-01", price, price)

    private val index = ProductIndex("b", 0L, listOf(
        milk("tara2", "חלב 3% 2 ליטר", "טרה", 14.4),
        milk("tnuva1", "חלב 3% 1 ליטר", "תנובה", 7.1),
        milk("tara1", "חלב 3% 1 ליטר", "טרה", 7.3),
    ))

    private fun line(packSize: Quantity?) = ListLine(
        id = "l", itemId = ItemIdentity.fromText("חלב").id, name = "חלב", variant = null, category = Category.DAIRY,
        quantity = Quantity(3.0, QuantityUnit.LITER), note = null, status = LineStatus.NEEDED, source = LineSource.MANUAL,
        addedBy = "u", addedAtMillis = 0L, updatedAtMillis = 0L, packSize = packSize,
    )

    @Test
    fun `a line in its own size is priced by a product of that size, of the household's brand first (#170)`() {
        assertEquals("tara1", LineSizes.preferredCode(index, line(Quantity(1.0, QuantityUnit.LITER)), "tara2"))
        // with no product chosen, the cheapest of that size
        assertEquals("tnuva1", LineSizes.preferredCode(index, line(Quantity(1.0, QuantityUnit.LITER)), null))
        // the household's product when it is of the line's size, or the line has no size of its own
        assertEquals("tara2", LineSizes.preferredCode(index, line(Quantity(2.0, QuantityUnit.LITER)), "tara2"))
        assertEquals("tara2", LineSizes.preferredCode(index, line(null), "tara2"))
        // no product of that size at the branch: priced by the item's range
        assertEquals(null, LineSizes.preferredCode(index, line(Quantity(1.5, QuantityUnit.LITER)), "tara2"))
    }
}
