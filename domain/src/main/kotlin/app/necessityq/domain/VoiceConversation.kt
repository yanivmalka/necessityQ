package app.necessityq.domain

import kotlinx.coroutines.withTimeoutOrNull

/** One exchange of a voice conversation: what was said, and what the assistant answered. */
data class VoiceExchange(val said: String, val answer: String)

/**
 * A line of the list as the model is told about it (names, amounts and the supermarket section, [Category] name;
 * nothing about who).
 */
data class VoiceListLine(val name: String, val amount: String?, val bought: Boolean, val missing: Boolean, val category: String = Category.OTHER.name)

/** A product with the amount the household buys of it ("חלב", "2 ליטר"), as the model is told. */
data class VoiceProduct(val name: String, val amount: String?)

/**
 * What the model is told about the app now: the list, whether a trip is on, the saved recipes' names, what the
 * household usually buys and how much ([usual], for "כרגיל"), and what is about to run out by its rhythm ([due],
 * for "הקבועים", "מה עומד להיגמר").
 */
data class VoiceState(
    val list: List<VoiceListLine>,
    val shopping: Boolean,
    val recipes: List<String>,
    val usual: List<VoiceProduct> = emptyList(),
    val due: List<VoiceProduct> = emptyList(),
    /** Precise mode: before adding, the model asks the kind or brand and the amount that were not said. */
    val precise: Boolean = false,
    /** Conversational style: fuller, warmer answers, with a short explanation and a follow-up question when it fits. */
    val chatty: Boolean = false,
    /** The settings the assistant may turn on or off, and whether each is on now. */
    val settings: List<VoiceSettingState> = emptyList(),
)

/**
 * A setting as the model is told about it: its key (for the action), its name, whether it is on, and what it does
 * ([about], to explain it when asked).
 */
data class VoiceSettingState(val key: String, val label: String, val on: Boolean, val about: String = "")

/**
 * One thing the model asked to do (functions/src/voice.ts). For the list kinds, [item] names the product (for
 * bought / remove / missing / quantity / note / favorite, a line of the list); [text] is the note, the screen
 * ([VoiceScreen] name) or the recipe's name.
 */
data class VoiceAction(val kind: Kind, val item: InterpretedItem, val text: String? = null) {
    enum class Kind {
        ADD, BOUGHT, REMOVE, MISSING, QUANTITY, NOTE, FAVORITE,
        /** A line back to plain "to buy": not bought, not missing. */
        REOPEN,
        /** A line no longer a favourite. */
        UNFAVORITE,
        START_SHOPPING, FINISH_SHOPPING, CLEAR_BOUGHT, CLEAR_LIST, OPEN, RECIPE,
        /** Turn a setting on or off; [text] is its [VoiceSetting.key]. */
        SETTING_ON, SETTING_OFF,
        /** "כמה עולה [item]?": the phone answers from the branches' price files ([VoicePrices]); the model never says a price. */
        PRICE,
        /** How the assistant answers from now on; [text] is a [VoiceChange] name ("תוריד קצב" → SLOWER). */
        VOICE,
    }
}

/**
 * The model's answer to one sentence: what to do, what to say back, and whether the conversation is over. [ignored]:
 * the sentence was not said to the assistant (talk with someone in the room, the television), so nothing is done or said.
 */
data class VoiceTurn(val actions: List<VoiceAction>, val reply: String, val end: Boolean, val ignored: Boolean = false)

/**
 * Why the model could not answer, so the assistant says what is wrong instead of a bare "not available" (#125).
 * [spoken] is said to the household.
 */
enum class VoiceBrainProblem(val spoken: String, val actionable: Boolean) {
    OFFLINE("ואין חיבור לאינטרנט", true),
    SLOW("העוזר החכם לא ענה בזמן", false),
    LIMIT("ונגמרה המכסה היומית של ההבנה החכמה", true),
    NOT_SET_UP("העוזר החכם עוד לא הוגדר בשרת", false),
    NOT_SIGNED_IN("וצריך להיות מחוברים לחשבון", true),
    NOT_MEMBER("והחשבון לא מחובר לבית הזה", true),
    FAILED("העוזר החכם נתקל בתקלה", false),
}

/** Thrown by a [VoiceBrain] that could not ask the model, with the reason. */
class VoiceBrainUnavailable(val problem: VoiceBrainProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * Port: the assistant's understanding of what the phone's own reading can't follow ("מה צריך לשקשוקה?", "תוריד את
 * כל הירקות", "מה להכין לארוחת ערב?"): Gemini, through a cloud function. Null = nothing usable came back; a
 * [VoiceBrainUnavailable] tells why it could not be asked (offline, too slow, the limit).
 */
interface VoiceBrain {
    suspend fun understand(
        householdId: String,
        sentence: String,
        state: VoiceState,
        history: List<VoiceExchange>,
        people: Double,
    ): VoiceTurn?
}

/**
 * What the assistant may do in the app: the app's own operations, so a voice change is the same as a touch one (and
 * reaches the household, the undo and the recycle bin the same way). Of the settings, only on / off switches
 * ([VoiceSettings]); nothing here touches the account, the household's members or permissions: those stay by hand.
 */
interface VoiceListOps {
    /** The list as it is now. */
    fun lines(): List<ListLine>
    /** Items the household has bought before (to tell a known product from words that need reading). */
    fun known(): Collection<ItemIdentity>
    /** Adds [text] as typed in the quick-add box; the line's display name, or null when nothing was read. */
    suspend fun addText(text: String): String?
    suspend fun addItem(item: ProposedItem): String
    /** Adds [item] with the size of one pack for its line ([ListLine.packSize]: "3 בקבוקים של ליטר"). */
    suspend fun addItem(item: ProposedItem, packSize: Quantity?): String = addItem(item)
    suspend fun bought(line: ListLine)
    suspend fun remove(line: ListLine)
    suspend fun missing(line: ListLine, missing: Boolean)
    suspend fun reopen(line: ListLine)
    suspend fun restore(line: ListLine)
    /** Takes back an add: the line of [itemId] goes, or back to the amount it had ([before]). */
    suspend fun unAdd(itemId: String, before: ListLine?)

    suspend fun setQuantity(line: ListLine, quantity: Quantity?) {}
    /** Sets the amount and the size of one pack for the line (null: the household's pack again). */
    suspend fun setQuantity(line: ListLine, quantity: Quantity?, packSize: Quantity?) = setQuantity(line, quantity)
    /** The pack of the product the household chose for [itemId] ("חלב 3% טרה 2 ליטר"), or null when none was chosen. */
    fun packOf(itemId: String): Pack? = null
    suspend fun setNote(line: ListLine, note: String?) {}
    fun favorites(): Set<String> = emptySet()
    suspend fun setFavorite(itemId: String, on: Boolean) {}
    /** True while shopping ("בקנייה"), false while preparing the list. */
    fun shopping(): Boolean = false
    suspend fun setShopping(on: Boolean) {}
    /** "סיום קנייה", as the button does it; what happened, in one sentence. */
    suspend fun finishShopping(): String = ""
    /** Moves what was bought to the recycle bin; the lines moved. */
    suspend fun clearBought(): List<ListLine> = emptyList()
    /** Moves the whole list to the recycle bin; the lines moved. */
    suspend fun clearList(): List<ListLine> = emptyList()
    fun recipes(): List<Dish> = emptyList()
    suspend fun addRecipe(dish: Dish) {}
    suspend fun removeRecipe(dish: Dish) {}
    /** What is about to run out by the household's own rhythm ("בניית רשימה לשבוע"). */
    fun dueItems(): List<ProposedItem> = emptyList()
    /** The settings the assistant may change ([VoiceSettings] keys) and whether each is on; one not here can't be changed. */
    fun settings(): Map<String, Boolean> = emptyMap()
    suspend fun setSetting(key: String, on: Boolean) {}
    /** What the household buys regularly, most often first, each with the amount it usually buys ("כרגיל"). */
    fun usuals(): List<ProposedItem> = emptyList()
    /**
     * Prices for "כמה עולה חלב?": the household's main branch first, then the other branches it follows, each with its
     * products as loaded; empty when no branch is chosen or none is loaded.
     */
    suspend fun priceBranches(): List<VoicePriceBranch> = emptyList()
    /** The barcode of the product the household chose for an item, by the item's id; null when none is chosen. */
    fun preferredProduct(itemId: String): String? = null
    /** Per what weight prices by weight are said: per kilo or per 100 g, as the household shows them. */
    fun weightPriceUnit(): WeightPriceUnit = WeightPriceUnit.KILO
}

/**
 * What the assistant answers: [text] is shown and spoken; [end] closes the conversation after it is said, and
 * [open] is the screen to show then.
 */
data class VoiceReply(
    val text: String,
    val end: Boolean = false,
    val canUndo: Boolean = false,
    val open: VoiceScreen? = null,
    /** Nothing to say: what was heard was not said to the assistant, so it keeps listening. */
    val quiet: Boolean = false,
    /** How the assistant answers from now on ("תדבר לאט יותר"): the screen changes it before [text] is said. */
    val voice: VoiceChange? = null,
)

/**
 * A conversation with the voice assistant: it remembers what was said ("וגם לחם", "תמחק את זה"), asks before adding
 * what is not on the list ("יש חלב ברשימה?" → "לא. להוסיף?" → "כן"), acts in the app (amounts, notes, favourites, a
 * recipe, the weekly list, a trip, opening a screen), asks before what can't be taken back easily ("לסיים את
 * הקנייה?"), takes back its own changes ("תבטל"), and asks the model ([VoiceBrain]) only about what the phone could
 * not understand by itself ([VoiceCommands]).
 */
class VoiceConversation(
    private val householdId: String,
    private val ops: VoiceListOps,
    private val brain: VoiceBrain?,
    /** Precise mode (a setting): what is added is asked about until its kind, brand and amount are known. */
    private val precise: () -> Boolean = { false },
    /** Conversational style (a setting): the model answers in full sentences rather than in a word or two. */
    private val chatty: () -> Boolean = { false },
    private val people: () -> Double = { 0.0 },
    /** The time now, for small talk ("מה השעה?"). */
    private val now: () -> java.time.LocalDateTime = { java.time.LocalDateTime.now() },
    /**
     * The longest the household waits for the model. Past it, the phone answers by itself: a voice assistant that
     * keeps the household waiting is not a conversation.
     */
    private val brainWaitMs: Long = BRAIN_WAIT_MS,
) {
    private val history = ArrayDeque<VoiceExchange>()
    private var previous: VoiceCommand? = null
    /** What the assistant asked about ("להוסיף?", "בטוח?"), waiting for yes or no. */
    private var pending: Pending? = null
    private val undoSteps = ArrayDeque<List<Step>>()
    /** Why the model failed on the sentence being answered; null when it answered or was not asked. */
    private var brainProblem: VoiceBrainProblem? = null
    /** True when the model was asked about the sentence being answered and gave nothing. */
    private var brainFailed = false

    private sealed interface Pending {
        data class AddNames(val names: List<String>) : Pending
        data class AddItems(val items: List<ProposedItem>) : Pending
        /** A command that is carried out only after a yes. */
        data class Confirm(val command: VoiceCommand) : Pending
        /** "כמה ביצים?": a bare amount next ("שתיים", "12") sets the line [name]. */
        data class HowMany(val name: String) : Pending
    }

    /** One change, with what takes it back. */
    private sealed interface Step {
        data class Added(val itemId: String, val before: ListLine?) : Step
        data class Bought(val line: ListLine) : Step
        data class Removed(val line: ListLine) : Step
        data class Missing(val line: ListLine) : Step
        data class Changed(val before: ListLine) : Step
        data class Favorite(val itemId: String, val was: Boolean) : Step
        data class Shopping(val was: Boolean) : Step
        data class Recipe(val dish: Dish) : Step
        data class Setting(val key: String, val was: Boolean) : Step
        /** Marked bought before, now to buy again: undone by marking it bought. */
        data class Reopened(val line: ListLine) : Step
        /** In the recycle bin before, now back on the list. */
        data class Restored(val line: ListLine) : Step
        /** Missing before, now not. */
        data class Unmissed(val line: ListLine) : Step
    }

    val canUndo: Boolean get() = undoSteps.isNotEmpty()
    val exchanges: List<VoiceExchange> get() = history.toList()

    /** The product whose price was asked last, for "וכמה זה עולה בשופרסל?". */
    private var lastPriced: String? = null

    /** Turns in a row, before this one, that added products (a run of "חלב", "לחם", "ביצים"). */
    private var addStreak = 0
    private var addedNow = false

    /** The opening line, fitted to the moment: the hour, the list, and whether the household is shopping. */
    fun greeting(hour: Int): String = VoiceReplies.greeting(ops.lines(), ops.shopping(), hour)

    /** Of the recognition's guesses of one sentence, the one to answer: its items are products of the list or the house. */
    fun choose(guesses: List<String>): String? = VoiceHearing.best(guesses, knownNow())

    /** Words for the recognition to expect: what is on the list and what the household buys, then the catalogue. */
    fun hearingHints(): List<String> = VoiceHearing.hints(ops.lines().map { it.name } + ops.known().map { it.name })

    private fun knownNow(): Collection<ItemIdentity> =
        ops.known() + ops.lines().map { ItemIdentity(it.name, it.variant, it.category) }

    /** The answer to [sentence]; the app changes before it returns. */
    suspend fun respond(sentence: String): VoiceReply {
        addedNow = false
        val reply = answer(sentence.trim())
        // products said one after another: from the second on, the answer is short so the next can be said at once
        if (!reply.quiet) addStreak = if (addedNow) addStreak + 1 else 0
        // what was not said to the assistant stays in the conversation too: it can be what the next sentence means
        history.addLast(VoiceExchange(sentence.trim(), if (reply.quiet) VoiceReplies.NOT_FOR_ME else reply.text))
        while (history.size > HISTORY) history.removeFirst()
        return reply.copy(canUndo = canUndo)
    }

    private suspend fun answer(sentence: String): VoiceReply {
        if (sentence.isBlank()) return VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        val asked = pending
        pending = null
        val model = brain
        brainProblem = null
        brainFailed = false
        // "כמה ביצים?" answered with an amount alone ("שתיים", "12", "שתי חבילות")
        if (asked is Pending.HowMany) howMany(asked.name, sentence)?.let { return it }
        // "מה זה מצב מדויק?", "המבצעים מופעלים?", "אילו הגדרות יש?": answered from the settings themselves
        VoiceSettings.question(sentence)?.let { q -> settingAnswer(q)?.let { return VoiceReply(it) } }
        // "תכבה את המבצעים", "תפעיל מצב מדויק": a setting named clearly is changed at once
        VoiceSettings.parse(sentence)?.let { (setting, on) -> changeSetting(setting, on)?.let { return VoiceReply(it) } }
        // "ספר לי על עצמך", "מה שלומך", "מה השעה": answered at once on the phone, and a question asked before still waits
        VoiceSmallTalk.answer(sentence, now(), ops.lines().count { it.status == LineStatus.NEEDED }, ops.shopping())?.let {
            pending = asked
            return VoiceReply(it)
        }
        // "כמה עולה חלב?", "מה המחיר של 2 ליטר חלב 3%?", "איפה הכי זול קוטג'?": the exact prices of the price files,
        // answered on the phone; the model is never asked to say a price
        priceQuestion(sentence)?.let { return VoiceReply(it) }
        // free talk ("אממ תוסיף חלב, לא רגע, בעצם לחם כי באים אורחים") is the model's to understand: what is asked,
        // what is only thought aloud or said to someone else, and what to leave. A long sentence that is only a
        // long command ("אני צריך חלב ושני לחמים וגם ביצים ועגבניות") is done on the phone, at once.
        val talk = VoiceCommands.isTalk(sentence, byLength = false)
        if (model != null && talk) ask(model, sentence)?.let { return apply(it) }
        // without the model, the last thing said after a correction counts
        val command = VoiceCommands.parse(VoiceCommands.lastSaid(sentence), previous)
            ?: if (asked != null && HebrewText.matchKey(sentence) in bareYes) VoiceCommand.Yes else null

        when (command) {
            VoiceCommand.Yes -> return when (asked) {
                is Pending.AddNames -> add(VoiceCommand.Add(asked.names))
                is Pending.AddItems -> addItems(asked.items, VoiceReplies::added)
                is Pending.Confirm -> confirmed(asked.command)
                is Pending.HowMany, null -> VoiceReply(VoiceReplies.WHAT_ELSE)
            }
            VoiceCommand.No -> return VoiceReply(if (asked != null) VoiceReplies.OK_NOT_DONE else VoiceReplies.WHAT_ELSE)
            VoiceCommand.End -> return VoiceReply(VoiceReplies.BYE, end = true)
            VoiceCommand.Help -> return VoiceReply(VoiceReplies.HELP)
            VoiceCommand.Undo -> return undo()
            VoiceCommand.ReadList -> return VoiceReply(VoiceReplies.list(ops.lines(), ops.shopping()))
            VoiceCommand.Count -> return VoiceReply(VoiceReplies.count(ops.lines()))
            is VoiceCommand.Voice -> {
                // a word about the voice does not answer the question asked before it: that question still waits
                pending = asked
                return VoiceReply(VoiceReplies.voice(command.change), voice = command.change)
            }
            is VoiceCommand.ReadSection -> return VoiceReply(VoiceReplies.section(command.category, ops.lines()))
            is VoiceCommand.Add -> if (command.entries.any { VoiceCommands.usualOf(it) != null }) return addUsual(command)
            is VoiceCommand.Has -> {
                previous = command
                val r = VoiceCommands.resolve(command.names, ops.lines().filter { it.status != LineStatus.REMOVED })
                if (r.notFound.isNotEmpty()) pending = Pending.AddNames(r.notFound)
                return VoiceReply(VoiceReplies.has(r.lines, r.notFound))
            }
            is VoiceCommand.Open -> return VoiceReply(VoiceReplies.opening(command.screen), end = true, open = command.screen)
            VoiceCommand.StartShopping -> return startShopping()
            VoiceCommand.FinishShopping, VoiceCommand.ClearBought, VoiceCommand.ClearList -> return askFirst(command)
            VoiceCommand.WeekList -> return weekList()
            is VoiceCommand.SetQuantity -> setQuantity(command)?.let { return it }
            is VoiceCommand.Favorite -> favorite(command.names, command.on)?.let { return it }
            is VoiceCommand.Reopen -> reopen(command.names, cancel = false)?.let { return it }
            is VoiceCommand.Cancel -> reopen(command.names, cancel = true)?.let { return it }
            is VoiceCommand.Note -> note(command)?.let { return it }
            is VoiceCommand.AddRecipe -> recipe(command.name)?.let { return it }
            else -> Unit
        }

        // the model is asked when the phone did not follow, heard words that are not a product it knows,
        // or named lines that are not on the list ("תוריד את כל הירקות": a group, not a line called so)
        val unclear = when (command) {
            null, is VoiceCommand.SetQuantity, is VoiceCommand.Favorite, is VoiceCommand.AddRecipe,
            is VoiceCommand.Reopen, is VoiceCommand.Cancel, is VoiceCommand.Note -> true
            // precise mode: the model asks the kind, brand and amount that were not said, before adding
            is VoiceCommand.Add -> precise() || command.entries.any { QuickAddIntent.needsReading(it, ops.known()) }
            is VoiceCommand.Bought -> VoiceCommands.resolve(command.names, ops.lines().filter { it.status == LineStatus.NEEDED }).notFound.isNotEmpty()
            is VoiceCommand.Remove -> VoiceCommands.resolve(command.names, ops.lines().filter { it.status != LineStatus.REMOVED }).notFound.isNotEmpty()
            // "נגמר ה..." with words that are no product the house knows, and not on the list: the model reads them
            is VoiceCommand.Missing -> VoiceCommands.resolve(command.names, ops.lines().filter { it.status != LineStatus.REMOVED }).notFound
                .any { QuickAddIntent.needsReading(it, ops.known()) }
            else -> false
        }
        if (unclear && model != null && !talk) ask(model, sentence)?.let { return apply(it) }
        return when (command) {
            // the model could not read words that are not a known product ("אוסף חלב"): asked, not written as they are
            is VoiceCommand.Add -> if (brainFailed) addClear(command) else add(command)
            is VoiceCommand.Bought, is VoiceCommand.Remove, is VoiceCommand.Missing -> change(command)
            is VoiceCommand.SetQuantity -> VoiceReply(VoiceReplies.notFound(listOf(command.name)))
            is VoiceCommand.Favorite -> VoiceReply(VoiceReplies.notFound(command.names))
            is VoiceCommand.Reopen -> VoiceReply(VoiceReplies.notFound(command.names))
            is VoiceCommand.Cancel -> VoiceReply(VoiceReplies.notFound(command.names))
            is VoiceCommand.Note -> VoiceReply(VoiceReplies.NOTE_HOW)
            is VoiceCommand.AddRecipe -> VoiceReply(VoiceReplies.noRecipe(command.name))
            else -> VoiceReply(if (model == null || command != null) VoiceReplies.NOT_UNDERSTOOD else VoiceReplies.notAvailable(brainProblem))
        }
    }

    /** The product talked about just before, for "כמה זה עולה?". */
    private fun lastProduct(): String? = lastPriced ?: (previous as? VoiceCommand.Add)?.entries?.lastOrNull()

    /** The answer to a price question in [sentence]; null when it asks no price. */
    private suspend fun priceQuestion(sentence: String): String? {
        val said = VoiceCommands.lastSaid(sentence)
        VoicePrices.question(said, lastProduct()) ?: return null
        val branches = ops.priceBranches()
        val q = VoicePrices.question(said, lastProduct(), branches.map { it.title }) ?: return null
        return price(q, branches)
    }

    /** The spoken prices of [q] ([VoicePrices.answer]), remembered for "וכמה זה עולה ב...". */
    private suspend fun price(q: VoicePrices.Question, branches: List<VoicePriceBranch>? = null): String {
        lastPriced = q.displayName
        val itemId = lineFor(q.displayName)?.itemId ?: ItemIdentity(q.name, q.variant, Category.OTHER).id
        return VoicePrices.answer(
            q, branches ?: ops.priceBranches(), ops.preferredProduct(itemId), ops.weightPriceUnit(),
            nowLocal = now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")),
        )
    }

    /** The model's answer to [sentence], or null (with [brainFailed] and [brainProblem] set) when it gave none. */
    private suspend fun ask(model: VoiceBrain, sentence: String): VoiceTurn? {
        val turn = try {
            withTimeoutOrNull(brainWaitMs) { model.understand(householdId, sentence, stateForModel(), history.toList(), people()) }
                ?: throw VoiceBrainUnavailable(VoiceBrainProblem.SLOW)
        } catch (e: VoiceBrainUnavailable) {
            brainProblem = e.problem
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            brainProblem = VoiceBrainProblem.FAILED
            null
        }
        if (turn == null) brainFailed = true
        return turn
    }

    /**
     * Adds what was clearly understood; words the model should have read and could not ("אוסף חלב") are offered
     * back as heard, and added only after a yes.
     */
    private suspend fun addClear(command: VoiceCommand.Add): VoiceReply {
        val (unclear, clear) = command.entries.partition { QuickAddIntent.needsReading(it, ops.known()) }
        val done = if (clear.isNotEmpty()) add(VoiceCommand.Add(clear)) else null
        if (unclear.isEmpty()) return done ?: VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        pending = Pending.AddNames(unclear)
        val before = done?.text?.takeIf { it != VoiceReplies.NOT_UNDERSTOOD }?.let { "$it " }.orEmpty()
        return VoiceReply(before + VoiceReplies.unsure(unclear, brainProblem))
    }

    private suspend fun add(command: VoiceCommand.Add): VoiceReply {
        previous = command
        val steps = mutableListOf<Step>()
        val outcome = VoiceReplies.AddOutcome()
        val lines = ops.lines()
        // the same product said twice in one sentence ("ביצים וביצים") is one line, and how many is asked: the list
        // read back after an add can lag behind it, so a second add of it would make a second line
        val ids = command.entries.map { QuickEntryParser.parse(it)?.item?.id }
        val repeated = command.entries.indices.firstOrNull { i -> ids[i] != null && ids.indexOf(ids[i]) < i }
            ?.let { QuickEntryParser.parse(command.entries[it])?.item?.displayName }
        var noAmount: String? = null
        val rounded = mutableListOf<String>()
        for ((i, entry) in command.entries.withIndex()) {
            if (ids[i] != null && ids.indexOf(ids[i]) < i) continue
            val parsed = QuickEntryParser.parse(entry)
            val before = beforeAdding(entry)
            val boughtBefore = parsed?.item?.id?.let { id ->
                ops.shopping() && before == null && lines.any { it.itemId == id && it.status == LineStatus.BOUGHT }
            } ?: false
            // an amount is recorded in packs of a size the item is sold in ("3 ליטר חלב": 3 of 1 ליטר; #82, #170)
            val sized = parsed?.let { sized(it.item, it.quantity) }
            val shown = (if (sized != null && parsed != null) ops.addItem(ProposedItem(parsed.item, sized.quantity), sized.packSize) else ops.addText(entry)) ?: continue
            sized?.said?.let { rounded += it }
            parsed?.item?.id?.let { id -> steps += Step.Added(id, before) }
            when {
                before != null && parsed?.quantity != null -> outcome.updated += shown
                before != null -> outcome.already += shown
                boughtBefore -> outcome.again += shown
                else -> outcome.added += shown
            }
            if (parsed?.quantity == null && noAmount == null && before == null) noAmount = shown
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        if (outcome.isEmpty()) return VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        // only new lines make a run: "כבר ברשימה" is not one more product said
        addedNow = outcome.added.isNotEmpty() || outcome.again.isNotEmpty()
        val said = VoiceReplies.added(outcome, addStreak) + rounded.joinToString("") { " $it" }
        // precise mode without the model: the phone asks the amount itself
        val ask = repeated ?: noAmount?.takeIf { precise() }
        if (ask == null) return VoiceReply(said)
        pending = Pending.HowMany(ask)
        val question = if (repeated != null) VoiceReplies.saidTwice(repeated) else VoiceReplies.howMany(ask)
        return VoiceReply("${said.removeSuffix(" ${VoiceReplies.WHAT_ELSE}")} $question")
    }

    /** Turns [setting] on or off, and says so; null when this app can't change it. */
    private suspend fun changeSetting(setting: VoiceSetting, on: Boolean, steps: MutableList<Step>? = null): String? {
        val was = ops.settings()[setting.key] ?: return null
        if (was == on) return VoiceReplies.settingAlready(setting.label, on)
        ops.setSetting(setting.key, on)
        val step = Step.Setting(setting.key, was)
        if (steps != null) steps += step else undoSteps.addLast(listOf(step))
        return VoiceReplies.setting(setting.label, on)
    }

    /** The answer to a question about the settings; null when it names one this app does not let the assistant change. */
    private fun settingAnswer(q: VoiceSettings.Question): String? {
        val now = ops.settings()
        return when (q) {
            is VoiceSettings.Question.About -> now[q.setting.key]?.let { VoiceReplies.settingAbout(q.setting, it) }
            is VoiceSettings.Question.IsOn -> now[q.setting.key]?.let { VoiceReplies.settingState(q.setting.label, it) }
            is VoiceSettings.Question.Which -> {
                val known = now.mapNotNull { (key, on) -> VoiceSettings.byKey(key)?.let { it to on } }
                VoiceReplies.settings(known, q.on)
            }
        }
    }

    /** The amount answering "כמה [name]?", set on its line; null when [sentence] is not an amount of it. */
    private suspend fun howMany(name: String, sentence: String): VoiceReply? {
        if (sentence.split(' ').count { it.isNotBlank() } > 4) return null
        val line = lineFor(name) ?: return null
        val quantity = listOf(sentence, "$sentence ${line.displayName}").firstNotNullOfOrNull { s ->
            QuickEntryParser.parse(s)?.takeIf { it.item.id == line.itemId }?.quantity
        } ?: return null
        return changeAmount(line, quantity)
    }

    private suspend fun addItems(items: List<ProposedItem>, say: (List<String>) -> String): VoiceReply {
        val steps = mutableListOf<Step>()
        val rounded = mutableListOf<String>()
        val names = items.map { asked ->
            val sized = sized(asked.identity, asked.quantity)
            sized?.said?.let { rounded += it }
            val p = sized?.let { asked.copy(quantity = it.quantity) } ?: asked
            val before = ops.lines().firstOrNull { it.itemId == p.identity.id && it.status == LineStatus.NEEDED }
            steps += Step.Added(p.identity.id, before)
            ops.addItem(p, sized?.packSize)
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        previous = if (names.isNotEmpty()) VoiceCommand.Add(names) else previous
        return VoiceReply(say(names) + rounded.joinToString("") { " $it" })
    }

    /** The household's usual of [name] ("חלב" → 2 ליטר חלב 3%), or null when it has none. */
    private fun usualFor(name: String): ProposedItem? {
        val usuals = ops.usuals()
        if (usuals.isEmpty()) return null
        val id = ItemIdentity.fromText(name).id
        usuals.firstOrNull { it.identity.id == id }?.let { return it }
        val key = HebrewText.matchKey(name)
        return usuals.firstOrNull { HebrewText.matchKey(it.identity.name) == key || HebrewText.matchKey(it.identity.displayName) == key }
    }

    /**
     * "תוסיף חלב כרגיל": the amount and kind the household buys, for each product named; what it has no usual of is
     * added as said.
     */
    private suspend fun addUsual(command: VoiceCommand.Add): VoiceReply {
        val steps = mutableListOf<Step>()
        val added = mutableListOf<String>()
        val unknown = mutableListOf<String>()
        // "חלב וביצים כרגיל": the usual is asked for all that was named
        for (entry in command.entries) {
            val name = VoiceCommands.usualOf(entry) ?: entry
            val usualSized = usualFor(name)?.let { u -> u to sized(u.identity, u.quantity) }
            val usual = usualSized?.let { (u, sized) -> sized?.let { u.copy(quantity = it.quantity) } ?: u }
            if (usual != null) {
                val before = ops.lines().firstOrNull { it.itemId == usual.identity.id && it.status == LineStatus.NEEDED }
                ops.addItem(usual, usualSized.second?.packSize)
                steps += Step.Added(usual.identity.id, before)
                added += VoiceReplies.spoken(usual)
                continue
            }
            val text = name
            unknown += text
            val before = beforeAdding(text)
            ops.addText(text)?.also { shown ->
                QuickEntryParser.parse(text)?.item?.id?.let { id -> steps += Step.Added(id, before) }
                added += shown
            }
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        previous = VoiceCommand.Add(command.entries.map { VoiceCommands.usualOf(it) ?: it })
        if (added.isEmpty()) return VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        return VoiceReply(VoiceReplies.added(added) + if (unknown.isEmpty()) "" else " " + VoiceReplies.noUsual(unknown))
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
                val said = VoiceReplies.bought(r.lines.map { it.displayName }, r.notFound)
                // in the shop: how much is left, and after the last one, whether to finish
                if (!ops.shopping() || r.lines.isEmpty()) said
                else {
                    val left = needed.size - r.lines.size
                    if (left == 0) pending = Pending.Confirm(VoiceCommand.FinishShopping)
                    "$said ${VoiceReplies.left(left)}"
                }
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

    /** The line [name] means: one still to buy first, else any on the list. */
    private fun lineFor(name: String): ListLine? {
        val open = ops.lines().filter { it.status != LineStatus.REMOVED }
        val needed = open.filter { it.status == LineStatus.NEEDED }
        return VoiceCommands.resolve(listOf(name), needed).lines.firstOrNull() ?: VoiceCommands.resolve(listOf(name), open).lines.firstOrNull()
    }

    /** Null when the line is not on the list (then the model may know better). */
    private suspend fun setQuantity(command: VoiceCommand.SetQuantity): VoiceReply? {
        val line = lineFor(command.name) ?: return null
        val quantity = QuickEntryParser.parse("${command.amount} ${line.displayName}")?.quantity ?: return null
        return changeAmount(line, quantity)
    }

    /** Sets the amount of [line], in packs of a size the item is sold in, and says so. */
    private suspend fun changeAmount(line: ListLine, quantity: Quantity): VoiceReply {
        previous = VoiceCommand.Add(listOf(line.displayName))
        val sized = sized(line.identity, quantity)
        if (sized?.packSize != null) ops.setQuantity(line, sized.quantity, sized.packSize) else ops.setQuantity(line, sized?.quantity ?: quantity)
        undoSteps.addLast(listOf(Step.Changed(line)))
        val size = sized?.packSize
        val said = when {
            sized == null -> VoiceReplies.quantity(line.displayName, quantity)
            size != null -> VoiceReplies.quantity(line.displayName, sized.quantity).removeSuffix(".") + ", " +
                VoiceReplies.packs(size, Math.round(sized.quantity.baseAmount / size.baseAmount).toInt()) + "."
            else -> sized.said ?: VoiceReplies.quantity(line.displayName, sized.quantity)
        }
        return VoiceReply(said)
    }

    /** An amount as it is recorded: the amount, the size of one pack for the line, and what to say about it. */
    private data class Sized(val quantity: Quantity, val packSize: Quantity?, val said: String?)

    /**
     * [q] of [item] in packs of a size it is sold in, for every product (#82, #170). Milk comes in 1, 1.5 and 2 ליטר:
     *  - "3 ליטר חלב": a size that makes it exactly, the household's own first, else the smallest: 3 of 1 ליטר;
     *  - "שלוש חלב" (packs, no measure): that many of the smallest size, 3 of 1 ליטר;
     *  - no size makes it exactly ("500 גרם סוכר"): whole packs of the smallest, rounded up (1 קילו), as the till does;
     *  - items sold in packs of pieces (eggs: 6, 12, 30): whole packs of pieces ("15 ביצים" are 18).
     * Null when there is no amount or nothing is known about the item's packs: then it is kept as said.
     */
    private fun sized(item: ItemIdentity, q: Quantity?): Sized? {
        if (q == null) return null
        val sizes = PackSizes.sizesFor(item.name, item.variant)
        if (sizes.isEmpty()) return householdPacks(item, q)
        val dim = sizes.first().dimension
        if (dim == Dimension.COUNT) return soldInPacks(item, q)
        val name = item.displayName
        if (q.dimension == Dimension.COUNT) {
            val n = kotlin.math.ceil(q.amount - 1e-9).toInt().coerceAtLeast(1)
            val size = sizes.first()
            val total = Quantity.fromBase(size.baseAmount * n, dim)
            return Sized(total, size, VoiceReplies.sized(name, total, size, n, changed = false))
        }
        if (q.dimension != dim) return null
        fun packsOf(s: Quantity): Int? {
            val n = q.baseAmount / s.baseAmount
            return if (n > 1 - 1e-6 && kotlin.math.abs(n - Math.round(n)) < 1e-6) Math.round(n).toInt() else null
        }
        val own = ops.packOf(item.id)?.takeIf { it.pieces == 1 }?.each?.takeIf { it.dimension == dim }
        val exact = own?.takeIf { packsOf(it) != null } ?: sizes.firstOrNull { packsOf(it) != null }
        if (exact != null) return Sized(q, exact, VoiceReplies.sized(name, q, exact, packsOf(exact)!!, changed = false))
        val smallest = sizes.first()
        val n = kotlin.math.ceil(q.baseAmount / smallest.baseAmount - 1e-9).toInt().coerceAtLeast(1)
        val total = Quantity.fromBase(smallest.baseAmount * n, dim)
        return Sized(total, smallest, VoiceReplies.sized(name, total, smallest, n, changed = true))
    }

    /** An item with no known pack sizes: whole packs of the product the household chose for it, if any. */
    private fun householdPacks(item: ItemIdentity, q: Quantity): Sized? {
        val pack = ops.packOf(item.id) ?: return null
        val content = pack.asContent(q)
        val n = pack.packsIn(content) ?: return null
        if (n > 1 - 1e-6 && kotlin.math.abs(n - Math.round(n)) < 1e-6) return null
        val whole = pack.covering(content) ?: return null
        val packs = pack.packsIn(whole)?.let { Math.round(it).toInt() } ?: return null
        return Sized(whole, null, VoiceReplies.wholePacks(item.displayName, whole, pack, packs))
    }

    /** Packs of pieces ("15 ביצים" are 18: a pack of 12 and one of 6); null when it already is whole packs. */
    private fun soldInPacks(item: ItemIdentity, q: Quantity): Sized? {
        val whole = PackSizes.toBuy(item.name, q, item.variant) ?: return null
        if (kotlin.math.abs(whole.baseAmount - q.baseAmount) < 1e-9) return null
        return Sized(whole, null, VoiceReplies.soldInPacks(item.displayName, whole, PackSizes.sizesFor(item.name, item.variant)))
    }

    private suspend fun favorite(names: List<String>, on: Boolean = true): VoiceReply? {
        val r = VoiceCommands.resolve(names, ops.lines().filter { it.status != LineStatus.REMOVED })
        if (r.lines.isEmpty()) return null
        val now = ops.favorites()
        val steps = r.lines.map { line ->
            ops.setFavorite(line.itemId, on)
            Step.Favorite(line.itemId, was = line.itemId in now)
        }
        undoSteps.addLast(steps)
        previous = VoiceCommand.Favorite(r.lines.map { it.displayName }, on)
        val shown = r.lines.map { it.displayName }
        return VoiceReply(if (on) VoiceReplies.favorite(shown, r.notFound) else VoiceReplies.unfavorite(shown, r.notFound))
    }

    /**
     * "לא קניתי את החלב", "מצאתי ביצים", "תחזיר את הלחם לרשימה": each line named back to plain "to buy" (not bought,
     * not missing, out of the recycle bin). [cancel] ("תבטל את החלב"): a line with no such mark is taken off the list
     * instead. Null when no line was found (then the model may know better).
     */
    private suspend fun reopen(names: List<String>, cancel: Boolean): VoiceReply? {
        val lines = ops.lines()
        val marked = lines.filter { it.status == LineStatus.BOUGHT || (it.status == LineStatus.NEEDED && it.missing) }
        val first = VoiceCommands.resolve(names, marked)
        // then what is in the recycle bin ("תחזיר את הלחם"), or for "תבטל", a plain line to take off
        val pool = if (cancel) lines.filter { it.status == LineStatus.NEEDED } else lines.filter { it.status == LineStatus.REMOVED }
        val second = VoiceCommands.resolve(first.notFound, pool)
        if (first.lines.isEmpty() && second.lines.isEmpty()) return null
        val steps = mutableListOf<Step>()
        val reopened = mutableListOf<String>()
        val unmissed = mutableListOf<String>()
        val restored = mutableListOf<String>()
        val removed = mutableListOf<String>()
        for (line in first.lines) {
            if (line.status == LineStatus.BOUGHT) {
                ops.reopen(line); steps += Step.Reopened(line); reopened += line.displayName
            } else {
                ops.missing(line, false); steps += Step.Unmissed(line); unmissed += line.displayName
            }
        }
        for (line in second.lines) {
            if (cancel) {
                ops.remove(line); steps += Step.Removed(line); removed += line.displayName
            } else {
                ops.restore(line.copy(status = LineStatus.NEEDED)); steps += Step.Restored(line); restored += line.displayName
            }
        }
        undoSteps.addLast(steps)
        val all = reopened + unmissed + restored + removed
        previous = VoiceCommand.Reopen(all)
        return VoiceReply(VoiceReplies.reopened(reopened, unmissed, restored, removed, second.notFound))
    }

    /**
     * "תוסיף הערה לחלב 3 אחוז": the line is the longest run of words after "הערה" that names a line of the list, the
     * note what follows it. Null when no line is named (then the model may know better).
     */
    private suspend fun note(command: VoiceCommand.Note): VoiceReply? {
        val open = ops.lines().filter { it.status != LineStatus.REMOVED }
        if (open.isEmpty()) return null
        val words = command.said.split(' ').filter { it.isNotBlank() }
        fun bare(w: String): String {
            var k = HebrewText.matchKey(w)
            for (p in listOf("של", "על", "ל", "ב", "מ")) if (k.length > p.length + 1 && k.startsWith(p)) { k = k.removePrefix(p); break }
            return k
        }
        // "של החלב", "על הלחם": the joining word on its own
        val start = if (words.firstOrNull()?.let(HebrewText::matchKey) in setOf("של", "על", "ל", "ב", "מ")) 1 else 0
        val said = words.drop(start)
        if (said.isEmpty()) return null
        fun nameOf(n: Int) = (listOf(bare(said[0])) + said.subList(1, n).map(HebrewText::matchKey)).joinToString(" ")
        fun exact(name: String) = open.firstOrNull { l ->
            HebrewText.matchKey(l.displayName).let { it == name || it == name.removePrefix("ה") }
        }
        val most = if (command.clear) said.size else said.size - 1
        var line: ListLine? = null
        var used = 0
        for (n in minOf(most, 4) downTo 1) exact(nameOf(n))?.let { if (line == null) { line = it; used = n } }
        if (line == null) for (n in 1..minOf(most, 4)) {
            VoiceCommands.resolve(listOf(nameOf(n)), open).lines.firstOrNull()?.let { if (line == null) { line = it; used = n } }
        }
        val target = line ?: return null
        val text = if (command.clear) null else said.drop(used)
            .dropWhile { HebrewText.matchKey(it) in setOf("ש", "שזה", "שיהיה", "שתהיה", "לכתוב", "כתוב", ":", "-") }
            .joinToString(" ").trim().trimStart(':', '-', ' ').removePrefix("ש").trim().ifBlank { null }
        if (!command.clear && text == null) return null
        ops.setNote(target, text)
        undoSteps.addLast(listOf(Step.Changed(target)))
        previous = VoiceCommand.Add(listOf(target.displayName))
        return VoiceReply(if (text == null) VoiceReplies.noteCleared(target.displayName) else VoiceReplies.noted(target.displayName, text))
    }

    /** The saved recipe [name] means ("שקשוקה", "לשקשוקה", "של עוגה"), or null. */
    private fun dishFor(name: String): Dish? {
        val dishes = ops.recipes()
        if (dishes.isEmpty()) return null
        val key = HebrewText.matchKey(name)
        val tries = listOf(key, key.removePrefix("ל"), key.removePrefix("ה"), key.removePrefix("ל").removePrefix("ה")).distinct().filter { it.isNotBlank() }
        for (t in tries) {
            dishes.firstOrNull { HebrewText.matchKey(it.name) == t }?.let { return it }
        }
        for (t in tries) {
            dishes.firstOrNull { HebrewText.matchKey(it.name).startsWith(t) || t.startsWith(HebrewText.matchKey(it.name)) }?.let { return it }
        }
        return null
    }

    private suspend fun recipe(name: String): VoiceReply? {
        val dish = dishFor(name) ?: return null
        ops.addRecipe(dish)
        undoSteps.addLast(listOf(Step.Recipe(dish)))
        return VoiceReply(VoiceReplies.recipe(dish.name))
    }

    private suspend fun startShopping(): VoiceReply {
        if (ops.shopping()) return VoiceReply(VoiceReplies.ALREADY_SHOPPING)
        ops.setShopping(true)
        undoSteps.addLast(listOf(Step.Shopping(was = false)))
        return VoiceReply(VoiceReplies.SHOPPING)
    }

    private fun weekList(): VoiceReply {
        val onList = ops.lines().filter { it.status == LineStatus.NEEDED }.map { it.itemId }.toSet()
        val items = ops.dueItems().filter { it.identity.id !in onList }
        if (items.isEmpty()) return VoiceReply(VoiceReplies.NOTHING_DUE)
        pending = Pending.AddItems(items)
        return VoiceReply(VoiceReplies.due(items.map { it.identity.displayName }))
    }

    /** What can't be taken back easily is asked first ("לסיים את הקנייה?"); nothing to do is said at once. */
    private fun askFirst(command: VoiceCommand): VoiceReply {
        val lines = ops.lines()
        val question = when (command) {
            VoiceCommand.FinishShopping ->
                if (!ops.shopping()) return VoiceReply(VoiceReplies.NOT_SHOPPING) else VoiceReplies.confirmFinish(lines)
            VoiceCommand.ClearBought -> {
                val n = lines.count { it.status == LineStatus.BOUGHT }
                if (n == 0) return VoiceReply(VoiceReplies.NOTHING_BOUGHT) else VoiceReplies.confirmClearBought(n)
            }
            VoiceCommand.ClearList -> {
                val n = lines.count { it.status != LineStatus.REMOVED }
                if (n == 0) return VoiceReply(VoiceReplies.EMPTY) else VoiceReplies.confirmClearList(n)
            }
            else -> return VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
        }
        pending = Pending.Confirm(command)
        return VoiceReply(question)
    }

    private suspend fun confirmed(command: VoiceCommand): VoiceReply = when (command) {
        VoiceCommand.FinishShopping -> VoiceReply(VoiceReplies.finished(ops.finishShopping()))
        VoiceCommand.ClearBought -> {
            val moved = ops.clearBought()
            if (moved.isNotEmpty()) undoSteps.addLast(moved.map { Step.Removed(it) })
            VoiceReply(VoiceReplies.cleared(moved.size))
        }
        VoiceCommand.ClearList -> {
            val moved = ops.clearList()
            if (moved.isNotEmpty()) undoSteps.addLast(moved.map { Step.Removed(it) })
            VoiceReply(VoiceReplies.cleared(moved.size))
        }
        else -> VoiceReply(VoiceReplies.NOT_UNDERSTOOD)
    }

    /** Carries out the model's turn; its reply is said, and what could not be done is added to it. */
    private suspend fun apply(turn: VoiceTurn): VoiceReply {
        if (turn.ignored) return VoiceReply("", quiet = true)
        val steps = mutableListOf<Step>()
        val notFound = mutableListOf<String>()
        val addedNames = mutableListOf<String>()
        val extra = mutableListOf<String>()
        fun nameOf(a: VoiceAction) = listOfNotNull(a.item.name, a.item.variant).joinToString(" ")
        fun of(kind: VoiceAction.Kind) = turn.actions.filter { it.kind == kind }

        // what can't be taken back easily is asked first, instead of the model's own words
        for ((kind, command) in listOf(
            VoiceAction.Kind.FINISH_SHOPPING to VoiceCommand.FinishShopping,
            VoiceAction.Kind.CLEAR_LIST to VoiceCommand.ClearList,
            VoiceAction.Kind.CLEAR_BOUGHT to VoiceCommand.ClearBought,
        )) if (of(kind).isNotEmpty()) return askFirst(command)

        for (asked in QuickAddIntent.proposals(of(VoiceAction.Kind.ADD).map { it.item })) {
            val sized = sized(asked.identity, asked.quantity)
            sized?.said?.let { extra += it }
            val p = sized?.let { asked.copy(quantity = it.quantity) } ?: asked
            val before = ops.lines().firstOrNull { it.itemId == p.identity.id && it.status == LineStatus.NEEDED }
            addedNames += ops.addItem(p, sized?.packSize)
            steps += Step.Added(p.identity.id, before)
        }
        for (kind in listOf(VoiceAction.Kind.BOUGHT, VoiceAction.Kind.REMOVE, VoiceAction.Kind.MISSING)) {
            val names = of(kind).map(::nameOf)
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
        for (a in of(VoiceAction.Kind.QUANTITY)) {
            val line = lineFor(nameOf(a)) ?: run { notFound += nameOf(a); null } ?: continue
            val amount = a.item.amount ?: continue
            val unit = units[a.item.unit] ?: line.quantity?.unit ?: QuantityUnit.PIECE
            val sized = sized(line.identity, Quantity(amount, unit))
            sized?.said?.let { extra += it }
            if (sized?.packSize != null) ops.setQuantity(line, sized.quantity, sized.packSize) else ops.setQuantity(line, sized?.quantity ?: Quantity(amount, unit))
            steps += Step.Changed(line)
        }
        for (a in of(VoiceAction.Kind.NOTE)) {
            val line = lineFor(nameOf(a)) ?: run { notFound += nameOf(a); null } ?: continue
            ops.setNote(line, a.text?.trim()?.ifBlank { null })
            steps += Step.Changed(line)
        }
        val favorites = ops.favorites()
        for (a in of(VoiceAction.Kind.FAVORITE)) {
            val line = lineFor(nameOf(a)) ?: run { notFound += nameOf(a); null } ?: continue
            ops.setFavorite(line.itemId, true)
            steps += Step.Favorite(line.itemId, was = line.itemId in favorites)
        }
        for (a in of(VoiceAction.Kind.UNFAVORITE)) {
            val line = lineFor(nameOf(a)) ?: run { notFound += nameOf(a); null } ?: continue
            ops.setFavorite(line.itemId, false)
            steps += Step.Favorite(line.itemId, was = line.itemId in favorites)
        }
        val reopenNames = of(VoiceAction.Kind.REOPEN).map(::nameOf)
        if (reopenNames.isNotEmpty()) {
            val r = VoiceCommands.resolve(reopenNames, ops.lines().filter { it.status == LineStatus.BOUGHT || (it.status == LineStatus.NEEDED && it.missing) })
            notFound += r.notFound
            for (line in r.lines) {
                if (line.status == LineStatus.BOUGHT) { ops.reopen(line); steps += Step.Reopened(line) }
                else { ops.missing(line, false); steps += Step.Unmissed(line) }
            }
        }
        for (a in of(VoiceAction.Kind.RECIPE)) {
            val dish = dishFor(a.text ?: a.item.name)
            if (dish == null) { extra += VoiceReplies.noRecipe(a.text ?: a.item.name); continue }
            ops.addRecipe(dish)
            steps += Step.Recipe(dish)
        }
        // the model's reply says what it did; the phone's words are said only when the model said nothing
        val settingSaid = mutableListOf<String>()
        for (kind in listOf(VoiceAction.Kind.SETTING_ON, VoiceAction.Kind.SETTING_OFF)) for (a in of(kind)) {
            val setting = a.text?.let(VoiceSettings::byKey)
            val said = setting?.let { changeSetting(it, kind == VoiceAction.Kind.SETTING_ON, steps) }
            if (said == null) extra += VoiceReplies.NO_SUCH_SETTING else settingSaid += said
        }
        // prices are the phone's to say, from the price files, never the model's
        val prices = of(VoiceAction.Kind.PRICE).filter { it.item.name.isNotBlank() }.take(MAX_PRICES_PER_TURN).map { a ->
            val q = units[a.item.unit]?.let { u -> a.item.amount?.takeIf { it > 0 }?.let { Quantity(it, u) } }
            price(VoicePrices.Question(a.item.name, a.item.variant, q, where = a.text == "WHERE"))
        }
        if (of(VoiceAction.Kind.START_SHOPPING).isNotEmpty() && !ops.shopping()) {
            ops.setShopping(true)
            steps += Step.Shopping(was = false)
        }
        if (steps.isNotEmpty()) undoSteps.addLast(steps)
        previous = if (addedNames.isNotEmpty()) VoiceCommand.Add(addedNames) else previous

        val open = of(VoiceAction.Kind.OPEN).firstNotNullOfOrNull { a -> VoiceScreen.entries.firstOrNull { it.name == a.text } }
        val voice = of(VoiceAction.Kind.VOICE).lastNotNullOfOrNull { a -> VoiceChange.entries.firstOrNull { it.name == a.text } }
        // only the pace changed: the phone's own words, which the screen replaces with the pace it set
        val said = (if (voice != null && steps.isEmpty() && open == null) "" else turn.reply.trim()).ifBlank {
            when {
                voice != null && addedNames.isEmpty() -> VoiceReplies.voice(voice)
                addedNames.isNotEmpty() -> VoiceReplies.added(addedNames)
                open != null -> VoiceReplies.opening(open)
                settingSaid.isNotEmpty() -> settingSaid.joinToString(" ")
                prices.isNotEmpty() -> ""
                else -> VoiceReplies.DONE
            }
        }
        val text = (listOf(said) + prices + extra + listOfNotNull(notFound.takeIf { it.isNotEmpty() }?.let(VoiceReplies::notFound)))
            .filter { it.isNotBlank() }.joinToString(" ")
        return VoiceReply(text, end = turn.end || open != null, open = open, voice = voice)
    }

    private inline fun <T, R : Any> List<T>.lastNotNullOfOrNull(transform: (T) -> R?): R? = asReversed().firstNotNullOfOrNull(transform)

    private suspend fun undo(): VoiceReply {
        val steps = undoSteps.removeLastOrNull() ?: return VoiceReply(VoiceReplies.NOTHING_TO_UNDO)
        for (step in steps.asReversed()) when (step) {
            is Step.Added -> ops.unAdd(step.itemId, step.before)
            is Step.Bought -> ops.reopen(step.line)
            is Step.Removed -> ops.restore(step.line)
            is Step.Missing -> ops.missing(step.line, false)
            is Step.Changed -> {
                val now = ops.lines().firstOrNull { it.id == step.before.id } ?: step.before
                if (now.quantity != step.before.quantity || now.packSize != step.before.packSize) ops.setQuantity(now, step.before.quantity, step.before.packSize)
                if (now.note != step.before.note) ops.setNote(now, step.before.note)
            }
            is Step.Favorite -> ops.setFavorite(step.itemId, step.was)
            is Step.Shopping -> ops.setShopping(step.was)
            is Step.Recipe -> ops.removeRecipe(step.dish)
            is Step.Setting -> ops.setSetting(step.key, step.was)
            is Step.Reopened -> (ops.lines().firstOrNull { it.id == step.line.id } ?: step.line).let { ops.bought(it) }
            is Step.Restored -> (ops.lines().firstOrNull { it.id == step.line.id } ?: step.line).let { ops.remove(it) }
            is Step.Unmissed -> (ops.lines().firstOrNull { it.id == step.line.id } ?: step.line).let { ops.missing(it, true) }
        }
        previous = null
        return VoiceReply(VoiceReplies.UNDONE)
    }

    private fun stateForModel() = VoiceState(
        list = ops.lines()
            .filter { it.status != LineStatus.REMOVED }
            .take(MAX_LINES_FOR_MODEL)
            .map { VoiceListLine(it.displayName, it.quantity?.format(), bought = it.status == LineStatus.BOUGHT, missing = it.missing, category = it.category.name) },
        shopping = ops.shopping(),
        recipes = ops.recipes().map { it.name }.take(MAX_RECIPES_FOR_MODEL),
        usual = ops.usuals().take(MAX_USUALS_FOR_MODEL).map { VoiceProduct(it.identity.displayName, it.quantity?.format()) },
        due = ops.dueItems().take(MAX_USUALS_FOR_MODEL).map { VoiceProduct(it.identity.displayName, it.quantity?.format()) },
        precise = precise(),
        chatty = chatty(),
        settings = ops.settings().mapNotNull { (key, on) -> VoiceSettings.byKey(key)?.let { VoiceSettingState(key, it.label, on, it.about) } },
    )

    companion object {
        /** How long the model is waited for before the phone answers by itself. */
        const val BRAIN_WAIT_MS = 5_000L
        private const val HISTORY = 6
        private const val MAX_LINES_FOR_MODEL = 80
        private const val MAX_RECIPES_FOR_MODEL = 40
        private const val MAX_USUALS_FOR_MODEL = 40
        /** Prices said in one answer: more is not something to listen to. */
        private const val MAX_PRICES_PER_TURN = 3
        /** After a question, the verb alone is a yes ("להוסיף?" → "תוסיף"). */
        private val bareYes = listOf("תוסיף", "תוסיפי", "הוסף", "הוסיפי", "תכניס", "תכניסי", "תרשום", "תרשמי", "תמחק", "תמחקי", "תנקה", "תנקי", "תסיים", "תסיימי", "סיים")
            .map(HebrewText::matchKey).toSet()
        private val units = mapOf(
            "piece" to QuantityUnit.PIECE, "package" to QuantityUnit.PACKAGE, "kilogram" to QuantityUnit.KILOGRAM,
            "gram" to QuantityUnit.GRAM, "liter" to QuantityUnit.LITER, "milliliter" to QuantityUnit.MILLILITER,
        )
    }
}

/** What the assistant says back: short sentences, to be heard (no symbols, nothing that reads badly aloud). */
object VoiceReplies {
    const val GREETING = "כן? מה להוסיף לרשימה?"
    const val NOT_UNDERSTOOD = "לא הבנתי. אפשר להגיד למשל: תוסיף חלב ושני לחמים."
    const val NOT_AVAILABLE = "לא הבנתי את זה. אפשר להגיד למשל: תוסיף חלב, קניתי לחם, מה ברשימה, או עזרה."

    /**
     * Not understood, and the model could not help. The reason is said only when the household can do something
     * about it ("אין חיבור לאינטרנט"); a slow or failed model is not the household's problem to hear about.
     */
    fun notAvailable(problem: VoiceBrainProblem?): String =
        problem?.takeIf { it.actionable }?.let { "לא הבנתי את זה, ${it.spoken}. אפשר להגיד למשל: תוסיף חלב, או מה ברשימה." }
            ?: NOT_AVAILABLE

    /** Words the model could not read, offered back before they are written on the list. */
    fun unsure(heard: List<String>, problem: VoiceBrainProblem?): String {
        val why = problem?.takeIf { it.actionable }?.let { ", ${it.spoken}" }.orEmpty()
        return "לא הבנתי בוודאות: ${heard.joinToString(", ")}$why. להוסיף כך?"
    }

    private val hellos = listOf("בוקר טוב.", "צהריים טובים.", "ערב טוב.", "שלום.")

    /** True for an opening line ([greeting]), so a new conversation does not stack one on another left unanswered. */
    fun isGreeting(text: String): Boolean = text == GREETING || hellos.any { text.startsWith("$it ") }
    const val WHAT_ELSE = "מה עוד?"
    /** In the conversation the model is shown: a sentence that was not said to the assistant, left alone. */
    const val NOT_FOR_ME = "(לא נאמר לי, לא עשיתי כלום)"
    const val OK_NOT_DONE = "בסדר, לא נגעתי."
    const val BYE = "בשמחה. להתראות!"
    const val UNDONE = "ביטלתי."
    const val NOTHING_TO_UNDO = "אין מה לבטל."
    const val DONE = "בוצע."
    const val HELP = "אפשר להגיד למשל: תוסיף חלב ושני לחמים, קניתי עגבניות, תמחק בננות, נגמר החלב, " +
        "תשנה את החלב ל-2, תוסיף ביצים כרגיל, יש ביצים ברשימה, מה ברשימה, מה נשאר בירקות, מה צריך לשקשוקה, תוסיף את המתכון של עוגה, " +
        "תוסיף את הקבועים, כמה נשאר, יוצאים לקנות, סיימתי לקנות, לא קניתי את החלב, תבטל את הלחם, תוסיף הערה לחלב רק של תנובה, " +
        "תוריד את הקוטג' מהמועדפים, כמה עולה חלב 3%, איפה הכי זול קוטג', תפתח את המחירים, תכבה את המבצעים, מה זה מצב מדויק, אילו הגדרות יש, תסתיר את השיחה, " +
        "תדבר לאט יותר, או תבטל. כדי לסיים, להגיד זהו."
    const val SHOPPING = "עברתי למצב קנייה. בהצלחה!"
    const val ALREADY_SHOPPING = "כבר במצב קנייה."
    const val NOT_SHOPPING = "עוד לא התחלנו קנייה. כדי להתחיל, להגיד יוצאים לקנות."
    const val NOTHING_BOUGHT = "אין ברשימה פריטים שנקנו."
    const val EMPTY = "הרשימה כבר ריקה."
    const val NOTHING_DUE = "לא מצאתי מוצרים שעומדים להיגמר עד הקנייה הבאה."

    /** "כמה נשאר?": the lines still to buy, and their names when there are few. */
    fun count(lines: List<ListLine>): String {
        val needed = lines.filter { it.status == LineStatus.NEEDED }
        return when {
            needed.isEmpty() && lines.any { it.status == LineStatus.BOUGHT } -> "לא נשאר כלום. הכול נקנה."
            needed.isEmpty() -> "הרשימה ריקה."
            needed.size == 1 -> "נשאר פריט אחד: ${needed.single().displayName}."
            needed.size <= 3 -> "נשארו ${needed.size} פריטים: ${HebrewText.nameList(needed.map { it.displayName }, 3)}."
            else -> "נשארו ${needed.size} פריטים ברשימה."
        }
    }

    /** The answer to a change in how the assistant speaks. */
    fun voice(change: VoiceChange): String = when (change) {
        VoiceChange.QUIET -> "בסדר, מעכשיו התשובות בכתב בלבד. כדי לשמוע אותן שוב, להגיד תדבר."
        VoiceChange.ALOUD -> "בסדר, אני עונה בקול."
        VoiceChange.SLOWER -> "בסדר, אדבר לאט יותר."
        VoiceChange.FASTER -> "בסדר, אדבר מהר יותר."
    }

    /** After a change of pace: the new pace, or that it is already the slowest or the fastest. */
    fun paced(before: AssistantSpeed, after: AssistantSpeed): String = when {
        after == before && after == AssistantSpeed.entries.first() -> "זה כבר הקצב הכי איטי שלי."
        after == before -> "זה כבר הקצב הכי מהיר שלי."
        else -> "בסדר, מעכשיו בקצב ${after.label}."
    }

    fun opening(screen: VoiceScreen) = "עוברים ל${screen.spoken}."
    fun setting(label: String, on: Boolean) = if (on) "הפעלתי: $label." else "כיביתי: $label. אפשר להגיד תבטל."
    fun settingAlready(label: String, on: Boolean) = if (on) "$label כבר מופעל." else "$label כבר כבוי."
    const val NO_SUCH_SETTING = "את ההגדרה הזו אי אפשר לשנות בקול. אפשר לשנות אותה בהגדרות."

    /** "מה זה מצב מדויק?": what it does, whether it is on now, and how to change it by voice. */
    fun settingAbout(setting: VoiceSetting, on: Boolean): String {
        val about = setting.about.trim().ifBlank { setting.label }.let { if (it.endsWith(".")) it else "$it." }
        val how = if (on) "עכשיו זה מופעל. כדי לכבות, להגיד: תכבה את ${setting.label}."
        else "עכשיו זה כבוי. כדי להפעיל, להגיד: תפעיל את ${setting.label}."
        return "${setting.label}: $about $how"
    }

    /** "המבצעים מופעלים?". */
    fun settingState(label: String, on: Boolean) =
        if (on) "כן, ההגדרה $label מופעלת." else "לא, ההגדרה $label כבויה כרגע. אפשר להגיד: תפעיל את $label."

    /**
     * "אילו הגדרות יש?": the settings the assistant may change, by whether each is on ([only]: just those on, just
     * those off, or both), and how to ask about one.
     */
    fun settings(all: List<Pair<VoiceSetting, Boolean>>, only: Boolean?): String {
        if (all.isEmpty()) return NO_SUCH_SETTING
        val on = all.filter { it.second }.map { it.first.label }
        val off = all.filterNot { it.second }.map { it.first.label }
        fun names(l: List<String>) = l.joinToString(", ")
        return when (only) {
            true -> if (on.isEmpty()) "כל ההגדרות שאני יכול לשנות כבויות." else "מופעלות: ${names(on)}."
            false -> if (off.isEmpty()) "כל ההגדרות שאני יכול לשנות מופעלות." else "כבויות: ${names(off)}."
            null -> buildString {
                append("אני יכול להדליק ולכבות הגדרות. ")
                if (on.isNotEmpty()) append("מופעלות: ${names(on)}. ")
                if (off.isNotEmpty()) append("כבויות: ${names(off)}. ")
                append("כדי לשמוע מה הגדרה עושה, להגיד למשל: מה זה מצב מדויק.")
            }
        }
    }

    /** The same product said twice in one sentence: written once, and how many asked. */
    fun saidTwice(name: String) = "שמעתי $name פעמיים ורשמתי פעם אחת. כמה $name צריך?"
    /** Precise mode, without the model: the amount that was not said. */
    fun howMany(name: String) = "כמה $name צריך?"
    fun quantity(name: String, q: Quantity) = "עדכנתי: $name, ${Quantity.formatNumber(q.amount)} ${spokenUnit(q)}."

    /** "רשמתי חלב: 4 ליטר, 2 אריזות של 2 ליטר, לפי המוצר שבחרתם." (#170) */
    fun wholePacks(name: String, q: Quantity, pack: Pack, packs: Int): String {
        val count = (if (packs == 1) "אריזה אחת" else "$packs אריזות") + " של ${packSpoken(pack)}"
        val counted = q.unit == QuantityUnit.PACKAGE || (q.unit == QuantityUnit.PIECE && pack.pieces == 1)
        val amount = if (counted) count else "${Quantity.formatNumber(q.amount)} ${spokenUnit(q)}, $count"
        return "רשמתי $name: $amount, לפי המוצר שבחרתם."
    }

    /**
     * "רשמתי חלב: 3 אריזות של 1 ליטר." The amount is said too when it is not what was asked ([changed]: "500 גרם
     * סוכר" → "רשמתי סוכר: 1 קילו, אריזה אחת של 1 קילו.").
     */
    fun sized(name: String, total: Quantity, size: Quantity, packs: Int, changed: Boolean): String {
        val count = packs(size, packs)
        return if (changed) "רשמתי $name: ${Quantity.formatNumber(total.amount)} ${spokenUnit(total)}, $count." else "רשמתי $name: $count."
    }

    /** "3 אריזות של 1 ליטר", "אריזה אחת של 1 קילו". */
    fun packs(size: Quantity, packs: Int): String =
        (if (packs == 1) "אריזה אחת" else "$packs אריזות") + " של ${Quantity.formatNumber(size.amount)} ${spokenUnit(size)}"

    /** "רשמתי סוכר: 2 קילו, כי הוא נמכר באריזות של 1 קילו." in words that fit any product. */
    fun soldInPacks(name: String, q: Quantity, sizes: List<Quantity>): String {
        val amount = if (q.unit == QuantityUnit.PIECE) "${Quantity.formatNumber(q.amount)} יחידות" else "${Quantity.formatNumber(q.amount)} ${spokenUnit(q)}"
        val of = sizes.take(3).joinToString(" או ") { s -> if (s.unit == QuantityUnit.PIECE) "${Quantity.formatNumber(s.amount)}" else "${Quantity.formatNumber(s.amount)} ${spokenUnit(s)}" }
        return if (of.isBlank()) "רשמתי $name: $amount, באריזות שלמות."
        else "רשמתי $name: $amount, באריזות שלמות של $of."
    }

    private fun packSpoken(pack: Pack): String {
        val each = pack.each?.let { "${Quantity.formatNumber(it.amount)} ${spokenUnit(it)}" }
        return when {
            pack.pieces > 1 && each != null -> "${pack.pieces} יחידות של $each"
            pack.pieces > 1 -> "${pack.pieces} יחידות"
            each != null -> each
            else -> "יחידה אחת"
        }
    }
    fun recipe(name: String) = "הוספתי לרשימה את המצרכים של $name."
    fun noRecipe(name: String) = "לא מצאתי מתכון בשם $name בתפריט."
    fun cleared(n: Int) = if (n == 1) "פריט אחד עבר לסל המחזור. אפשר להגיד תבטל." else "$n פריטים עברו לסל המחזור. אפשר להגיד תבטל."
    fun finished(summary: String) = "סיימנו את הקנייה. ${summary.trim().removeSuffix(".")}."
    fun confirmClearBought(n: Int) = if (n == 1) "להעביר את הפריט שנקנה לסל המחזור?" else "להעביר $n פריטים שנקנו לסל המחזור?"
    fun confirmClearList(n: Int) = if (n == 1) "למחוק את הפריט היחיד ברשימה? הוא יעבור לסל המחזור." else "למחוק את כל $n הפריטים ברשימה? הם יעברו לסל המחזור."
    fun confirmFinish(lines: List<ListLine>): String {
        val bought = lines.count { it.status == LineStatus.BOUGHT }
        val left = lines.count { it.status == LineStatus.NEEDED }
        return buildString {
            append("לסיים את הקנייה?")
            if (bought > 0) append(if (bought == 1) " פריט אחד נקנה." else " $bought פריטים נקנו.")
            if (left > 0) append(if (left == 1) " פריט אחד נשאר ברשימה." else " $left פריטים נשארו ברשימה.")
        }
    }
    fun noUsual(names: List<String>) = "ל${HebrewText.nameList(names, READ)} עוד אין כמות רגילה, אז הוספתי בלי כמות."
    fun due(names: List<String>) = "לפי הקצב שלכם, עד הקנייה הבאה כנראה ייגמרו ${HebrewText.nameList(names, READ)}. להוסיף?"
    fun unfavorite(names: List<String>, notFound: List<String>) = buildString {
        append("הורדתי מהמועדפים את ${HebrewText.nameList(names, READ)}.")
        if (notFound.isNotEmpty()) append(" ${notFound(notFound)}")
    }

    /** What went back to "to buy" ("לא קניתי חלב"), what was cancelled, and what was not found. */
    fun reopened(reopened: List<String>, unmissed: List<String>, restored: List<String>, removed: List<String>, notFound: List<String>) = buildList {
        if (reopened.isNotEmpty()) add("החזרתי לרשימה, כלא נקנה: ${HebrewText.nameList(reopened, READ)}.")
        if (unmissed.isNotEmpty()) add("הורדתי את הסימון חסר מ${HebrewText.nameList(unmissed, READ)}.")
        if (restored.isNotEmpty()) add("החזרתי מסל המחזור לרשימה: ${HebrewText.nameList(restored, READ)}.")
        if (removed.isNotEmpty()) add("ביטלתי והורדתי מהרשימה: ${HebrewText.nameList(removed, READ)}.")
        if (notFound.isNotEmpty()) add(notFound(notFound))
        add("אפשר להגיד תבטל.")
    }.joinToString(" ")

    fun noted(name: String, note: String) = "רשמתי הערה ל$name: $note."
    fun noteCleared(name: String) = "מחקתי את ההערה של $name."
    const val NOTE_HOW = "לא הבנתי לאיזה פריט ההערה. אפשר להגיד למשל: תוסיף הערה לחלב, רק של תנובה."

    fun favorite(names: List<String>, notFound: List<String>) = buildString {
        append("סימנתי כמועדף: ${HebrewText.nameList(names, READ)}.")
        if (notFound.isNotEmpty()) append(' ').append(notFound(notFound))
    }

    /** Lines read aloud at most; the rest are counted. */
    private const val READ = 8

    fun added(names: List<String>) = "הוספתי ${HebrewText.nameList(names, READ)}."

    /** What one sentence of adding did to each product named. */
    class AddOutcome {
        val added = mutableListOf<String>()
        /** Already on the list as said: nothing changed. */
        val already = mutableListOf<String>()
        /** Already on the list, with the amount said now. */
        val updated = mutableListOf<String>()
        /** Bought earlier in this shopping trip, and on the list again. */
        val again = mutableListOf<String>()
        fun isEmpty() = added.isEmpty() && already.isEmpty() && updated.isEmpty() && again.isEmpty()
    }

    /** Short ways to say "added", taken in turn, so a run of products is not answered by the same words each time. */
    private val runAcks = listOf<(String) -> String>({ "רשמתי $it." }, { "$it, נרשם." }, { "גם $it." }, { "$it, בסדר." })

    /**
     * The answer to adding, by what happened to each product. [streak]: turns in a row that added before this one;
     * the first is answered in full and asks for more ("מה עוד?"), the next ones briefly.
     */
    fun added(o: AddOutcome, streak: Int): String = buildList {
        if (o.added.isNotEmpty()) {
            val names = HebrewText.nameList(o.added, READ)
            add(if (streak == 0) "הוספתי $names." else runAcks[(streak - 1) % runAcks.size](names))
        }
        if (o.again.isNotEmpty()) {
            val bought = if (o.again.size == 1) "כבר נקנה בקנייה הזו" else "כבר נקנו בקנייה הזו"
            add("${HebrewText.nameList(o.again, READ)} $bought, הוספתי שוב.")
        }
        if (o.updated.isNotEmpty()) add("עדכנתי את הכמות של ${HebrewText.nameList(o.updated, READ)}.")
        if (o.already.isNotEmpty()) add("${HebrewText.nameList(o.already, READ)} כבר ברשימה.")
        if (streak == 0 && (o.added.isNotEmpty() || o.again.isNotEmpty())) add(WHAT_ELSE)
    }.joinToString(" ")

    /** In the shop, after marking: what is left; after the last, whether to finish. */
    fun left(n: Int) = when (n) {
        0 -> "זה היה האחרון ברשימה. לסיים את הקנייה?"
        1 -> "נשאר עוד פריט אחד."
        else -> "נשארו עוד $n פריטים."
    }

    /** The opening line: a greeting by the [hour], then what matters now (the shop, or what is on the list). */
    fun greeting(lines: List<ListLine>, shopping: Boolean, hour: Int): String {
        val needed = lines.count { it.status == LineStatus.NEEDED }
        val hello = when (hour) {
            in 5..11 -> hellos[0]
            in 12..16 -> hellos[1]
            in 17..21 -> hellos[2]
            else -> hellos[3]
        }
        val now = when {
            shopping && needed == 0 -> "הכול נקנה. כדי לסיים, להגיד סיימתי לקנות."
            shopping -> (if (needed == 1) "נשאר פריט אחד לקנות." else "נשארו $needed פריטים לקנות.") + " מה קנית?"
            needed == 0 -> "הרשימה ריקה. מה להוסיף?"
            needed == 1 -> "ברשימה פריט אחד. מה להוסיף?"
            else -> "ברשימה $needed פריטים. מה להוסיף?"
        }
        return "$hello $now"
    }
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
    /**
     * The open lines, said aloud: what is urgently missing first, then by the supermarket's sections when there are
     * several ("בירקות ופירות: עגבניות ומלפפונים. במוצרי חלב וביצים: חלב."), in the order of the aisles; while
     * shopping, what needs the fridge comes last, as the list shows it.
     */
    fun list(lines: List<ListLine>, shopping: Boolean = false): String {
        val needed = lines.filter { it.status == LineStatus.NEEDED }
        if (needed.isEmpty()) return if (lines.any { it.status == LineStatus.BOUGHT }) "הכול נקנה. הרשימה גמורה." else "הרשימה ריקה. מה להוסיף?"
        val missing = needed.filter { it.missing }
        val rest = needed - missing.toSet()
        var groups = rest.groupBy { it.category }.entries.sortedBy { it.key.order }
        if (shopping) groups = groups.sortedBy { it.key.isChilled }
        if (groups.size > 1) return buildString {
            append(if (needed.size == 1) "ברשימה פריט אחד." else "ברשימה ${needed.size} פריטים.")
            if (missing.isNotEmpty()) append(" חסר בדחיפות: ${HebrewText.nameList(missing.map { spoken(it) }, READ)}.")
            var budget = (READ - missing.size).coerceAtLeast(3)
            var left = rest.size
            for ((category, items) in groups) {
                if (budget <= 0) break
                val said = items.take(budget)
                append(' ').append(sectionTitle(category)).append(": ").append(HebrewText.nameList(said.map { spoken(it) }, said.size)).append('.')
                budget -= said.size
                left -= said.size
            }
            if (left > 0) append(" ועוד ${if (left == 1) "פריט אחד" else "$left פריטים"}.")
        }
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

    /** "בירקות ופירות", "במוצרי חלב וביצים"; the rest is "ועוד". */
    private fun sectionTitle(category: Category) = if (category == Category.OTHER) "ועוד" else "ב${category.label}"

    /** The open lines of one section ("מה נשאר בירקות?"). */
    fun section(category: Category, lines: List<ListLine>): String {
        val open = lines.filter { it.status == LineStatus.NEEDED && it.category == category }
        val name = if (category == Category.OTHER) "בשאר" else "ב${category.label}"
        if (open.isEmpty()) return "$name לא נשאר כלום ברשימה."
        return "$name ${if (open.size == 1) "נשאר" else "נשארו"} ${HebrewText.nameList(open.map { spoken(it) }, READ)}."
    }

    /** A product with its usual amount, as said: "2 ליטר חלב". */
    fun spoken(item: ProposedItem): String {
        val q = item.quantity ?: return item.identity.displayName
        return when {
            q.unit == QuantityUnit.PIECE && q.amount == 1.0 -> item.identity.displayName
            q.unit == QuantityUnit.PIECE -> "${Quantity.formatNumber(q.amount)} ${item.identity.displayName}"
            else -> "${Quantity.formatNumber(q.amount)} ${spokenUnit(q)} ${item.identity.displayName}"
        }
    }

    /** Units as said aloud ("ק\"ג" is read badly by speech engines). */
    internal fun spokenUnit(q: Quantity): String = when (q.unit) {
        QuantityUnit.PIECE -> if (q.amount == 1.0) "יחידה" else "יחידות"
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
