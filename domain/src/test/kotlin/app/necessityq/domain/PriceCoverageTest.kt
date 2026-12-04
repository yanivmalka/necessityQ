package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceCoverageTest {
    private fun p(code: String, name: String, price: Double, brand: String = "תנובה", size: Double? = 250.0, unit: String = "גרם", internal: Boolean = false, h: List<Pair<String, Double>> = emptyList()) =
        BranchProduct(code, name, brand, size, unit, false, internal, price, null, "2026-11-01", price, price, h)

    private fun branch(id: String, chain: String) = PriceBranch(id, chain, chain, id, id, "", "", null, null)
    private fun prices(id: String, vararg ps: BranchProduct) = id to BranchPrices(id, 0L, 90, ps.toList())

    @Test
    fun `an internal code is matched at another chain by brand, name and size`() {
        val ref = p("12", "קוטג' 5%", 6.0, internal = true)
        assertNotNull(ProductMatch.find(ref, listOf(p("99", "קוטג׳ 5%", 5.5, internal = true))))
        assertNull(ProductMatch.find(ref, listOf(p("99", "קוטג' 5%", 5.5, size = 500.0, internal = true))))
        assertNull(ProductMatch.find(ref, listOf(p("99", "קוטג' 5%", 5.5, brand = "שטראוס", internal = true))))
        assertNull(ProductMatch.find(ref.copy(brand = ""), listOf(p("99", "קוטג' 5%", 5.5, brand = "", internal = true))))
    }

    @Test
    fun `quotes bring the matching product from other chains for an internal code`() {
        val a = branch("a", "x"); val b = branch("b", "y")
        val q = PriceData.quotes("12", true, "x", listOf(a, b), mapOf(
            prices("a", p("12", "קוטג'", 6.0, internal = true)),
            prices("b", p("77", "קוטג'", 5.0, internal = true)),
        ))
        assertEquals(listOf(6.0, 5.0), q.map { it.price })
    }

    @Test
    fun `drops of the chosen products at followed branches`() {
        val product = p("729", "קוטג'", 8.0, h = listOf("2026-11-01" to 10.0, "2026-12-02" to 8.0))
        val found = PriceDropAlerts.find(mapOf("i" to "729"), mapOf("i" to "קוטג'"), listOf("a"), mapOf(prices("a", product)), "2026-12-04")
        assertEquals(1, found.size)
        assertEquals("a/729/2026-12-02", found[0].key)
    }

    @Test
    fun `a branch missing items is not cheapest only for that`() {
        fun q(c: Double) = LineQuote(c, c)
        val quotes = mapOf(
            "a" to mapOf("1" to q(10.0), "2" to q(10.0)),
            "b" to mapOf("1" to q(9.0)),
        )
        val r = BasketComparison.byBranch(listOf("1", "2"), quotes)
        assertEquals("b", r[0].branchId)
        val b = r.first { it.branchId == "b" }
        assertEquals(1, b.missing)
        assertEquals(19.0, b.estimatedTotal, 1e-9)
        assertEquals(null, BasketComparison.savingAgainst(r, "b"))
        assertEquals(1.0, BasketComparison.savingAgainst(r, "a")!!, 1e-9)
    }

    @Test
    fun `freshness`() {
        val day = 86_400_000L
        assertTrue(PriceFreshness.isStale(null, day))
        assertTrue(!PriceFreshness.isStale(0, 2 * day))
        assertTrue(PriceFreshness.isStale(0, 3 * day))
        assertEquals("המחירים מאתמול", PriceFreshness.label(0, day))
    }
}
