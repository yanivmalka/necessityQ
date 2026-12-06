package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandTest {
    private fun line(id: String, text: String, status: LineStatus = LineStatus.NEEDED): ListLine {
        val identity = ItemIdentity.fromText(text)
        return ListLine(
            id = id, itemId = identity.id, name = identity.name, variant = identity.variant, category = identity.category,
            quantity = null, note = null, status = status, source = LineSource.MANUAL, addedBy = "u",
            addedAtMillis = 0, updatedAtMillis = 0,
        )
    }

    @Test
    fun `add reads several items and amounts`() {
        assertEquals(VoiceCommand.Add(listOf("חלב", "שני לחמים")), VoiceCommands.parse("תוסיף חלב ושני לחמים"))
        assertEquals(VoiceCommand.Add(listOf("חלב", "3 ביצים")), VoiceCommands.parse("תוסיף את החלב ו3 ביצים לרשימה"))
        assertEquals(VoiceCommand.Add(listOf("קוטג'", "עגבניות")), VoiceCommands.parse("אני צריך קוטג', עגבניות"))
        assertEquals(VoiceCommand.Add(listOf("חלב", "לחם")), VoiceCommands.parse("בבקשה תוסיף לי חלב ועוד לחם"))
    }

    @Test
    fun `no verb is a typed entry`() {
        assertEquals(VoiceCommand.Add(listOf("2 קוטג' 5%")), VoiceCommands.parse("2 קוטג' 5%"))
    }

    @Test
    fun `a letter vav inside a name is not a split`() {
        assertEquals(VoiceCommand.Add(listOf("סוכר וניל")), VoiceCommands.parse("תוסיף סוכר וניל"))
    }

    @Test
    fun `other commands`() {
        assertEquals(VoiceCommand.Bought(listOf("חלב", "לחם")), VoiceCommands.parse("קניתי חלב ולחם"))
        assertEquals(VoiceCommand.Remove(listOf("בננות")), VoiceCommands.parse("תמחק את בננות מהרשימה"))
        assertEquals(VoiceCommand.Missing(listOf("חלב")), VoiceCommands.parse("נגמר חלב"))
        assertEquals(VoiceCommand.Bought(listOf("חלב")), VoiceCommands.parse("סמן חלב כנקנה"))
    }

    @Test
    fun `nothing said is nothing understood`() {
        assertNull(VoiceCommands.parse(""))
        assertNull(VoiceCommands.parse("  ... "))
        assertNull(VoiceCommands.parse("תוסיף"))
    }

    @Test
    fun `resolve finds the lines meant`() {
        val lines = listOf(line("1", "חלב"), line("2", "לחם"), line("3", "קוטג'"))
        val r = VoiceCommands.resolve(listOf("חלב", "2 לחם", "שוקולד"), lines)
        assertEquals(listOf("1", "2"), r.lines.map { it.id })
        assertEquals(listOf("שוקולד"), r.notFound)
    }

    @Test
    fun `questions and short commands`() {
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("מה ברשימה?"))
        assertEquals(VoiceCommand.ReadList, VoiceCommands.parse("בבקשה מה צריך לקנות"))
        assertEquals(VoiceCommand.Has(listOf("חלב")), VoiceCommands.parse("יש חלב ברשימה?"))
        assertEquals(VoiceCommand.Undo, VoiceCommands.parse("תבטל"))
        assertEquals(VoiceCommand.End, VoiceCommands.parse("זהו, תודה"))
        assertEquals(VoiceCommand.Yes, VoiceCommands.parse("כן בבקשה"))
        assertEquals(VoiceCommand.No, VoiceCommands.parse("לא צריך"))
        assertEquals(VoiceCommand.Help, VoiceCommands.parse("מה אפשר להגיד?"))
    }

    @Test
    fun `a question the list cannot answer is left to the assistant`() {
        assertNull(VoiceCommands.parse("מה להכין לארוחת ערב?"))
        assertNull(VoiceCommands.parse("כמה עולה חלב"))
        assertNull(VoiceCommands.parse("יש לי חלב בבית"))
    }

    @Test
    fun `the sentence before counts`() {
        val bought = VoiceCommands.parse("קניתי חלב")
        assertEquals(VoiceCommand.Bought(listOf("לחם")), VoiceCommands.parse("וגם לחם", bought))
        assertEquals(VoiceCommand.Bought(listOf("עגבניות")), VoiceCommands.parse("ועגבניות", bought))
        val added = VoiceCommands.parse("תוסיף ביצים")
        assertEquals(VoiceCommand.Remove(listOf("ביצים")), VoiceCommands.parse("תמחק את זה", added))
        // without a sentence before, the same words are an add
        assertEquals(VoiceCommand.Add(listOf("לחם")), VoiceCommands.parse("וגם לחם"))
    }
}
