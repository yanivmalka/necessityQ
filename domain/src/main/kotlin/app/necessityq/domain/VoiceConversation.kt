package app.necessityq.domain

/** One exchange of a voice conversation: what was said, and what the assistant answered. */
data class VoiceExchange(val said: String, val answer: String)

/** A line of the list as the model is told about it (names and amounts only, nothing about who). */
data class VoiceListLine(val name: String, val amount: String?, val bought: Boolean, val missing: Boolean)

/** One change the model asked for (functions/src/voice.ts). For bought / remove / missing, [item] names a line. */
data class VoiceAction(val kind: Kind, val item: InterpretedItem) {
    enum class Kind { ADD, BOUGHT, REMOVE, MISSING }
}

/** The model's answer to one sentence: what to change, what to say back, and whether the conversation is over. */
data class VoiceTurn(val actions: List<VoiceAction>, val reply: String, val end: Boolean)

/**
 * Port: the assistant's understanding of what the phone's own reading can't follow ("מה צריך לשקשוקה?", "תוריד את
 * כל הירקות", "מה להכין לארוחת ערב?"): Gemini, through a cloud function. Null = could not ask (offline, the limit).
 */
interface VoiceBrain {
    suspend fun understand(
        householdId: String,
        sentence: String,
        list: List<VoiceListLine>,
        history: List<VoiceExchange>,
        people: Double,
    ): VoiceTurn?
}

/** What the conversation does to the list: the app's own operations, so voice changes are the same as touch ones. */
interface VoiceListOps {
    /** The list as it is now. */
    fun lines(): List<ListLine>
    /** Items the household has bought before (to tell a known product from words that need reading). */
    fun known(): Collection<ItemIdentity>
    /** Adds [text] as typed in the quick-add box; the line's display name, or null when nothing was read. */
    suspend fun addText(text: String): String?
    suspend fun addItem(item: ProposedItem): String
    suspend fun bought(line: ListLine)
    suspend fun remove(line: ListLine)
    suspend fun missing(line: ListLine, missing: Boolean)
    suspend fun reopen(line: ListLine)
    suspend fun restore(line: ListLine)
    /** Takes back an add: the line of [itemId] goes, or back to the amount it had ([before]). */
    suspend fun unAdd(itemId: String, before: ListLine?)
}

/** What the assistant answers: [text] is shown and spoken; [end] closes the conversation after it is said. */
data class VoiceReply(val text: String, val end: Boolean = false, val canUndo: Boolean = false)

/**
 * A conversation with the voice assistant: it remembers what was said ("וגם לחם", "תמחק את זה"), asks before adding
 * what is not on the list ("יש חלב ברשימה?" → "לא. להוסיף?" → "כן"), takes back its own changes ("תבטל"), and asks
 * the model ([VoiceBrain]) only about what the phone could not understand by itself ([VoiceCommands]).
 */
class VoiceConversation(
    private val householdId: String,
    private val ops: VoiceListOps,
    private val brain: VoiceBrain?,
    private val people: () -> Double = { 0.0 },
) {
    private val history = ArrayDeque<VoiceExchange>()
    private var previous: VoiceCommand? = null
    /** Names the assistant offered to add ("להוסיף?"), waiting for yes or no. */
    private var offered: List<String> = emptyList()
    private val undoSteps = ArrayDeque<List<Step>>()

    /** One change, with what takes it back. */
    private sealed interface Step {
        data class Added(val itemId: String, val before: ListLine?) : Step
        data class Bought(val line: ListLine) : Step
        data class Removed(val line: ListLine) : Step
        data class Missing(val line: ListLine) : Step
    }

    val canUndo: Boolean get() = undoSteps.isNotEmpty()
    val exchanges: List<VoiceExchange> get() = history.toList()

    /** The answer to [sentence]; the list changes before it returns. */
    suspend fun respond(sentence: String): VoiceReply {
        val reply = answer(sentence.trim())
        history.addLast(VoiceExchange(sentence.trim(), reply.text))
        while (history.size > HISTORY) history.removeFirst()
        return reply.copy(canUndo = canUndo)
    }

    private suspend fun answer(sentence: String): VoiceReply {
        if (sentence.isBlank()) return VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        val pending = offered
        offered = emptyList()
        val command = VoiceCommands.parse(sentence, previous)
            ?: if (pending.isNotEmpty() && HebrewText.matchKey(sentence) in bareAdd) VoiceCommand.Yes else null

        when (command) {
            VoiceCommand.Yes -> return if (pending.isNotEmpty()) add(VoiceCommand.Add(pending)) else VoiceReply(VoiceReplies.WHAT_ELSE)
            VoiceCommand.No -> return VoiceReply(if (pending.isNotEmpty()) VoiceReplies.OK_NOT_ADDED else VoiceReplies.WHAT_ELSE)
            VoiceCommand.End -> return VoiceReply(VoiceReplies.BYE, end = true)
            VoiceCommand.Help -> return VoiceReply(VoiceReplies.HELP)
            VoiceCommand.Undo -> return undo()
            VoiceCommand.ReadList -> return VoiceReply(VoiceReplies.list(ops.lines()))
            is VoiceCommand.Has -> {
                previous = command
                val r = VoiceCommands.resolve(command.names, ops.lines().filter { it.status != LineStatus.REMOVED })
                offered = r.notFound
                return VoiceReply(VoiceReplies.has(r.lines, r.notFound))
            }
            else -> Unit
        }

        // the model is asked when the phone did not follow, or heard words that are not a product it knows
        // ...or named lines that are not on the list ("תוריד את כל הירקות": a group, not a line called so)
        val unclear = when (command) {
            null -> true
            is VoiceCommand.Add -> command.entries.any { QuickAddIntent.needsReading(it, ops.known()) }
            is VoiceCommand.Bought -> VoiceCommands.resolve(command.names, ops.lines().filter { it.status == LineStatus.NEEDED }).notFound.isNotEmpty()
            is VoiceCommand.Remove -> VoiceCommands.resolve(command.names, ops.lines().filter { it.status != LineStatus.REMOVED }).notFound.isNotEmpty()
            else -> false
        }
        val model = brain
        if (unclear && model != null) {
            val turn = runCatching {
                model.understand(householdId, sentence, listForModel(), history.toList(), people())
            }.getOrNull()
            if (turn != null) return apply(turn)
        }
        return when (command) {
            is VoiceCommand.Add -> add(command)
            is VoiceCommand.Bought, is VoiceCommand.Remove, is VoiceCommand.Missing -> change(command)
            else -> VoiceReply(if (brain == null || command != null) VoiceReplies.NOT_UNDERSTOOD else VoiceReplies.NOT_AVAILABLE)
        }
    }

    private suspend fun add(command: VoiceCommand.Add): VoiceReply {
        previous = command
        val steps = mutableListOf<Step>()
        val added = command.entries.mapNotNull { entry ->
            val before = beforeAdding(entry)
            ops.addText(entry)?.also { QuickEntryParser.parse(entry)?.item?.id?.let { id -> steps += Step.Added(id, before) } }
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        return VoiceReply(if (added.isEmpty()) VoiceReplies.NOT_UNDERSTOOD else VoiceReplies.added(added))
    }

    private fun beforeAdding(entry: String): ListLine? {
        val id = QuickEntryParser.parse(entry)?.item?.id ?: return null
        return ops.lines().firstOrNull { it.itemId == id && it.status == LineStatus.NEEDED }
    }

    private suspend fun change(command: VoiceCommand): VoiceReply {
        previous = command
        val lines = ops.lines()
        val needed = lines.filter { it.status == LineStatus.NEEDED }
        val steps = mutableListOf<Step>()
        val text = when (command) {
            is VoiceCommand.Bought -> {
                val r = VoiceCommands.resolve(command.names, needed)
                r.lines.forEach { ops.bought(it); steps += Step.Bought(it) }
                VoiceReplies.bought(r.lines.map { it.displayName }, r.notFound)
            }
            is VoiceCommand.Remove -> {
                val r = VoiceCommands.resolve(command.names, lines.filter { it.status != LineStatus.REMOVED })
                r.lines.forEach { ops.remove(it); steps += Step.Removed(it) }
                VoiceReplies.removed(r.lines.map { it.displayName }, r.notFound)
            }
            is VoiceCommand.Missing -> {
                val r = VoiceCommands.resolve(command.names, needed)
                r.lines.forEach { ops.missing(it, true); steps += Step.Missing(it) }
                // not on the list yet: added (as before), and said so
                val added = r.notFound.mapNotNull { entry ->
                    val before = beforeAdding(entry)
                    ops.addText(entry)?.also { QuickEntryParser.parse(entry)?.item?.id?.let { id -> steps += Step.Added(id, before) } }
                }
                VoiceReplies.missing(r.lines.map { it.displayName }, added)
            }
            else -> VoiceReplies.NOT_UNDERSTOOD
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        return VoiceReply(text)
    }

    /** Carries out the model's turn; its reply is said, and what could not be done is added to it. */
    private suspend fun apply(turn: VoiceTurn): VoiceReply {
        val steps = mutableListOf<Step>()
        val notFound = mutableListOf<String>()
        val addedNames = mutableListOf<String>()
        val proposals = QuickAddIntent.proposals(turn.actions.filter { it.kind == VoiceAction.Kind.ADD }.map { it.item })
        for (p in proposals) {
            val before = ops.lines().firstOrNull { it.itemId == p.identity.id && it.status == LineStatus.NEEDED }
            addedNames += ops.addItem(p)
            steps += Step.Added(p.identity.id, before)
        }
        for (kind in listOf(VoiceAction.Kind.BOUGHT, VoiceAction.Kind.REMOVE, VoiceAction.Kind.MISSING)) {
            val names = turn.actions.filter { it.kind == kind }.map { listOfNotNull(it.item.name, it.item.variant).joinToString(" ") }
            if (names.isEmpty()) continue
            val lines = ops.lines()
            val pool = if (kind == VoiceAction.Kind.REMOVE) lines.filter { it.status != LineStatus.REMOVED } else lines.filter { it.status == LineStatus.NEEDED }
            val r = VoiceCommands.resolve(names, pool)
            notFound += r.notFound
            for (line in r.lines) when (kind) {
                VoiceAction.Kind.BOUGHT -> { ops.bought(line); steps += Step.Bought(line) }
                VoiceAction.Kind.REMOVE -> { ops.remove(line); steps += Step.Removed(line) }
                else -> { ops.missing(line, true); steps += Step.Missing(line) }
            }
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        previous = if (addedNames.isNotEmpty()) VoiceCommand.Add(addedNames) else previous
        val said = turn.reply.trim().ifBlank { if (addedNames.isNotEmpty()) VoiceReplies.added(addedNames) else VoiceReplies.DONE }
        val text = if (notFound.isEmpty()) said else "$said ${VoiceReplies.notFound(notFound)}"
        return VoiceReply(text, end = turn.end)
    }

    private suspend fun undo(): VoiceReply {
        val steps = undoSteps.removeLastOrNull() ?: return VoiceReply(VoiceReplies.NOTHING_TO_UNDO)
        for (step in steps.asReversed()) when (step) {
            is Step.Added -> ops.unAdd(step.itemId, step.before)
            is Step.Bought -> ops.reopen(step.line)
            is Step.Removed -> ops.restore(step.line)
            is Step.Missing -> ops.missing(step.line, false)
        }
        previous = null
        return VoiceReply(VoiceReplies.UNDONE)
    }

    private fun listForModel(): List<VoiceListLine> = ops.lines()
        .filter { it.status != LineStatus.REMOVED }
        .take(MAX_LINES_FOR_MODEL)
        .map { VoiceListLine(it.displayName, it.quantity?.format(), bought = it.status == LineStatus.BOUGHT, missing = it.missing) }

    private companion object {
        const val HISTORY = 6
        const val MAX_LINES_FOR_MODEL = 80
        /** After "להוסיף?", the verb alone is a yes. */
        val bareAdd = listOf("תוסיף", "תוסיפי", "הוסף", "הוסיפי", "תכניס", "תכניסי", "תרשום", "תרשמי").map(HebrewText::matchKey).toSet()
    }
}

/** What the assistant says back: short sentences, to be heard (no symbols, nothing that reads badly aloud). */
object VoiceReplies {
    const val GREETING = "כן? מה להוסיף לרשימה?"
    const val NOT_UNDERSTOOD = "לא הבנתי. אפשר להגיד למשל: תוסיף חלב ושני לחמים."
    const val NOT_AVAILABLE = "לא הבנתי, והעוזר החכם לא זמין כרגע. אפשר להגיד למשל: תוסיף חלב."
    const val WHAT_ELSE = "מה עוד?"
    const val OK_NOT_ADDED = "בסדר, לא הוספתי."
    const val BYE = "בשמחה. להתראות!"
    const val UNDONE = "ביטלתי."
    const val NOTHING_TO_UNDO = "אין מה לבטל."
    const val DONE = "בוצע."
    const val HELP = "אפשר להגיד למשל: תוסיף חלב ושני לחמים, קניתי עגבניות, תמחק בננות, נגמר החלב, " +
        "יש ביצים ברשימה, מה ברשימה, מה צריך לשקשוקה, או תבטל. כדי לסיים, להגיד זהו."

    /** Lines read aloud at most; the rest are counted. */
    private const val READ = 8

    fun added(names: List<String>) = "הוספתי ${HebrewText.nameList(names, READ)}."
    fun notFound(names: List<String>) = "לא מצאתי ברשימה את ${HebrewText.nameList(names, READ)}."

    fun bought(names: List<String>, notFound: List<String>) = buildString {
        if (names.isNotEmpty()) append("סימנתי כנקנה: ${HebrewText.nameList(names, READ)}.")
        if (notFound.isNotEmpty()) { if (isNotEmpty()) append(' '); append(notFound(notFound)) }
    }

    fun removed(names: List<String>, notFound: List<String>) = buildString {
        if (names.isNotEmpty()) append("הסרתי מהרשימה: ${HebrewText.nameList(names, READ)}.")
        if (notFound.isNotEmpty()) { if (isNotEmpty()) append(' '); append(notFound(notFound)) }
    }

    fun missing(names: List<String>, added: List<String>) = buildString {
        if (names.isNotEmpty()) append("סימנתי כחסר: ${HebrewText.nameList(names, READ)}, ובני הבית יקבלו הודעה.")
        if (added.isNotEmpty()) { if (isNotEmpty()) append(' '); append(added(added)) }
        if (isEmpty()) append(NOT_UNDERSTOOD)
    }

    fun has(found: List<ListLine>, notFound: List<String>) = buildString {
        if (found.isNotEmpty()) {
            val bought = found.filter { it.status == LineStatus.BOUGHT }
            val open = found - bought.toSet()
            if (open.isNotEmpty()) append("כן, ${HebrewText.nameList(open.map { spoken(it) }, READ)} ברשימה.")
            if (bought.isNotEmpty()) { if (isNotEmpty()) append(' '); append("${HebrewText.nameList(bought.map { it.displayName }, READ)} כבר נקנה.") }
        }
        if (notFound.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append("${HebrewText.nameList(notFound, READ)} לא ברשימה. להוסיף?")
        }
    }

    /** The list, read aloud: what is missing first, then what is left to buy. */
    fun list(lines: List<ListLine>): String {
        val needed = lines.filter { it.status == LineStatus.NEEDED }
        if (needed.isEmpty()) return if (lines.any { it.status == LineStatus.BOUGHT }) "הכול נקנה. הרשימה גמורה." else "הרשימה ריקה. מה להוסיף?"
        val missing = needed.filter { it.missing }
        val rest = needed - missing.toSet()
        return buildString {
            append(if (needed.size == 1) "ברשימה פריט אחד" else "ברשימה ${needed.size} פריטים")
            append(": ")
            if (missing.isNotEmpty()) {
                append("חסר בדחיפות ${HebrewText.nameList(missing.map { spoken(it) }, READ)}")
                if (rest.isNotEmpty()) append(", ועוד ")
            }
            if (rest.isNotEmpty()) append(HebrewText.nameList(rest.map { spoken(it) }, (READ - missing.size).coerceAtLeast(3)))
            append('.')
        }
    }

    /** Units as said aloud ("ק\"ג" is read badly by speech engines). */
    private fun spokenUnit(q: Quantity): String = when (q.unit) {
        QuantityUnit.PIECE -> "יחידות"
        QuantityUnit.PACKAGE -> if (q.amount == 1.0) "חבילה" else "חבילות"
        QuantityUnit.GRAM -> "גרם"
        QuantityUnit.KILOGRAM -> "קילו"
        QuantityUnit.MILLILITER -> "מיליליטר"
        QuantityUnit.LITER -> "ליטר"
    }

    /** A line as said: "2 ליטר חלב" rather than the name alone, when an amount was set. */
    private fun spoken(line: ListLine): String {
        val q = line.quantity ?: return line.displayName
        return when {
            q.unit == QuantityUnit.PIECE && q.amount == 1.0 -> line.displayName
            q.unit == QuantityUnit.PIECE -> "${Quantity.formatNumber(q.amount)} ${line.displayName}"
            else -> "${Quantity.formatNumber(q.amount)} ${spokenUnit(q)} ${line.displayName}"
        }
    }
}
