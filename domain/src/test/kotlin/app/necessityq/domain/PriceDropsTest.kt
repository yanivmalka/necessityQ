package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceDropsTest {
    private fun p(price: Double, vararg h: Pair<String, Double>) =
        BranchProduct("729", "קוטג'", "", null, "", false, false, price, null, h.first().first, h.minOf { it.second }, h.maxOf { it.second }, h.toList())

    @Test
    fun `a recent drop is found`() {
        val d = PriceDrops.of(p(8.0, "2026-11-01" to 10.0, "2026-12-02" to 8.0), "2026-12-04")!!
        assertEquals(10.0, d.previous, 1e-9)
        assertEquals(0.2, d.percent, 1e-9)
        assertEquals("2026-12-02", d.since)
    }

    @Test
    fun `an old drop, a rise, a tiny drop and a single point are not drops`() {
        assertNull(PriceDrops.of(p(8.0, "2026-11-01" to 10.0, "2026-11-10" to 8.0), "2026-12-04"))
        assertNull(PriceDrops.of(p(12.0, "2026-11-01" to 10.0, "2026-12-02" to 12.0), "2026-12-04"))
        assertNull(PriceDrops.of(p(9.8, "2026-11-01" to 10.0, "2026-12-02" to 9.8), "2026-12-04"))
        assertNull(PriceDrops.of(p(8.0, "2026-12-02" to 8.0), "2026-12-04"))
    }

    @Test
    fun `told drops are left out and the biggest comes first`() {
        val a = p(9.0, "2026-11-01" to 10.0, "2026-12-01" to 9.0)
        val b = p(5.0, "2026-11-01" to 10.0, "2026-12-03" to 5.0)
        assertEquals(listOf(0.5, 0.1), PriceDrops.among(listOf(a, b), "2026-12-04").map { it.percent })
        assertEquals(listOf(0.5), PriceDrops.among(listOf(a, b), "2026-12-04", sinceExclusive = "2026-12-01").map { it.percent })
    }
}
