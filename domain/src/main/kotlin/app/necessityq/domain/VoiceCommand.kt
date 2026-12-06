package app.necessityq.domain

/**
 * What was said to the voice assistant, read as a command on the shared list. Pure text: the phone's speech
 * recognition gives the sentence, and this tells what it asks for ([VoiceCommands.parse]) and which lines it means
 * ([VoiceCommands.resolve]).
 *
 *  - "תוסיף חלב ושני לחמים"      → [Add] ("חלב", "שני לחמים")
 *  - "קניתי קוטג' ועגבניות"       → [Bought]
 *  - "תמחק את הבננות מהרשימה"    → [Remove]
 *  - "נגמר החלב"                  → [Missing]
 *  - "2 קוטג' 5%" (no verb)       → [Add], as if typed in the quick-add box
 *  - "מה ברשימה?"                  → [ReadList];  "יש חלב ברשימה?" → [Has]
 *  - "תבטל" → [Undo], "זהו" → [End], "מה אפשר להגיד?" → [Help], "כן" / "לא" → [Yes] / [No]
 *
 * In a conversation the sentence before counts ([VoiceCommands.parse] with `previous`): after "קניתי חלב",
 * "וגם לחם" is also bought, and after "תוסיף חלב", "תמחק את זה" removes the milk.
 */
sealed interface VoiceCommand {
    /** Entries to add, each as typed in the quick-add box (amount and name). */
    data class Add(val entries: List<String>) : VoiceCommand
    data class Bought(val names: List<String>) : VoiceCommand
    data class Remove(val names: List<String>) : VoiceCommand
    /** Marked as missing: urgent, with the household notified. */
    data class Missing(val names: List<String>) : VoiceCommand
    /** "מה ברשימה?", "מה צריך לקנות?". */
    data object ReadList : VoiceCommand
    /** "יש חלב ברשימה?": are these on the list. */
    data class Has(val names: List<String>) : VoiceCommand
    data object Undo : VoiceCommand
    data object End : VoiceCommand
    data object Help : VoiceCommand
    data object Yes : VoiceCommand
    data object No : VoiceCommand
}

object VoiceCommands {
    private enum class Kind { ADD, BOUGHT, REMOVE, MISSING }

    private val verbs: Map<String, Kind> = buildMap {
        for (w in listOf("תוסיף", "תוסיפי", "הוסף", "הוסיפי", "תכניס", "תכניסי", "הכנס", "תרשום", "תרשמי", "רשום", "צריך", "צריכה", "לקנות", "קנה"))
            put(HebrewText.matchKey(w), Kind.ADD)
        for (w in listOf("קניתי", "קנינו", "לקחתי", "לקחנו", "סמן", "סמני", "תסמן", "תסמני"))
            put(HebrewText.matchKey(w), Kind.BOUGHT)
        for (w in listOf("תמחק", "תמחקי", "מחק", "מחקי", "תסיר", "תסירי", "הסר", "הסירי", "תוריד", "תורידי", "הורד", "הורידי"))
            put(HebrewText.matchKey(w), Kind.REMOVE)
        for (w in listOf("נגמר", "נגמרה", "נגמרו", "חסר", "חסרה", "חסרים", "אזל", "אזלה", "אזלו"))
            put(HebrewText.matchKey(w), Kind.MISSING)
    }

    /** Words around the items that are not part of them ("את", "לי", "מהרשימה", "כנקנה"). */
    private val fillers: Set<String> = listOf(
        "את", "לי", "בבקשה", "גם", "אני", "אנחנו", "לנו", "עוד", "וגם", "יש", "כבר", "בבית",
        "לרשימה", "מהרשימה", "ברשימה", "רשימה", "הרשימה", "שלי", "לרשימת", "מרשימת", "הקניות", "קניות",
        "כנקנה", "כנקנו", "כקנוי", "כחסר", "כחסרה", "כחסרים", "כנגמר", "כנגמרו",
    ).map(HebrewText::matchKey).toSet()

    private val vocabulary by lazy { ItemSearch.vocabulary(emptyList()) }

    /** Whole sentences that are a command by themselves (matched without punctuation, filler words dropped). */
    private val whole: Map<String, VoiceCommand> = buildMap {
        for (w in listOf("תבטל", "תבטלי", "בטל", "בטלי", "ביטול", "תחזיר", "תחזירי", "טעות", "טעיתי", "לא נכון", "תבטל את זה", "תבטלי את זה", "בטל את זה", "תבטל את האחרון", "תחזיר את זה", "תחזירי את זה"))
            put(HebrewText.matchKey(w), VoiceCommand.Undo)
        for (w in listOf("זהו", "זה הכל", "זה הכול", "זהו זה", "סיימתי", "סיימנו", "תודה", "תודה רבה", "זהו תודה", "ביי", "להתראות", "די", "יאללה ביי", "זה מספיק", "אין עוד", "לא תודה", "זהו זה תודה"))
            put(HebrewText.matchKey(w), VoiceCommand.End)
        for (w in listOf("עזרה", "הצילו", "מה אפשר להגיד", "מה אפשר לעשות", "מה אתה יודע לעשות", "מה את יודעת לעשות", "איך זה עובד", "מה אני יכול להגיד", "מה אני יכולה להגיד"))
            put(HebrewText.matchKey(w), VoiceCommand.Help)
        for (w in listOf("כן", "כן כן", "כן בבקשה", "בטח", "בטח בבקשה", "נכון", "אוקיי", "אוקי", "בסדר", "יאללה", "סבבה", "כן תוסיף", "כן תוסיפי", "למה לא"))
            put(HebrewText.matchKey(w), VoiceCommand.Yes)
        for (w in listOf("לא", "לא לא", "לא צריך", "עזוב", "עזבי", "לא תוסיף", "לא תוסיפי", "אל תוסיף", "אל תוסיפי", "לא עכשיו"))
            put(HebrewText.matchKey(w), VoiceCommand.No)
        for (w in listOf(
            "מה ברשימה", "מה יש ברשימה", "מה יש ברשימת הקניות", "מה ברשימת הקניות", "מה צריך לקנות", "מה צריך", "מה עוד צריך",
            "מה נשאר", "מה נשאר לקנות", "מה חסר", "מה חסר לנו", "מה חסר בבית", "מה אני צריך לקנות", "מה אני צריכה לקנות",
            "תקריא את הרשימה", "תקריאי את הרשימה", "תקרא את הרשימה", "תקראי את הרשימה", "תגיד מה ברשימה", "תגידי מה ברשימה",
            "מה יש לנו ברשימה", "מה רשום", "מה רשום ברשימה", "רשימה", "הרשימה", "מה נשאר ברשימה",
        )) put(HebrewText.matchKey(w), VoiceCommand.ReadList)
    }

    /** Words that ask "is it on the list" at the start ("יש חלב ברשימה", "האם רשמתי חלב"). */
    private val askHas: Set<String> = listOf("יש", "האם", "רשמתי", "רשמנו", "כבר").map(HebrewText::matchKey).toSet()

    /** Words that start a continuation of the sentence before ("וגם לחם", "עוד עגבניות"). */
    private val continuing: Set<String> = listOf("גם", "וגם", "ועוד", "עוד", "ואת", "ו").map(HebrewText::matchKey).toSet()

    /** "it" / "them": the items of the sentence before ("תמחק את זה", "תסמן אותם"). */
    private val pronouns: Set<String> = listOf("זה", "זאת", "אותו", "אותה", "אותם", "אותן", "האלה", "הזה", "הזאת", "אלה", "הכל", "הכול").map(HebrewText::matchKey).toSet()

    /** The names a command is about, for "it" in the next sentence. */
    private fun namesOf(command: VoiceCommand?): List<String> = when (command) {
        is VoiceCommand.Add -> command.entries
        is VoiceCommand.Bought -> command.names
        is VoiceCommand.Remove -> command.names
        is VoiceCommand.Missing -> command.names
        is VoiceCommand.Has -> command.names
        else -> emptyList()
    }

    private fun kindOf(command: VoiceCommand?): Kind? = when (command) {
        is VoiceCommand.Add -> Kind.ADD
        is VoiceCommand.Bought -> Kind.BOUGHT
        is VoiceCommand.Remove -> Kind.REMOVE
        is VoiceCommand.Missing -> Kind.MISSING
        else -> null
    }

    /**
     * The command said in [sentence], or null when nothing was understood. [previous] is the command of the sentence
     * before in the same conversation: a sentence that goes on from it ("וגם לחם") is of the same kind, and "it"
     * ("תמחק את זה") means its items.
     */
    fun parse(sentence: String, previous: VoiceCommand? = null): VoiceCommand? {
        val tokens = HebrewText.clean(sentence).replace(Regex("[.!?]"), " ").split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        val asked = sentence.trim().endsWith("?")

        val wholeKey = HebrewText.matchKey(tokens.joinToString(" ").replace(",", " "))
        whole[wholeKey]?.let { return it }
        // "תודה, זהו" / "בבקשה מה ברשימה": the same without the polite words
        whole[HebrewText.matchKey(tokens.filterNot { HebrewText.matchKey(it.trimEnd(',')) in polite }.joinToString(" ").replace(",", " "))]?.let { return it }

        val first = HebrewText.matchKey(tokens.first())
        // "יש חלב ברשימה?", "האם יש לחם", "רשמתי ביצים?"
        if (first in askHas && verbs[HebrewText.matchKey(tokens.getOrNull(1) ?: "")] == null) {
            val rest = tokens.drop(1).dropWhile { HebrewText.matchKey(it) in askHas }
            // "יש לי חלב בבית" tells, it does not ask
            if (rest.any { HebrewText.matchKey(it) in setOf("לי", "לנו", "בבית") }) return null
            val names = split(rest.filterNot { HebrewText.matchKey(it) in fillers })
            if (names.isNotEmpty()) return VoiceCommand.Has(resolvePronouns(names, previous))
        }
        // a question the list can't answer ("מה להכין לארבעה?", "כמה עולה חלב?") is not a list of items
        if (first in questionWords && verbs.keys.none { k -> tokens.take(3).any { HebrewText.matchKey(it) == k } }) return null
        if (asked && first !in askHas && tokens.size > 4) return null

        // the verb may follow "אני" / "בבקשה" ("אני צריך חלב", "בבקשה תוסיף חלב"); the first verb found decides
        val verbIndex = tokens.take(4).indexOfFirst { verbs.containsKey(HebrewText.matchKey(it)) }
        var kind = if (verbIndex >= 0) verbs.getValue(HebrewText.matchKey(tokens[verbIndex])) else Kind.ADD
        var rest = if (verbIndex >= 0) tokens.drop(verbIndex + 1) else tokens

        // "וגם לחם", "ועגבניות" after "קניתי חלב": also bought
        if (verbIndex < 0) {
            val previousKind = kindOf(previous)
            val opener = HebrewText.matchKey(rest.first())
            val joined = rest.first().length >= 2 && rest.first().startsWith("ו") && opener.drop(1).let { w ->
                w.firstOrNull()?.isDigit() == true || QuickEntryParser.wordNumbers.containsKey(w) || vocabulary.isWord(w)
            }
            if (previousKind != null && (opener in continuing || joined)) {
                kind = previousKind
                rest = when {
                    opener in continuing -> rest.drop(1)
                    else -> listOf(rest.first().drop(1)) + rest.drop(1)
                }
            }
        }

        val parts = resolvePronouns(split(rest.filterNot { HebrewText.matchKey(it) in fillers }), previous)
        if (parts.isEmpty()) return null
        return when (kind) {
            Kind.ADD -> VoiceCommand.Add(parts)
            Kind.BOUGHT -> VoiceCommand.Bought(parts)
            Kind.REMOVE -> VoiceCommand.Remove(parts)
            Kind.MISSING -> VoiceCommand.Missing(parts)
        }
    }

    /** "זה" / "אותם" alone stand for the items of the sentence before; without one, nothing is meant. */
    private fun resolvePronouns(parts: List<String>, previous: VoiceCommand?): List<String> {
        if (parts.size != 1) return parts
        val words = parts.single().split(' ').map(HebrewText::matchKey)
        if (words.isEmpty() || !words.all { it in pronouns }) return parts
        return namesOf(previous)
    }

    private val polite: Set<String> = listOf("בבקשה", "תודה", "אז", "טוב", "אוקיי", "אוקי", "רגע", "יופי").map(HebrewText::matchKey).toSet()

    /** A sentence that starts with one of these is a question, not items to add. */
    private val questionWords: Set<String> = listOf(
        "מה", "איך", "כמה", "למה", "מתי", "איפה", "מי", "איזה", "איזו", "אילו", "האם", "תמליץ", "תמליצי", "תציע", "תציעי", "תן", "תני", "ספר", "ספרי", "תגיד", "תגידי",
    ).map(HebrewText::matchKey).toSet()

    /**
     * Splits what is named at commas, "ועוד", and a joining ו: "חלב ושני לחמים" → "חלב", "שני לחמים". A word
     * beginning with ו is cut only when what is left is a number or a known word ("וגבינה", "ו3"), so "וניל" stays.
     */
    private fun split(words: List<String>): List<String> {
        val parts = mutableListOf<MutableList<String>>(mutableListOf())
        words.forEachIndexed { i, raw ->
            var word = raw
            if (word.endsWith(",")) { word = word.dropLast(1); parts.last().add(word); parts.add(mutableListOf()); return@forEachIndexed }
            if (HebrewText.matchKey(word) == "ועוד") { parts.add(mutableListOf()); return@forEachIndexed }
            if (i > 0 && word.length >= 2 && word.startsWith("ו")) {
                val stripped = word.drop(1)
                val key = HebrewText.matchKey(stripped)
                if (parts.last().isNotEmpty() && (key.firstOrNull()?.isDigit() == true || QuickEntryParser.wordNumbers.containsKey(key) || vocabulary.isWord(key))) {
                    parts.add(mutableListOf())
                    word = stripped
                }
            }
            // "החלב" is "חלב": the article is dropped when what is left is a known word and the whole is not
            if (word.length > 3 && word.startsWith("ה") && !vocabulary.isWord(HebrewText.matchKey(word)) && vocabulary.isWord(HebrewText.matchKey(word.drop(1)))) {
                word = word.drop(1)
            }
            parts.last().add(word)
        }
        return parts.map { it.joinToString(" ").trim() }.filter { it.isNotBlank() }
    }

    /** Result of finding the lines [names] mean: the lines found, and the names that matched none. */
    data class Resolved(val lines: List<ListLine>, val notFound: List<String>)

    /** The lines of [lines] that [names] mean (an amount before a name is ignored); each line once. */
    fun resolve(names: List<String>, lines: List<ListLine>): Resolved {
        if (lines.isEmpty()) return Resolved(emptyList(), names)
        val vocab = ItemSearch.vocabulary(lines.map { it.displayName })
        val found = LinkedHashMap<String, ListLine>()
        val missed = mutableListOf<String>()
        for (name in names) {
            val text = QuickEntryParser.parse(name)?.nameText ?: name
            val q = ItemSearch.query(text)
            val best = q?.let { ItemSearch.rank(it, lines, vocab) { line -> listOf(line.displayName) }.firstOrNull { r -> r.match.close }?.value }
            if (best == null) missed += name else found.putIfAbsent(best.id, best)
        }
        return Resolved(found.values.toList(), missed)
    }
}
