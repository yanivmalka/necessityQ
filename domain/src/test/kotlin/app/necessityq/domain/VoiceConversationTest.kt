package app.necessityq.domain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceConversationTest {
    /** The list in memory, changed the way the app changes it. */
    private class FakeList(vararg names: String) : VoiceListOps {
        val lines = names.mapIndexed { i, n -> line("$i", n) }.toMutableList()
        private var next = 100

        override fun lines() = lines.toList()
        override fun known() = emptyList<ItemIdentity>()
        override suspend fun addText(text: String): String? {
            val parsed = QuickEntryParser.parse(text) ?: return null
            put(parsed.item, parsed.quantity)
            return parsed.item.displayName
        }
        override suspend fun addItem(item: ProposedItem): String { put(item.identity, item.quantity); return item.identity.displayName }
        private fun put(identity: ItemIdentity, quantity: Quantity?) {
            val i = lines.indexOfFirst { it.itemId == identity.id && it.status == LineStatus.NEEDED }
            if (i >= 0) lines[i] = lines[i].copy(quantity = quantity) else lines += line("${next++}", identity.displayName).copy(quantity = quantity)
        }
        private fun set(line: ListLine, change: (ListLine) -> ListLine) { val i = lines.indexOfFirst { it.id == line.id }; lines[i] = change(lines[i]) }
        override suspend fun bought(line: ListLine) = set(line) { it.copy(status = LineStatus.BOUGHT) }
        override suspend fun remove(line: ListLine) = set(line) { it.copy(status = LineStatus.REMOVED) }
        override suspend fun missing(line: ListLine, missing: Boolean) = set(line) { it.copy(missing = missing) }
        override suspend fun reopen(line: ListLine) = set(line) { it.copy(status = LineStatus.NEEDED) }
        override suspend fun restore(line: ListLine) = set(line) { it.copy(status = line.status) }
        override suspend fun unAdd(itemId: String, before: ListLine?) {
            if (before == null) lines.removeAll { it.itemId == itemId && it.status == LineStatus.NEEDED }
            else set(before) { it.copy(quantity = before.quantity) }
        }

        fun status(name: String) = lines.single { it.displayName == name }.status
        fun open() = lines.filter { it.status == LineStatus.NEEDED }.map { it.displayName }

        companion object {
            fun line(id: String, text: String): ListLine {
                val identity = ItemIdentity.fromText(text)
                return ListLine(
                    id = id, itemId = identity.id, name = identity.name, variant = identity.variant, category = identity.category,
                    quantity = null, note = null, status = LineStatus.NEEDED, source = LineSource.MANUAL, addedBy = "u",
                    addedAtMillis = 0, updatedAtMillis = 0,
                )
            }
        }
    }

    /** A model that answers from a table, and remembers what it was asked. */
    private class FakeBrain(private val answers: Map<String, VoiceTurn?>) : VoiceBrain {
        val asked = mutableListOf<Pair<String, List<VoiceExchange>>>()
        override suspend fun understand(householdId: String, sentence: String, list: List<VoiceListLine>, history: List<VoiceExchange>, people: Double): VoiceTurn? {
            asked += sentence to history
            return answers[sentence]
        }
    }

    private fun item(name: String, category: String = "OTHER") = InterpretedItem(name, null, null, null, category)

    @Test
    fun `adds, follows on, and undoes`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("הוספתי חלב ולחם.", talk.respond("תוסיף חלב ולחם").text)
        talk.respond("וגם ביצים")
        assertEquals(listOf("חלב", "לחם", "ביצים"), list.open())
        assertEquals(VoiceReplies.UNDONE, talk.respond("תבטל").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        talk.respond("תבטל")
        assertTrue(list.open().isEmpty())
        assertEquals(VoiceReplies.NOTHING_TO_UNDO, talk.respond("תבטל").text)
    }

    @Test
    fun `asks before adding what is not on the list`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("כן, חלב ברשימה. לחם לא ברשימה. להוסיף?", talk.respond("יש חלב ולחם ברשימה?").text)
        assertEquals("הוספתי לחם.", talk.respond("כן").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        // a "yes" with nothing offered adds nothing
        assertEquals(VoiceReplies.WHAT_ELSE, talk.respond("כן").text)
    }

    @Test
    fun `bought and it`() = runBlocking {
        val list = FakeList("חלב", "לחם", "עגבניות")
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("קניתי חלב")
        talk.respond("ועגבניות")
        assertEquals(LineStatus.BOUGHT, list.status("חלב"))
        assertEquals(LineStatus.BOUGHT, list.status("עגבניות"))
        assertEquals("ברשימה פריט אחד: לחם.", talk.respond("מה ברשימה?").text)
        talk.respond("תבטל")
        assertEquals(LineStatus.NEEDED, list.status("עגבניות"))
        assertEquals(LineStatus.BOUGHT, list.status("חלב"))
    }

    @Test
    fun `the model is asked only what the phone did not follow, with the conversation so far`() = runBlocking {
        val list = FakeList("חלב")
        val brain = FakeBrain(mapOf(
            "מה צריך לשקשוקה?" to VoiceTurn(
                listOf(VoiceAction(VoiceAction.Kind.ADD, item("עגבניות", "PRODUCE")), VoiceAction(VoiceAction.Kind.ADD, item("ביצים", "DAIRY"))),
                "לשקשוקה הוספתי עגבניות וביצים.", end = false,
            ),
        ))
        val talk = VoiceConversation("h", list, brain)
        talk.respond("תוסיף לחם")
        assertTrue(brain.asked.isEmpty())
        assertEquals("לשקשוקה הוספתי עגבניות וביצים.", talk.respond("מה צריך לשקשוקה?").text)
        assertEquals(listOf("חלב", "לחם", "עגבניות", "ביצים"), list.open())
        assertEquals(listOf(VoiceExchange("תוסיף לחם", "הוספתי לחם.")), brain.asked.single().second)
        // the model's adds are undone like any other
        talk.respond("תבטל")
        assertEquals(listOf("חלב", "לחם"), list.open())
    }

    @Test
    fun `what the model names but is not on the list is said`() = runBlocking {
        val list = FakeList("חלב", "מלפפונים")
        val brain = FakeBrain(mapOf(
            "תוריד את כל הירקות" to VoiceTurn(
                listOf(VoiceAction(VoiceAction.Kind.REMOVE, item("מלפפונים")), VoiceAction(VoiceAction.Kind.REMOVE, item("גזר"))),
                "הסרתי את הירקות.", end = false,
            ),
        ))
        val reply = VoiceConversation("h", list, brain).respond("תוריד את כל הירקות")
        assertEquals("הסרתי את הירקות. לא מצאתי ברשימה את גזר.", reply.text)
        assertEquals(LineStatus.REMOVED, list.status("מלפפונים"))
    }

    @Test
    fun `without the model, a command is still carried out and an unclear sentence is said so`() = runBlocking {
        val list = FakeList()
        val offline = FakeBrain(emptyMap())
        val talk = VoiceConversation("h", list, offline)
        assertEquals(VoiceReplies.NOT_AVAILABLE, talk.respond("מה להכין לארוחת ערב?").text)
        assertEquals(VoiceReplies.NOT_UNDERSTOOD, VoiceConversation("h", list, brain = null).respond("מה להכין לארוחת ערב?").text)
    }

    @Test
    fun `goodbye ends the conversation`() = runBlocking {
        val reply = VoiceConversation("h", FakeList(), brain = null).respond("זהו תודה")
        assertTrue(reply.end)
        assertFalse(VoiceConversation("h", FakeList(), brain = null).respond("תוסיף חלב").end)
    }

    @Test
    fun `amounts are read as words`() {
        val milk = FakeList.line("1", "חלב").copy(quantity = Quantity(2.0, QuantityUnit.LITER))
        val eggs = FakeList.line("2", "ביצים").copy(quantity = Quantity.pieces(12))
        val bread = FakeList.line("3", "לחם").copy(missing = true)
        assertEquals("ברשימה 3 פריטים: חסר בדחיפות לחם, ועוד 2 ליטר חלב ו12 ביצים.", VoiceReplies.list(listOf(milk, eggs, bread)))
    }
}
