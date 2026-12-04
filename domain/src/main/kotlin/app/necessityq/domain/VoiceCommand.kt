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
 */
sealed interface VoiceCommand {
    /** Entries to add, each as typed in the quick-add box (amount and name). */
    data class Add(val entries: List<String>) : VoiceCommand
    data class Bought(val names: List<String>) : VoiceCommand
    data class Remove(val names: List<String>) : VoiceCommand
    /** Marked as missing: urgent, with the household notified. */
    data class Missing(val names: List<String>) : VoiceCommand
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
        "את", "לי", "בבקשה", "גם", "אני", "אנחנו", "לנו", "עוד",
        "לרשימה", "מהרשימה", "ברשימה", "רשימה", "הרשימה", "שלי", "לרשימת", "מרשימת", "הקניות", "קניות",
        "כנקנה", "כנקנו", "כקנוי", "כחסר", "כחסרה", "כחסרים", "כנגמר", "כנגמרו",
    ).map(HebrewText::matchKey).toSet()

    private val vocabulary by lazy { ItemSearch.vocabulary(emptyList()) }

    /** The command said in [sentence], or null when nothing was understood. */
    fun parse(sentence: String): VoiceCommand? {
        val tokens = HebrewText.clean(sentence).replace(Regex("[.!?]"), " ").split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        // the verb may follow "אני" / "בבקשה" ("אני צריך חלב", "בבקשה תוסיף חלב"); the first verb found decides
        val verbIndex = tokens.take(4).indexOfFirst { verbs.containsKey(HebrewText.matchKey(it)) }
        val kind = if (verbIndex >= 0) verbs.getValue(HebrewText.matchKey(tokens[verbIndex])) else Kind.ADD
        val rest = if (verbIndex >= 0) tokens.drop(verbIndex + 1) else tokens

        val parts = split(rest.filterNot { HebrewText.matchKey(it) in fillers })
        if (parts.isEmpty()) return null
        return when (kind) {
            Kind.ADD -> VoiceCommand.Add(parts)
            Kind.BOUGHT -> VoiceCommand.Bought(parts)
            Kind.REMOVE -> VoiceCommand.Remove(parts)
            Kind.MISSING -> VoiceCommand.Missing(parts)
        }
    }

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
