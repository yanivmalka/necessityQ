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

        /** Like the app: the list read back lags behind an add until the turn is over ([sync]). */
        var lagging = false
        private var seen: List<ListLine>? = null
        fun sync() { seen = null }

        override fun lines() = if (lagging) (seen ?: lines.toList().also { seen = it }) else lines.toList()
        override fun known() = emptyList<ItemIdentity>()
        override suspend fun addText(text: String): String? {
            val parsed = QuickEntryParser.parse(text) ?: return null
            put(parsed.item, parsed.quantity)
            return parsed.item.displayName
        }
        override suspend fun addItem(item: ProposedItem): String { put(item.identity, item.quantity); return item.identity.displayName }
        override suspend fun addItem(item: ProposedItem, packSize: Quantity?): String { put(item.identity, item.quantity, packSize); return item.identity.displayName }
        private fun put(identity: ItemIdentity, quantity: Quantity?, packSize: Quantity? = null) {
            val now = lines()
            val i = if (now.none { it.itemId == identity.id && it.status == LineStatus.NEEDED }) -1 else lines.indexOfFirst { it.itemId == identity.id && it.status == LineStatus.NEEDED }
            if (i >= 0) lines[i] = lines[i].copy(quantity = quantity, packSize = packSize ?: lines[i].packSize)
            else lines += line("${next++}", identity.displayName).copy(quantity = quantity, packSize = packSize)
        }
        private fun set(line: ListLine, change: (ListLine) -> ListLine) { val i = lines.indexOfFirst { it.id == line.id }; lines[i] = change(lines[i]) }
        override suspend fun bought(line: ListLine) = set(line) { it.copy(status = LineStatus.BOUGHT) }
        override suspend fun remove(line: ListLine) = set(line) { it.copy(status = LineStatus.REMOVED) }
        override suspend fun missing(line: ListLine, missing: Boolean) = set(line) { it.copy(missing = missing) }
        override suspend fun reopen(line: ListLine) = set(line) { it.copy(status = LineStatus.NEEDED) }
        override suspend fun restore(line: ListLine) = set(line) { it.copy(status = line.status) }
        override suspend fun unAdd(itemId: String, before: ListLine?) {
            if (before == null) lines.removeAll { it.itemId == itemId && it.status == LineStatus.NEEDED }
            else set(before) { it.copy(quantity = before.quantity, packSize = before.packSize) }
        }

        override suspend fun setQuantity(line: ListLine, quantity: Quantity?) = set(line) { it.copy(quantity = quantity) }
        override suspend fun setQuantity(line: ListLine, quantity: Quantity?, packSize: Quantity?) = set(line) { it.copy(quantity = quantity, packSize = packSize) }
        var packs = mapOf<String, Pack>()
        override fun packOf(itemId: String) = packs[itemId]
        override suspend fun setNote(line: ListLine, note: String?) = set(line) { it.copy(note = note) }
        val favs = mutableSetOf<String>()
        override fun favorites() = favs.toSet()
        override suspend fun setFavorite(itemId: String, on: Boolean) { if (on) favs += itemId else favs -= itemId }
        var shop = false
        override fun shopping() = shop
        override suspend fun setShopping(on: Boolean) { shop = on }
        var finished = 0
        override suspend fun finishShopping(): String { finished++; shop = false; return "נקנו 2" }
        override suspend fun clearBought(): List<ListLine> = lines.filter { it.status == LineStatus.BOUGHT }.onEach { remove(it) }
        override suspend fun clearList(): List<ListLine> = lines.filter { it.status != LineStatus.REMOVED }.onEach { remove(it) }
        var dishes = listOf<Dish>()
        val recipeLog = mutableListOf<String>()
        override fun recipes() = dishes
        override suspend fun addRecipe(dish: Dish) { recipeLog += "+${dish.name}" }
        override suspend fun removeRecipe(dish: Dish) { recipeLog += "-${dish.name}" }
        var due = listOf<ProposedItem>()
        override fun dueItems() = due
        var usual = listOf<ProposedItem>()
        override fun usuals() = usual
        val switches = mutableMapOf(VoiceSettings.keyOf(Feature.PROMOS) to true, VoiceSettings.PRECISE to false)
        override fun settings() = switches.toMap()
        override suspend fun setSetting(key: String, on: Boolean) { switches[key] = on }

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
        var lastState: VoiceState? = null
        override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double): VoiceTurn? {
            asked += sentence to history
            lastState = state
            return answers[sentence]
        }
    }

    private fun item(name: String, category: String = "OTHER") = InterpretedItem(name, null, null, null, category)

    @Test
    fun `adds, follows on, and undoes`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("הוספתי חלב ולחם. מה עוד?", talk.respond("תוסיף חלב ולחם").text)
        talk.respond("וגם ביצים")
        assertEquals(listOf("חלב", "לחם", "ביצים"), list.open())
        assertEquals(VoiceReplies.UNDONE, talk.respond("תבטל").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        talk.respond("תבטל")
        assertTrue(list.open().isEmpty())
        assertEquals(VoiceReplies.NOTHING_TO_UNDO, talk.respond("תבטל").text)
    }

    @Test
    fun `the same product said twice is one line, and how many is asked`() = runBlocking {
        val list = FakeList().apply { lagging = true }
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("הוספתי ביצים. שמעתי ביצים פעמיים ורשמתי פעם אחת. כמה ביצים צריך?", talk.respond("תוסיף ביצים וביצים").text)
        list.sync()
        assertEquals(listOf("ביצים"), list.open())
        // eggs are sold in packs of 6, 12 or 30: two eggs are the smallest pack (#170)
        talk.respond("שתיים")
        assertEquals(6.0, list.lines.single().quantity?.amount ?: 0.0, 0.0)
    }

    @Test
    fun `precise mode asks the model before adding, and says so to it`() = runBlocking {
        val list = FakeList()
        val brain = FakeBrain(mapOf("תוסיף ביצים" to VoiceTurn(emptyList(), "איזה ביצים, ובכמה?", end = false)))
        val talk = VoiceConversation("h", list, brain, precise = { true })
        assertEquals("איזה ביצים, ובכמה?", talk.respond("תוסיף ביצים").text)
        assertTrue(list.open().isEmpty())
        assertTrue(brain.lastState!!.precise)
    }

    private val liter = Quantity(1.0, QuantityUnit.LITER)
    private fun liters(n: Number) = Quantity(n.toDouble(), QuantityUnit.LITER)
    private val milk = QuickEntryParser.parse("חלב")!!.item.id

    @Test
    fun `an amount is recorded in a size that makes it exactly, the smallest one (#170)`() = runBlocking {
        // the household chose a 2 L carton, but milk is also sold in 1 L: 3 L are three 1 L bottles
        val list = FakeList().apply { packs = mapOf(milk to Pack(each = liters(2))) }
        val talk = VoiceConversation("h", list, brain = null)
        val said = talk.respond("3 ליטר חלב").text
        assertEquals(liters(3), list.lines.single().quantity)
        assertEquals(liter, list.lines.single().packSize)
        assertTrue(said, said.contains("3 אריזות של 1 ליטר"))
        // what the household's own size makes exactly is in its size
        val other = FakeList().apply { packs = list.packs }
        VoiceConversation("h", other, brain = null).respond("4 ליטר חלב")
        assertEquals(liters(4), other.lines.single().quantity)
        assertEquals(liters(2), other.lines.single().packSize)
        // changing the amount by voice too, and "תבטל" puts back the amount and the size
        talk.respond("תשנה את החלב ל-5 ליטר")
        assertEquals(liters(5), list.lines.single().quantity)
        assertEquals(liter, list.lines.single().packSize)
    }

    @Test
    fun `a count with no measure is that many of the smallest size (#170)`() = runBlocking {
        val list = FakeList().apply { packs = mapOf(milk to Pack(each = liters(2))) }
        val said = VoiceConversation("h", list, brain = null).respond("3 חלב").text
        assertEquals(liters(3), list.lines.single().quantity)
        assertEquals(liter, list.lines.single().packSize)
        assertTrue(said, said.contains("3 אריזות של 1 ליטר"))
    }

    @Test
    fun `what no size makes exactly is whole packs of the smallest, and eggs whole trays (#170)`() = runBlocking {
        val list = FakeList()
        val sugar = VoiceConversation("h", list, brain = null).respond("500 גרם סוכר").text
        assertEquals(1000.0, list.lines.single().quantity!!.baseAmount, 1e-9)
        assertEquals(1000.0, list.lines.single().packSize!!.baseAmount, 1e-9)
        assertTrue(sugar, sugar.contains("אריזה אחת של 1 קילו"))
        val eggs = FakeList()
        VoiceConversation("h", eggs, brain = null).respond("15 ביצים")
        assertEquals(Quantity.pieces(18), eggs.lines.single().quantity)
        // what is sold loose stays as said, with no size
        val loose = FakeList()
        val tomatoes = VoiceConversation("h", loose, brain = null).respond("3 עגבניות").text
        assertEquals(Quantity.pieces(3), loose.lines.single().quantity)
        assertEquals(null, loose.lines.single().packSize)
        assertFalse(tomatoes, tomatoes.contains("אריזות"))
    }

    @Test
    fun `undo takes back the size with the amount (#170)`() = runBlocking {
        val list = FakeList().apply { packs = mapOf(milk to Pack(each = liters(2))) }
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("4 ליטר חלב")
        talk.respond("תשנה את החלב ל-3 ליטר")
        assertEquals(liter, list.lines.single().packSize)
        talk.respond("תבטל")
        assertEquals(liters(4), list.lines.single().quantity)
        assertEquals(liters(2), list.lines.single().packSize)
    }

    @Test
    fun `the model's amounts are recorded in sizes too (#170)`() = runBlocking {
        val list = FakeList().apply { packs = mapOf(milk to Pack(each = liters(2))) }
        val brain = FakeBrain(mapOf("אממ תביא שלושה ליטר חלב" to VoiceTurn(
            listOf(VoiceAction(VoiceAction.Kind.ADD, InterpretedItem("חלב", null, 3.0, "liter", "DAIRY"))), "הוספתי 3 ליטר חלב.", end = false,
        )))
        val said = VoiceConversation("h", list, brain).respond("אממ תביא שלושה ליטר חלב").text
        assertEquals(liters(3), list.lines.single().quantity)
        assertEquals(liter, list.lines.single().packSize)
        assertTrue(said, said.contains("3 אריזות של 1 ליטר"))
    }

    @Test
    fun `conversational style is told to the model, and can be turned on by voice`() = runBlocking {
        val brain = FakeBrain(mapOf("מה צריך לשקשוקה" to VoiceTurn(emptyList(), "ביצים, עגבניות ובצל.", end = false)))
        VoiceConversation("h", FakeList(), brain, chatty = { true }).respond("מה צריך לשקשוקה")
        assertTrue(brain.lastState!!.chatty)
        VoiceConversation("h", FakeList(), brain).respond("מה צריך לשקשוקה")
        assertFalse(brain.lastState!!.chatty)
        assertEquals(VoiceSettings.CHATTY to true, VoiceSettings.parse("תפעיל סגנון שיחתי")?.let { it.first.key to it.second })
        assertEquals(VoiceSettings.CHATTY to false, VoiceSettings.parse("תכבה את התשובות המפורטות")?.let { it.first.key to it.second })
        assertEquals(VoiceSettings.CHATTY to false, VoiceSettings.parse("תכבה את הסגנון השיחתי")?.let { it.first.key to it.second })
    }

    @Test
    fun `precise mode without the model asks the amount itself`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null, precise = { true })
        assertEquals("הוספתי חלב. כמה חלב צריך?", talk.respond("תוסיף חלב").text)
        talk.respond("2 ליטר")
        assertEquals(2.0, list.lines.single().quantity?.amount ?: 0.0, 0.0)
        // what is said with its amount is not asked about
        assertEquals("הוספתי לחם. מה עוד?", talk.respond("תוסיף 2 לחם").text)
    }

    @Test
    fun `a setting is turned off and on by voice, and undo puts it back`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        val promos = VoiceSettings.keyOf(Feature.PROMOS)
        assertEquals("כיביתי: מבצעים. אפשר להגיד תבטל.", talk.respond("תכבה את המבצעים").text)
        assertEquals(false, list.switches[promos])
        talk.respond("תבטל")
        assertEquals(true, list.switches[promos])
        assertEquals("הפעלתי: מצב מדויק.", talk.respond("תפעיל מצב מדויק").text)
        assertEquals("מצב מדויק כבר מופעל.", talk.respond("תפעיל את המצב המדויק").text)
        assertTrue(list.open().isEmpty())
    }

    @Test
    fun `the model turns a setting off by its key, and is told the settings`() = runBlocking {
        val list = FakeList()
        val promos = VoiceSettings.keyOf(Feature.PROMOS)
        val brain = FakeBrain(mapOf("אני לא רוצה לראות מבצעים" to VoiceTurn(
            listOf(VoiceAction(VoiceAction.Kind.SETTING_OFF, item(""), promos), VoiceAction(VoiceAction.Kind.SETTING_ON, item(""), "NOPE")),
            "", end = false,
        )))
        val talk = VoiceConversation("h", list, brain)
        val said = talk.respond("אני לא רוצה לראות מבצעים").text
        assertEquals("כיביתי: מבצעים. אפשר להגיד תבטל. ${VoiceReplies.NO_SUCH_SETTING}", said)
        assertEquals(false, list.switches[promos])
        assertTrue(brain.lastState!!.settings.any { it.key == promos && it.label == "מבצעים" })
    }

    @Test
    fun `the model changes the pace in words the phone does not know`() = runBlocking {
        val brain = FakeBrain(mapOf("אפשר קצת פחות בלחץ כשאתה עונה" to VoiceTurn(
            listOf(VoiceAction(VoiceAction.Kind.VOICE, item(""), "SLOWER")), "בטח, אאט.", end = false,
        )))
        val reply = VoiceConversation("h", FakeList(), brain).respond("אפשר קצת פחות בלחץ כשאתה עונה")
        assertEquals(VoiceChange.SLOWER, reply.voice)
        assertEquals(VoiceReplies.voice(VoiceChange.SLOWER), reply.text)
    }

    @Test
    fun `settings are found by their names, and a product is not a setting`() {
        assertEquals(VoiceSettings.keyOf(Feature.MENU_TAB), VoiceSettings.parse("תכבה את לשונית התפריט")?.first?.key)
        assertEquals(VoiceSettings.keyOf(Feature.PRICES), VoiceSettings.parse("תסתיר את המחירים")?.first?.key)
        assertEquals(true, VoiceSettings.parse("תדליק תצוגה בהירה")?.second)
        assertEquals(null, VoiceSettings.parse("תחזיר את החלב"))
        assertEquals(null, VoiceSettings.parse("תוסיף מבצעים"))
    }

    @Test
    fun `asks before adding what is not on the list`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("כן, חלב ברשימה. לחם לא ברשימה. להוסיף?", talk.respond("יש חלב ולחם ברשימה?").text)
        assertEquals("הוספתי לחם. מה עוד?", talk.respond("כן").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        // a "yes" with nothing offered adds nothing
        assertEquals(VoiceReplies.WHAT_ELSE, talk.respond("כן").text)
    }

    @Test
    fun `how many are left`() = runBlocking {
        val list = FakeList("חלב", "לחם", "ביצים", "עגבניות")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("נשארו 4 פריטים ברשימה.", talk.respond("כמה נשאר?").text)
        talk.respond("קניתי חלב ולחם")
        assertEquals("נשארו 2 פריטים: ביצים ועגבניות.", talk.respond("כמה נשאר לקנות?").text)
        talk.respond("קניתי ביצים ועגבניות")
        assertEquals("לא נשאר כלום. הכול נקנה.", talk.respond("כמה נשאר?").text)
    }

    @Test
    fun `a word about the voice changes it, and the question asked before still waits`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("יש חלב ברשימה?")
        val slower = talk.respond("תדבר יותר לאט")
        assertEquals(VoiceChange.SLOWER, slower.voice)
        assertEquals(VoiceReplies.voice(VoiceChange.SLOWER), slower.text)
        assertEquals(listOf<String>(), list.open())
        talk.respond("כן")
        assertEquals(listOf("חלב"), list.open())
        assertEquals(VoiceChange.QUIET, talk.respond("תשתוק").voice)
    }

    @Test
    fun `the pace steps and stops at its ends`() {
        assertEquals(AssistantSpeed.SLOW, AssistantSpeed.CALM.slower())
        assertEquals(AssistantSpeed.SLOW, AssistantSpeed.SLOW.slower())
        assertEquals(AssistantSpeed.FAST, AssistantSpeed.FAST.faster())
        assertEquals("זה כבר הקצב הכי איטי שלי.", VoiceReplies.paced(AssistantSpeed.SLOW, AssistantSpeed.SLOW))
        assertEquals("בסדר, מעכשיו בקצב רגיל.", VoiceReplies.paced(AssistantSpeed.CALM, AssistantSpeed.NORMAL))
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
        assertEquals(listOf(VoiceExchange("תוסיף לחם", "הוספתי לחם. מה עוד?")), brain.asked.single().second)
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

    /** A model that can't be reached (#125). */
    private class DownBrain(private val problem: VoiceBrainProblem) : VoiceBrain {
        override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double): VoiceTurn? =
            throw VoiceBrainUnavailable(problem)
    }

    @Test
    fun `when the model can't be reached, the reason is said (#125)`() = runBlocking {
        val talk = VoiceConversation("h", FakeList(), DownBrain(VoiceBrainProblem.SLOW))
        // a slow model is not the household's to hear about: the phone's own answer, with what can be said
        assertEquals(VoiceReplies.NOT_AVAILABLE, talk.respond("מה להכין לארוחת ערב?").text)
        // what the household can fix is said
        val offline = VoiceConversation("h", FakeList(), DownBrain(VoiceBrainProblem.OFFLINE)).respond("מה להכין לארוחת ערב?").text
        assertTrue(offline, offline.contains("אין חיבור לאינטרנט"))
        // an error nobody expected is a failure too, not a crash
        val broken = object : VoiceBrain {
            override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double): VoiceTurn? =
                error("boom")
        }
        val failed = VoiceConversation("h", FakeList(), broken).respond("מה להכין לארוחת ערב?").text
        assertEquals(VoiceReplies.NOT_AVAILABLE, failed)
    }

    /** A model that takes its time, and says whether it was asked. */
    private class SlowBrain(private val ms: Long) : VoiceBrain {
        var asked = 0
        override suspend fun understand(householdId: String, sentence: String, state: VoiceState, history: List<VoiceExchange>, people: Double): VoiceTurn? {
            asked++
            kotlinx.coroutines.delay(ms)
            return VoiceTurn(emptyList(), "תשובה מאוחרת", end = false)
        }
    }

    @Test
    fun `a slow model is not waited for, the phone answers by itself`() = runBlocking {
        val brain = SlowBrain(60_000)
        val talk = VoiceConversation("h", FakeList(), brain, brainWaitMs = 50)
        val start = System.currentTimeMillis()
        val reply = talk.respond("מה להכין לארוחת ערב?")
        assertTrue(System.currentTimeMillis() - start < 5_000)
        assertEquals(VoiceReplies.NOT_AVAILABLE, reply.text)
        assertEquals(1, brain.asked)
    }

    @Test
    fun `small talk is answered at once, without the model`() = runBlocking {
        val brain = SlowBrain(60_000)
        val list = FakeList("חלב", "לחם")
        val at = java.time.LocalDateTime.of(2026, 12, 8, 16, 29)
        val talk = VoiceConversation("h", list, brain, now = { at })
        val about = talk.respond("ספר לי על עצמך").text
        assertTrue(about, about.startsWith("אני העוזר הקולי"))
        assertEquals("מצוין, תודה ששאלת. ברשימה 2 פריטים. מה להוסיף?", talk.respond("מה שלומך?").text)
        assertEquals("השעה 16:29. מה להוסיף לרשימה?", talk.respond("מה השעה").text)
        assertEquals("היום יום שלישי, 8 בדצמבר. מה להוסיף לרשימה?", talk.respond("איזה יום היום?").text)
        assertEquals("היי! מה להוסיף לרשימה?", talk.respond("היי").text)
        assertTrue(talk.respond("תספר לי בדיחה").text.contains("?"))
        assertEquals(0, brain.asked)
        assertEquals(listOf("חלב", "לחם"), list.open())
    }

    @Test
    fun `small talk does not drop the question asked before it`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("יש חלב ברשימה?")
        talk.respond("מה שלומך")
        talk.respond("כן")
        assertEquals(listOf("חלב"), list.open())
    }

    @Test
    fun `a long sentence of known products is done on the phone, without the model`() = runBlocking {
        val brain = SlowBrain(60_000)
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain)
        talk.respond("אני צריך חלב ושני לחמים וגם ביצים ועגבניות ומלפפונים ובננות")
        assertEquals(0, brain.asked)
        assertEquals(listOf("חלב", "לחמים", "ביצים", "עגבניות", "מלפפונים", "בננות"), list.open())
    }

    @Test
    fun `a new opening line is told from an answer`() {
        assertTrue(VoiceReplies.isGreeting(VoiceReplies.greeting(emptyList(), shopping = false, hour = 13)))
        assertTrue(VoiceReplies.isGreeting(VoiceReplies.GREETING))
        assertFalse(VoiceReplies.isGreeting("הוספתי חלב. מה עוד?"))
    }

    @Test
    fun `words the model could not read are asked about, not written on the list (#125)`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, DownBrain(VoiceBrainProblem.OFFLINE))
        val reply = talk.respond("גלגלצ חלב")
        assertTrue(reply.text, reply.text.contains("להוסיף כך?"))
        assertTrue(list.open().isEmpty())
        // a yes adds it as heard
        talk.respond("כן")
        assertEquals(1, list.open().size)
    }

    @Test
    fun `a misheard add is still an add (#125)`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, DownBrain(VoiceBrainProblem.OFFLINE))
        talk.respond("אוסף חלב")
        assertEquals(listOf("חלב"), list.open())
        talk.respond("תוסף לחם")
        assertEquals(listOf("חלב", "לחם"), list.open())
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

    @Test
    fun `changes an amount, and undo puts it back`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("עדכנתי: חלב, 3 ליטר, 3 אריזות של 1 ליטר.", talk.respond("תשנה את החלב ל-3 ליטר").text)
        assertEquals(Quantity(3.0, QuantityUnit.LITER), list.lines.single().quantity)
        talk.respond("תבטל")
        assertEquals(null, list.lines.single().quantity)
    }

    @Test
    fun `asks before what can't be taken back easily`() = runBlocking {
        val list = FakeList("חלב", "לחם")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("למחוק את כל 2 הפריטים ברשימה? הם יעברו לסל המחזור.", talk.respond("תמחק את כל הרשימה").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        assertEquals(VoiceReplies.OK_NOT_DONE, talk.respond("לא").text)
        assertEquals(listOf("חלב", "לחם"), list.open())
        talk.respond("תנקה את הרשימה")
        talk.respond("כן")
        assertTrue(list.open().isEmpty())
        talk.respond("תבטל")
        assertEquals(listOf("חלב", "לחם"), list.open())
    }

    @Test
    fun `a trip starts at once and ends after a yes`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals(VoiceReplies.NOT_SHOPPING, talk.respond("סיימתי לקנות").text)
        assertEquals(VoiceReplies.SHOPPING, talk.respond("יוצאים לקנות").text)
        assertTrue(list.shop)
        talk.respond("קניתי חלב")
        assertEquals("לסיים את הקנייה? פריט אחד נקנה.", talk.respond("סיימתי לקנות").text)
        assertEquals(0, list.finished)
        talk.respond("כן")
        assertEquals(1, list.finished)
    }

    @Test
    fun `favourites, a saved recipe and a screen`() = runBlocking {
        val list = FakeList("קוטג'")
        list.dishes = listOf(Dish(id = "d1", name = "שקשוקה", ingredients = listOf("4 עגבניות")))
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("סימנתי כמועדף: קוטג'.", talk.respond("תסמן קוטג' כמועדף").text)
        assertEquals(setOf(list.lines.single().itemId), list.favs)
        assertEquals(VoiceReplies.recipe("שקשוקה"), talk.respond("תוסיף את המצרכים לשקשוקה").text)
        talk.respond("תבטל")
        assertEquals(listOf("+שקשוקה", "-שקשוקה"), list.recipeLog)
        val open = talk.respond("תפתח את המחירים")
        assertEquals(VoiceScreen.PRICES, open.open)
        assertTrue(open.end)
    }

    @Test
    fun `the weekly list is offered, then added`() = runBlocking {
        val list = FakeList("חלב")
        list.due = listOf(ProposedItem(ItemIdentity.fromText("חלב"), null), ProposedItem(ItemIdentity.fromText("ביצים"), Quantity.pieces(12)))
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("לפי הקצב שלכם, עד הקנייה הבאה כנראה ייגמרו ביצים. להוסיף?", talk.respond("תבנה רשימה לשבוע").text)
        talk.respond("כן")
        assertEquals(listOf("חלב", "ביצים"), list.open())
    }

    @Test
    fun `the model's app actions - a destructive one is asked first, a note is set`() = runBlocking {
        val list = FakeList("חלב")
        val brain = FakeBrain(mapOf(
            "תעיף הכל" to VoiceTurn(listOf(VoiceAction(VoiceAction.Kind.CLEAR_LIST, item(""))), "מחקתי הכול.", end = false),
            "שיהיה לחלב הערה שלוש אחוז" to VoiceTurn(listOf(VoiceAction(VoiceAction.Kind.NOTE, item("חלב"), "3%")), "הוספתי הערה לחלב.", end = false),
        ))
        val talk = VoiceConversation("h", list, brain)
        assertEquals(VoiceReplies.confirmClearList(1), talk.respond("תעיף הכל").text)
        assertEquals(listOf("חלב"), list.open())
        talk.respond("לא")
        talk.respond("שיהיה לחלב הערה שלוש אחוז")
        assertEquals("3%", list.lines.single().note)
    }

    @Test
    fun `free talk goes to the model, even when the phone could read words of it`() = runBlocking {
        val list = FakeList()
        val brain = FakeBrain(mapOf(
            "אממ תוסיף חלב, לא רגע, בעצם לחם" to VoiceTurn(listOf(VoiceAction(VoiceAction.Kind.ADD, item("לחם", "BAKERY"))), "הוספתי לחם.", end = false),
        ))
        val talk = VoiceConversation("h", list, brain)
        assertEquals("הוספתי לחם.", talk.respond("אממ תוסיף חלב, לא רגע, בעצם לחם").text)
        assertEquals(listOf("לחם"), list.open())
        // a short command stays on the phone
        talk.respond("תוסיף ביצים")
        assertEquals(1, brain.asked.size)
    }

    @Test
    fun `without the model, a correction still counts only the last thing said`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("תוסיף חלב, לא רגע, בעצם לחם")
        assertEquals(listOf("לחם"), list.open())
        // the model could not be reached: the same, on the phone
        val other = FakeList()
        val offline = VoiceConversation("h", other, FakeBrain(emptyMap()))
        assertEquals("הוספתי חלב. מה עוד?", offline.respond("אממ תוסיף חלב").text)
        assertEquals(listOf("חלב"), other.open())
    }

    @Test
    fun `what was not said to the assistant is left alone, and stays in the conversation`() = runBlocking {
        val list = FakeList("חלב")
        val brain = FakeBrain(mapOf(
            "ילדים, לבוא לאכול כי האוכל מתקרר" to VoiceTurn(
                listOf(VoiceAction(VoiceAction.Kind.ADD, item("אוכל"))), "", end = false, ignored = true,
            ),
            "תוסיף לחם כי נגמר" to VoiceTurn(listOf(VoiceAction(VoiceAction.Kind.ADD, item("לחם", "BAKERY"))), "הוספתי לחם.", end = false),
        ))
        val talk = VoiceConversation("h", list, brain)
        val reply = talk.respond("ילדים, לבוא לאכול כי האוכל מתקרר")
        assertTrue(reply.quiet)
        assertEquals("", reply.text)
        assertFalse(reply.end)
        assertEquals(listOf("חלב"), list.open())
        talk.respond("תוסיף לחם כי נגמר")
        assertEquals(
            VoiceExchange("ילדים, לבוא לאכול כי האוכל מתקרר", VoiceReplies.NOT_FOR_ME),
            brain.asked.last().second.single(),
        )
    }

    private fun usual(text: String, quantity: Quantity) = ProposedItem(ItemIdentity.fromText(text), quantity)

    @Test
    fun `as usual adds the household's usual amount, and is undone like any add`() = runBlocking {
        val list = FakeList()
        list.usual = listOf(usual("חלב", Quantity(2.0, QuantityUnit.LITER)), usual("ביצים", Quantity.pieces(12)))
        val talk = VoiceConversation("h", list, FakeBrain(emptyMap()))
        assertEquals("הוספתי 2 ליטר חלב ו12 ביצים.", talk.respond("תוסיף חלב וביצים כרגיל").text)
        assertEquals(Quantity(2.0, QuantityUnit.LITER), list.lines.first { it.displayName == "חלב" }.quantity)
        talk.respond("תבטל")
        assertTrue(list.open().isEmpty())
        // no usual yet: added as said, and told
        assertEquals("הוספתי לחם. ללחם עוד אין כמות רגילה, אז הוספתי בלי כמות.", talk.respond("תוסיף לחם כרגיל").text)
    }

    @Test
    fun `the regulars are what is about to run out`() = runBlocking {
        val list = FakeList()
        list.due = listOf(ProposedItem(ItemIdentity.fromText("חלב"), null))
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals(VoiceReplies.due(listOf("חלב")), talk.respond("תוסיף את הקבועים").text)
        talk.respond("כן")
        assertEquals(listOf("חלב"), list.open())
    }

    @Test
    fun `the list is read by the supermarket's sections, and a section alone`() = runBlocking {
        val list = FakeList("חלב", "עגבניות", "לחם", "מלפפונים")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals(
            "ברשימה 4 פריטים. בירקות ופירות: עגבניות ומלפפונים. במוצרי חלב וביצים: חלב. בלחם ומאפים: לחם.",
            talk.respond("מה ברשימה?").text,
        )
        // while shopping, what needs the fridge comes last
        assertEquals(
            "ברשימה 4 פריטים. בירקות ופירות: עגבניות ומלפפונים. בלחם ומאפים: לחם. במוצרי חלב וביצים: חלב.",
            VoiceReplies.list(list.lines, shopping = true),
        )
        assertEquals("בירקות ופירות נשארו עגבניות ומלפפונים.", talk.respond("מה נשאר בירקות?").text)
        talk.respond("קניתי לחם")
        assertEquals("בלחם ומאפים לא נשאר כלום ברשימה.", talk.respond("מה צריך מהמאפייה").text)
    }

    @Test
    fun `the model is told the usuals, what runs out, and each line's section`() = runBlocking {
        val list = FakeList("עגבניות")
        list.usual = listOf(usual("חלב", Quantity(2.0, QuantityUnit.LITER)))
        list.due = listOf(ProposedItem(ItemIdentity.fromText("ביצים"), Quantity.pieces(12)))
        val brain = FakeBrain(emptyMap())
        VoiceConversation("h", list, brain).respond("אממ מה כדאי לקנות לשבת")
        val state = brain.lastState!!
        assertEquals("PRODUCE", state.list.single().category)
        assertEquals("חלב", state.usual.single().name)
        assertEquals("ביצים", state.due.single().name)
    }

    @Test
    fun `products one after another get short answers`() = runBlocking {
        val talk = VoiceConversation("h", FakeList(), brain = null)
        assertEquals("הוספתי חלב. מה עוד?", talk.respond("חלב").text)
        assertEquals("רשמתי לחם.", talk.respond("לחם").text)
        assertEquals("ביצים, נרשם.", talk.respond("ביצים").text)
        assertEquals("גם עגבניות.", talk.respond("עגבניות").text)
        talk.respond("מה ברשימה")
        assertEquals("הוספתי מלפפונים. מה עוד?", talk.respond("מלפפונים").text)
    }

    @Test
    fun `what is already on the list is said so`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("חלב כבר ברשימה.", talk.respond("תוסיף חלב").text)
        assertEquals("עדכנתי את הכמות של חלב. רשמתי חלב: 2 אריזות של 1 ליטר.", talk.respond("תוסיף 2 חלב").text)
        assertEquals("הוספתי לחם. חלב כבר ברשימה. מה עוד?", talk.respond("תוסיף לחם וחלב").text)
    }

    @Test
    fun `in the shop, what was bought and is added again is said so`() = runBlocking {
        val list = FakeList("חלב", "לחם")
        list.shop = true
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("סימנתי כנקנה: חלב. נשאר עוד פריט אחד.", talk.respond("קניתי חלב").text)
        assertEquals("חלב כבר נקנה בקנייה הזו, הוספתי שוב. מה עוד?", talk.respond("תוסיף חלב").text)
    }

    @Test
    fun `after the last one bought, it offers to finish`() = runBlocking {
        val list = FakeList("חלב", "לחם")
        list.shop = true
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("סימנתי כנקנה: חלב ולחם. זה היה האחרון ברשימה. לסיים את הקנייה?", talk.respond("קניתי חלב ולחם").text)
        talk.respond("כן")
        assertEquals(1, list.finished)
    }

    @Test
    fun `the greeting fits the hour and the list`() {
        val list = FakeList("חלב", "לחם")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("בוקר טוב. ברשימה 2 פריטים. מה להוסיף?", talk.greeting(8))
        assertEquals("ערב טוב. הרשימה ריקה. מה להוסיף?", VoiceConversation("h", FakeList(), brain = null).greeting(20))
        list.shop = true
        assertEquals("שלום. נשארו 2 פריטים לקנות. מה קנית?", talk.greeting(23))
    }

    @Test
    fun `an item is taken back by voice - not bought, not missing, back from the bin, and undo`() = runBlocking {
        val list = FakeList("חלב", "לחם", "ביצים")
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("קניתי חלב")
        assertEquals(LineStatus.BOUGHT, list.status("חלב"))
        assertTrue(talk.respond("לא קניתי את החלב").text.startsWith("החזרתי לרשימה"))
        assertEquals(LineStatus.NEEDED, list.status("חלב"))
        talk.respond("תבטל")
        assertEquals(LineStatus.BOUGHT, list.status("חלב"))

        talk.respond("נגמר הלחם")
        assertTrue(list.lines.single { it.displayName == "לחם" }.missing)
        talk.respond("הלחם כבר לא חסר")
        assertFalse(list.lines.single { it.displayName == "לחם" }.missing)

        talk.respond("תמחק את הביצים")
        assertEquals(LineStatus.REMOVED, list.status("ביצים"))
        assertTrue(talk.respond("תחזיר את הביצים לרשימה").text.startsWith("החזרתי מסל המחזור"))
        assertEquals(LineStatus.NEEDED, list.status("ביצים"))
    }

    @Test
    fun `cancel takes the last mark off an item, or the item off the list`() = runBlocking {
        val list = FakeList("חלב", "לחם")
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("קניתי חלב")
        talk.respond("תבטל את החלב")
        assertEquals(LineStatus.NEEDED, list.status("חלב"))
        talk.respond("תבטל את הלחם")
        assertEquals(LineStatus.REMOVED, list.status("לחם"))
        // "תבטל" alone is still the undo
        talk.respond("תבטל")
        assertEquals(LineStatus.NEEDED, list.status("לחם"))
    }

    @Test
    fun `a favourite is taken off by voice`() = runBlocking {
        val list = FakeList("חלב")
        val talk = VoiceConversation("h", list, brain = null)
        talk.respond("תסמן חלב כמועדף")
        assertEquals(1, list.favs.size)
        assertTrue(talk.respond("תוריד את החלב מהמועדפים").text.startsWith("הורדתי מהמועדפים"))
        assertTrue(list.favs.isEmpty())
        talk.respond("תבטל")
        assertEquals(1, list.favs.size)
    }

    @Test
    fun `a note is written and cleared by voice`() = runBlocking {
        val list = FakeList("חלב", "גבינה צהובה")
        val talk = VoiceConversation("h", list, brain = null)
        assertEquals("רשמתי הערה לחלב: רק של תנובה.", talk.respond("תוסיף הערה לחלב רק של תנובה").text)
        assertEquals("רק של תנובה", list.lines.single { it.displayName == "חלב" }.note)
        talk.respond("תוסיף הערה לגבינה צהובה פרוסה דק")
        assertEquals("פרוסה דק", list.lines.single { it.displayName == "גבינה צהובה" }.note)
        talk.respond("תמחק את ההערה של החלב")
        assertEquals(null, list.lines.single { it.displayName == "חלב" }.note)
        talk.respond("תבטל")
        assertEquals("רק של תנובה", list.lines.single { it.displayName == "חלב" }.note)
    }

    @Test
    fun `settings are explained, told, and listed by voice`() = runBlocking {
        val list = FakeList()
        val talk = VoiceConversation("h", list, brain = null)
        val about = talk.respond("מה זה מצב מדויק?").text
        assertTrue(about, about.startsWith("מצב מדויק: לפני שאני מוסיף מוצר"))
        assertTrue(about.contains("כבוי"))
        assertEquals(VoiceReplies.settingState("מבצעים", true), talk.respond("המבצעים מופעלים?").text)
        val all = talk.respond("אילו הגדרות יש?").text
        assertTrue(all, all.contains("מופעלות: מבצעים") && all.contains("כבויות: מצב מדויק"))
        assertEquals("מופעלות: מבצעים.", talk.respond("מה מופעל?").text)
        // nothing was changed by asking
        assertEquals(true, list.switches[VoiceSettings.keyOf(Feature.PROMOS)])
    }

    @Test
    fun `the assistant's own chat is a setting, apart from chat food`() {
        assertEquals(VoiceSettings.VOICE_CHAT, VoiceSettings.parse("תסתיר את השיחה")?.first?.key)
        assertEquals(false, VoiceSettings.parse("תסתיר את השיחה")?.second)
        assertEquals(VoiceSettings.VOICE_CHAT, VoiceSettings.parse("תציג את השיחה בכתב")?.first?.key)
        assertEquals(VoiceSettings.VOICE_CHAT, VoiceSettings.parse("תכבה את הצ'אט של העוזר")?.first?.key)
        assertEquals(VoiceSettings.keyOf(Feature.CHAT), VoiceSettings.parse("תכבה את הצ'אט פוד")?.first?.key)
        assertEquals(VoiceSettings.Question.About(VoiceSettings.byKey(VoiceSettings.VOICE_CHAT)!!), VoiceSettings.question("מה זה השיחה בכתב"))
        // "תראה את המחירים" opens the prices, it does not turn them on
        assertEquals(null, VoiceSettings.parse("תראה את המחירים"))
        assertEquals(null, VoiceSettings.question("מה זה חלב"))
    }

    @Test
    fun `the model takes an item back and off the favourites, and is told what each setting does`() = runBlocking {
        val list = FakeList("חלב", "לחם")
        list.favs += list.lines.single { it.displayName == "לחם" }.itemId
        val brain = FakeBrain(mapOf(
            "אממ בעצם את החלב עוד לא קנינו, והלחם כבר לא מועדף" to VoiceTurn(
                listOf(VoiceAction(VoiceAction.Kind.REOPEN, item("חלב")), VoiceAction(VoiceAction.Kind.UNFAVORITE, item("לחם"))),
                "החזרתי את החלב והורדתי את הלחם מהמועדפים.", end = false,
            ),
        ))
        val talk = VoiceConversation("h", list, brain)
        talk.respond("קניתי חלב")
        talk.respond("אממ בעצם את החלב עוד לא קנינו, והלחם כבר לא מועדף")
        assertEquals(LineStatus.NEEDED, list.status("חלב"))
        assertTrue(list.favs.isEmpty())
        assertTrue(brain.lastState!!.settings.single { it.key == VoiceSettings.PRECISE }.about.isNotBlank())
    }
}
