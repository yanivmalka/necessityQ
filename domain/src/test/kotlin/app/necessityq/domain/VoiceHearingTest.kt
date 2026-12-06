package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceHearingTest {
    private val none = emptyList<ItemIdentity>()

    @Test
    fun theGuessNamingProductsWins() {
        assertEquals("תוסיף שעועית ירוקה", VoiceHearing.best(listOf("תוסיף שעות ירוקה", "תוסיף שעועית ירוקה"), none))
        assertEquals("תוסיף חלב ולחם", VoiceHearing.best(listOf("תוסיף חלה בלחם", "תוסיף חלב ולחם"), none))
    }

    @Test
    fun theFirstGuessWinsATie() {
        assertEquals("תוסיף חלב", VoiceHearing.best(listOf("תוסיף חלב", "תוסיף חלב"), none))
        assertEquals("תוסיף חלה", VoiceHearing.best(listOf("תוסיף חלה", "תוסיף חלב"), none))
        assertEquals("מה ברשימה", VoiceHearing.best(listOf("מה ברשימה", "מה ברשימות"), none))
    }

    @Test
    fun theHouseholdsOwnItemCounts() {
        val mine = listOf(ItemIdentity("במבה נוגט", null, Category.BREAKFAST_SNACKS))
        assertEquals("תוסיף במבה נוגט", VoiceHearing.best(listOf("תוסיף במבה נוגה", "תוסיף במבה נוגט"), mine))
    }

    @Test
    fun blankGuessesAreNothing() {
        assertNull(VoiceHearing.best(listOf(" ", ""), none))
        assertEquals("חלב", VoiceHearing.best(listOf("", "חלב"), none))
    }

    @Test
    fun hintsPutTheHouseholdFirstOnceEach() {
        val hints = VoiceHearing.hints(listOf("במבה נוגט", "חלב", "במבה נוגט"))
        assertEquals(listOf("במבה נוגט", "חלב"), hints.take(2))
        assertEquals(1, hints.count { it == "חלב" })
        assertTrue("שעועית ירוקה" in hints)
        assertTrue(hints.size <= VoiceHearing.MAX_HINTS)
    }
}
