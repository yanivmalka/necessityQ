package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductNamesTest {
    private fun product(code: String, name: String, brand: String = "") =
        BranchProduct(code, name, brand, null, "", false, false, 5.9, null, "2026-11-01", 5.9, 5.9)

    // how the price files write white cheese next to things that only look like it
    private val shelf = listOf(
        product("1", "גבינה לבנה 5% 250 גרם", "תנובה"),
        product("2", "גב' לבנה 9% 500 גר", "טרה"),
        product("3", "גב.לבנה 3% 250ג", "שטראוס"),
        product("4", "ג.לבנה 5%"),
        product("5", "גב' רכה 5% 250 גר"),
        product("6", "לבנה 5% 250 גרם", "תנובה"),
        product("7", "גבינה צהובה עמק 28%", "תנובה"),
        product("8", "גב' צהובה פרוסה 200 גר"),
        product("9", "חלב 3% 1 ליטר", "תנובה"),
        product("10", "בורקס גב' לבנה קפוא"),
    )

    @Test
    fun standardNamesOfAbbreviatedProducts() {
        assertEquals(listOf("גבינה לבנה"), ProductNames.standard("גב' לבנה 9% 500 גר"))
        assertEquals(listOf("גבינה לבנה"), ProductNames.standard("גב.לבנה 3% 250ג"))
        assertEquals(listOf("גבינה לבנה"), ProductNames.standard("ג.לבנה 5%"))
        assertEquals(listOf("גבינה צהובה"), ProductNames.standard("גב' צהובה פרוסה"))
        assertEquals(listOf("נייר טואלט"), ProductNames.standard("נ.טואלט 32 גלילים"))
        assertEquals(listOf("נייר כסף"), ProductNames.standard("רדיד אלומיניום 30 מטר"))
        // labneh is not white cheese, and apple purée is not tomato paste
        assertEquals(emptyList<String>(), ProductNames.standard("לבנה 5% 250 גרם"))
        assertEquals(emptyList<String>(), ProductNames.standard("רסק תפוחים"))
    }

    @Test
    fun abbreviationsAreCutWords() {
        assertEquals(listOf("גב"), ProductNames.abbreviations("גב' לבנה 9%"))
        assertEquals(listOf("גב"), ProductNames.abbreviations("גב.לבנה 3%"))
        // one letter is too little to be sure of
        assertEquals(emptyList<String>(), ProductNames.abbreviations("ג.לבנה 5%"))
        assertTrue(ProductNames.fitsAbbreviation("גבינה", listOf("גב")))
    }

    @Test
    fun searchFindsWhiteCheeseHoweverItIsWritten() {
        val white = setOf("1", "2", "3", "4", "5")
        assertEquals(white + "10", PriceData.search(shelf, "גבינה לבנה").map { it.code }.toSet())
        val index = ProductIndex("b", 0, shelf)
        // a search may also find what only mentions it
        assertEquals(white + "10", PriceData.searchIndexed(index, "גבינה לבנה", 100).map { it.code }.toSet())
        // every cheese still answers to "גבינה", and yellow cheese to its own name
        assertTrue(PriceData.searchIndexed(index, "גבינה", 100).map { it.code }.containsAll(listOf("1", "2", "3", "5", "7", "8")))
        assertEquals(setOf("7", "8"), PriceData.searchIndexed(index, "גבינה צהובה", 100).map { it.code }.toSet())
    }

    @Test
    fun listItemFindsAbbreviatedProducts() {
        val index = ProductIndex("b", 0, shelf)
        assertEquals(setOf("1", "4", "5"), ItemPrices.candidates(index, "גבינה לבנה", "5%").map { it.code }.toSet())
        assertEquals(setOf("1", "2", "3", "4", "5"), ItemPrices.candidates(index, "גבינה לבנה", null).map { it.code }.toSet())
        // a dish that only mentions it is not the item
        assertTrue(ItemPrices.candidates(index, "גבינה לבנה", null).none { it.code == "10" })
    }
}
