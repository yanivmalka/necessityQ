package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodeConsensusTest {
    private val milk = "7290004131074" // a valid EAN-13
    private val misread = "7290004131075" // one digit off: wrong check digit

    @Test fun `a code is accepted only after three matching reads`() {
        val c = BarcodeConsensus()
        assertNull(c.offer(milk))
        assertNull(c.offer(milk))
        assertEquals(2, c.progress)
        assertEquals(3, c.target)
        assertEquals(milk, c.offer(milk))
    }

    @Test fun `a read with a wrong check digit never counts`() {
        val c = BarcodeConsensus()
        repeat(10) { assertNull(c.offer(misread)) }
        assertEquals(0, c.progress)
    }

    @Test fun `a stray read of another code does not reset the count`() {
        val c = BarcodeConsensus()
        c.offer(milk)
        c.offer("7290000066318") // another valid code, read once
        c.offer(milk)
        assertEquals(milk, c.offer(milk))
    }

    @Test fun `a code without a check digit needs more reads`() {
        val c = BarcodeConsensus()
        repeat(4) { assertNull(c.offer("123456789")) }
        assertEquals(5, c.target)
        assertEquals("123456789", c.offer("123456789"))
    }

    @Test fun `not a product barcode is ignored`() {
        val c = BarcodeConsensus()
        assertNull(c.offer("https://example.com"))
        assertEquals(0, c.progress)
    }

    @Test fun `the branch the user stands in shows its prices, followed or not`() {
        val followed = listOf("a", "b")
        assertEquals("a", BranchVisits.primary(null, followed, emptySet(), null))
        assertEquals("b", BranchVisits.primary("b", followed, emptySet(), null))
        // a branch the household does not follow: once its prices are loaded for the visit
        assertEquals("a", BranchVisits.primary("x", followed, emptySet(), null))
        assertEquals("x", BranchVisits.primary("x", followed, setOf("x"), null))
        assertEquals("b", BranchVisits.primary(null, followed, emptySet(), "b"))
        assertEquals("x", BranchVisits.toLoad("x", followed))
        assertNull(BranchVisits.toLoad("a", followed))
    }
}
