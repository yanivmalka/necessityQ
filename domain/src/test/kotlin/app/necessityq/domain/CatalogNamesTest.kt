package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A name said or typed is kept unless it is the same item said another way (#127). */
class CatalogNamesTest {
    private fun named(text: String) = ItemIdentity.fromText(text)

    @Test
    fun greenBeansStayGreenBeans() {
        val id = named("שעועית ירוקה")
        assertEquals("שעועית ירוקה", id.name)
        assertEquals(Category.PRODUCE, id.category)
    }

    @Test
    fun aDifferentProductIsNotCollapsed() {
        assertEquals("לבנה", named("לבנה").name)
        assertEquals("יין", named("יין").name)
        assertEquals("אפונה", named("אפונה").name)
    }

    @Test
    fun aKindKeepsItsNameAndTakesTheSection() {
        for ((said, section) in listOf(
            "ספגטי" to Category.PANTRY, "פתיתים" to Category.PANTRY, "עגבניות שרי" to Category.PRODUCE,
            "קולה" to Category.DRINKS, "שעועית ירוקה קפואה" to Category.FROZEN, "אפונה" to Category.FROZEN,
        )) {
            val id = named(said)
            assertEquals(said, id.name)
            assertEquals(said, section, id.category)
        }
    }

    @Test
    fun anAliasStillTakesTheCatalogueSpelling() {
        assertEquals("קוטג'", named("קוטג").name)
        assertEquals("עגבניות", named("עגבניה").name)
        assertEquals("תפוחי אדמה", named("תפוח אדמה").name)
    }

    @Test
    fun theModelsReadingKeepsTheNameToo() {
        val p = QuickAddIntent.proposals(listOf(InterpretedItem("שעועית ירוקה", null, null, null, "PRODUCE")))
        assertEquals("שעועית ירוקה", p.single().identity.name)
    }

    @Test
    fun voiceAddOfGreenBeansIsNotSentForReading() {
        assertTrue(!QuickAddIntent.needsReading("שעועית ירוקה", emptyList()))
        assertTrue(!QuickAddIntent.needsReading("ספגטי", emptyList()))
    }

    @Test
    fun noNameBelongsToTwoItems() {
        val seen = mutableMapOf<String, String>()
        for (def in Catalog.items) for (n in def.allNames) {
            val key = HebrewText.matchKey(n)
            val other = seen.put(key, def.name)
            assertTrue("\"$n\" is both ${def.name} and $other", other == null || other == def.name)
        }
    }
}
