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
 * Acting in the app: "תשנה את החלב ל-3" → [SetQuantity], "תסמן חלב כמועדף" → [Favorite], "יוצאים לקנות" →
 * [StartShopping], "סיימתי לקנות" → [FinishShopping], "תנקה את מה שנקנה" → [ClearBought], "תמחק את כל הרשימה" →
 * [ClearList], "תוסיף את המתכון של שקשוקה" → [AddRecipe], "תבנה רשימה לשבוע" → [WeekList], "תפתח את המחירים" → [Open].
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
    /** "מה נשאר בירקות?", "מה צריך מהמקרר?": the open lines of one section of the supermarket. */
    data class ReadSection(val category: Category) : VoiceCommand
    /** "יש חלב ברשימה?": are these on the list. */
    data class Has(val names: List<String>) : VoiceCommand
    data object Undo : VoiceCommand
    data object End : VoiceCommand
    data object Help : VoiceCommand
    data object Yes : VoiceCommand
    data object No : VoiceCommand
    /** "תשנה את החלב ל-3 ליטר": [amount] as said ("3 ליטר"). */
    data class SetQuantity(val name: String, val amount: String) : VoiceCommand
    data class Favorite(val names: List<String>) : VoiceCommand
    data object StartShopping : VoiceCommand
    data object FinishShopping : VoiceCommand
    data object ClearBought : VoiceCommand
    data object ClearList : VoiceCommand
    /** A saved recipe's ingredients to the list ("תוסיף את המתכון של שקשוקה"). */
    data class AddRecipe(val name: String) : VoiceCommand
    /** What is about to run out, from the household's own rhythm ("תבנה רשימה לשבוע"). */
    data object WeekList : VoiceCommand
    data class Open(val screen: VoiceScreen) : VoiceCommand
}

/** The screens the assistant can open. */
enum class VoiceScreen(val spoken: String) {
    LIST("הרשימה"), MENU("התפריט"), PRICES("המחירים"), HOME("הבית"), HISTORY("ההיסטוריה"),
    SETTINGS("ההגדרות"), MESSAGES("צ'אט פוד"), HELP("העזרה"), HOUSEHOLD("בני הבית"),
}

object VoiceCommands {
    private enum class Kind { ADD, BOUGHT, REMOVE, MISSING }

    private val verbs: Map<String, Kind> = buildMap {
        for (w in listOf("תוסיף", "תוסיפי", "הוסף", "הוסיפי", "תכניס", "תכניסי", "הכנס", "תרשום", "תרשמי", "רשום", "צריך", "צריכה", "לקנות", "קנה"))
            put(HebrewText.matchKey(w), Kind.ADD)
        // the plural, and how speech recognition often hears "תוסיף" ("אוסף חלב", "תוסף חלב"), so the verb is not
        // taken for part of the product's name (#125)
        for (w in listOf("תוסיפו", "הוסיפו", "תכניסו", "תרשמו", "תשים", "תשימי", "תשימו", "שים", "אוסיף", "נוסיף", "אוסף", "תוסף"))
            put(HebrewText.matchKey(w), Kind.ADD)
        for (w in listOf("קניתי", "קנינו", "לקחתי", "לקחנו", "סמן", "סמני", "תסמן", "תסמני"))
            put(HebrewText.matchKey(w), Kind.BOUGHT)
        for (w in listOf("תמחק", "תמחקי", "מחק", "מחקי", "תסיר", "תסירי", "הסר", "הסירי", "תוריד", "תורידי", "הורד", "הורידי"))
            put(HebrewText.matchKey(w), Kind.REMOVE)
        for (w in listOf("נגמר", "נגמרה", "נגמרו", "חסר", "חסרה", "חסרים", "אזל", "אזלה", "אזלו"))
            put(HebrewText.matchKey(w), Kind.MISSING)
    }

    /** Sounds and words of thinking aloud, which are not part of what is asked ("אממ תוסיף חלב"). */
    private val hesitations: Set<String> =
        listOf("אממ", "אמממ", "אמ", "אהה", "אההה", "אה", "אהם", "אמם", "הממ", "כאילו", "נו", "יעני", "שנייה").map(HebrewText::matchKey).toSet()

    /** Words around the items that are not part of them ("את", "לי", "מהרשימה", "כנקנה"). */
    private val fillers: Set<String> = listOf(
        "את", "לי", "בבקשה", "גם", "אני", "אנחנו", "לנו", "עוד", "וגם", "יש", "כבר", "בבית",
        "לרשימה", "מהרשימה", "ברשימה", "רשימה", "הרשימה", "שלי", "לרשימת", "מרשימת", "הקניות", "קניות",
        "כנקנה", "כנקנו", "כקנוי", "כחסר", "כחסרה", "כחסרים", "כנגמר", "כנגמרו",
    ).map(HebrewText::matchKey).toSet() + hesitations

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
        for (w in listOf(
            "יוצאים לקנות", "יוצא לקנות", "יוצאת לקנות", "אני יוצא לקנות", "אני יוצאת לקנות", "מתחילים לקנות", "מתחילים קנייה",
            "מצב קנייה", "תעבור למצב קנייה", "תעברי למצב קנייה", "אני בסופר", "אנחנו בסופר", "הגעתי לסופר", "הגענו לסופר", "התחלת קנייה",
        )) put(HebrewText.matchKey(w), VoiceCommand.StartShopping)
        for (w in listOf(
            "סיימתי לקנות", "סיימנו לקנות", "סיום קנייה", "תסיים את הקנייה", "תסיימי את הקנייה", "סיימתי את הקנייה",
            "סיימנו את הקנייה", "סיימתי קניות", "סיימנו קניות", "גמרתי לקנות", "גמרנו לקנות",
        )) put(HebrewText.matchKey(w), VoiceCommand.FinishShopping)
        for (w in listOf(
            "תנקה את מה שנקנה", "תנקי את מה שנקנה", "תנקה את מה שקנינו", "תנקי את מה שקנינו", "תנקה את הנקנים", "תנקה נקנים",
            "תוריד את מה שנקנה", "תורידי את מה שנקנה", "תמחק את מה שנקנה", "תמחקי את מה שנקנה", "ניקוי נקנים",
        )) put(HebrewText.matchKey(w), VoiceCommand.ClearBought)
        for (w in listOf(
            "תמחק את כל הרשימה", "תמחקי את כל הרשימה", "תנקה את הרשימה", "תנקי את הרשימה", "תנקה את כל הרשימה", "תנקי את כל הרשימה",
            "תאפס את הרשימה", "תאפסי את הרשימה", "איפוס רשימה", "תרוקן את הרשימה", "תרוקני את הרשימה", "מחק הכל", "תמחק הכל", "תמחק הכול",
        )) put(HebrewText.matchKey(w), VoiceCommand.ClearList)
        for (w in listOf(
            "תבנה רשימה לשבוע", "תבני רשימה לשבוע", "רשימה לשבוע", "תכין רשימה לשבוע", "תכיני רשימה לשבוע", "תכין לי רשימה",
            "תכיני לי רשימה", "תבנה לי רשימה", "תבני לי רשימה", "מה עומד להיגמר", "מה עומד להיגמר לנו", "מה ייגמר בקרוב",
            "בניית רשימה לשבוע", "תציע לי רשימה", "תציעי לי רשימה",
            "הקבועים", "תוסיף את הקבועים", "תוסיפי את הקבועים", "את הקבועים", "תוסיף את הדברים הקבועים", "תוסיפי את הדברים הקבועים",
            "מה שאנחנו קונים כל שבוע", "תוסיף את מה שאנחנו קונים כל שבוע", "תוסיפי את מה שאנחנו קונים כל שבוע",
            "תוסיף את מה שקונים כל שבוע", "תוסיפי את מה שקונים כל שבוע", "מה שקונים כל שבוע", "הקניות הקבועות",
            "תוסיף את הקניות הקבועות", "תוסיפי את הקניות הקבועות", "מה צריך להשלים", "מה עומד להיגמר בבית",
        )) put(HebrewText.matchKey(w), VoiceCommand.WeekList)
    }

    private val openVerbs: Set<String> = listOf(
        "תפתח", "תפתחי", "פתח", "פתחי", "תראה", "תראי", "תעבור", "תעברי", "עבור", "לך", "תלך", "תלכי", "תיכנס", "תכנס", "תכנסי", "תקפוץ", "תקפצי",
    ).map(HebrewText::matchKey).toSet()

    /** Words that name a screen, without ל / ה before them. */
    private val screenWords: List<Pair<String, VoiceScreen>> = listOf(
        "השוואת מחירים" to VoiceScreen.PRICES, "מחירים" to VoiceScreen.PRICES, "מחיר" to VoiceScreen.PRICES,
        "תפריט" to VoiceScreen.MENU, "מתכונים" to VoiceScreen.MENU, "ארוחות" to VoiceScreen.MENU,
        "היסטוריה" to VoiceScreen.HISTORY, "קניות קודמות" to VoiceScreen.HISTORY,
        "הגדרות" to VoiceScreen.SETTINGS, "צאט פוד" to VoiceScreen.MESSAGES, "צאט" to VoiceScreen.MESSAGES,
        "הודעות" to VoiceScreen.MESSAGES, "עזרה" to VoiceScreen.HELP, "בני הבית" to VoiceScreen.HOUSEHOLD,
        "בני בית" to VoiceScreen.HOUSEHOLD, "משפחה" to VoiceScreen.HOUSEHOLD, "שיתוף" to VoiceScreen.HOUSEHOLD,
        "רשימה" to VoiceScreen.LIST, "רשימת קניות" to VoiceScreen.LIST, "בית" to VoiceScreen.HOME,
    ).map { (w, s) -> HebrewText.matchKey(w) to s }

    private fun screenIn(words: List<String>): VoiceScreen? {
        val keys = words.map { HebrewText.matchKey(it) }.filterNot { it in setOf("את", "מסך", "המסך", "דף", "הדף", "לשונית", "הלשונית", "של", "אל") }
        // "להגדרות" is "הגדרות", "למחירים" / "המחירים" are "מחירים": with and without the article
        val bare = keys.map { it.removePrefix("ל") }
        val texts = listOf(bare, bare.map { if (it.startsWith("ה") && it.length > 2) it.drop(1) else it }).map { it.joinToString(" ") }
        return screenWords.firstOrNull { (w, _) -> texts.any { text -> text == w || text.startsWith("$w ") || text.endsWith(" $w") } }?.second
    }

    private val quantityVerbs: Set<String> = listOf("תשנה", "תשני", "שנה", "שני", "תעדכן", "תעדכני", "עדכן", "עדכני", "תתקן", "תתקני").map(HebrewText::matchKey).toSet()
    private val favoriteWords: Set<String> = listOf("מועדף", "כמועדף", "למועדפים", "מועדפים", "במועדפים", "המועדפים").map(HebrewText::matchKey).toSet()
    private val recipeWords: Set<String> = listOf("מתכון", "המתכון", "מתכונים", "המצרכים", "מצרכים", "המרכיבים", "מרכיבים").map(HebrewText::matchKey).toSet()

    /** "ל-3", "ל3", "לשלוש", "ל" + "3": the amount a quantity is changed to, or null. */
    private fun amountAt(tokens: List<String>, i: Int): String? {
        val t = tokens[i]
        if (!t.startsWith("ל")) return null
        val rest = t.drop(1).trimStart('-')
        val tail = tokens.drop(i + 1)
        val head = if (rest.isEmpty()) tail.firstOrNull() ?: return null else rest
        val key = HebrewText.matchKey(head)
        if (key.firstOrNull()?.isDigit() != true && !QuickEntryParser.wordNumbers.containsKey(key)) return null
        return (listOf(head) + if (rest.isEmpty()) tail.drop(1) else tail).joinToString(" ")
    }

    /** Words that ask "is it on the list" at the start ("יש חלב ברשימה", "האם רשמתי חלב"). */
    private val askHas: Set<String> = listOf("יש", "האם", "רשמתי", "רשמנו", "כבר").map(HebrewText::matchKey).toSet()

    /** Words that start a continuation of the sentence before ("וגם לחם", "עוד עגבניות"). */
    private val continuing: Set<String> = listOf("גם", "וגם", "ועוד", "עוד", "ואת", "ו").map(HebrewText::matchKey).toSet()

    /** "it" / "them": the items of the sentence before ("תמחק את זה", "תסמן אותם"). */
    private val pronouns: Set<String> = listOf("זה", "זאת", "אותו", "אותה", "אותם", "אותן", "האלה", "הזה", "הזאת", "אלה", "הכל", "הכול").map(HebrewText::matchKey).toSet()

    /** The names a command is about, for "it" in the next sentence. */
    internal fun namesOf(command: VoiceCommand?): List<String> = when (command) {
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
        // "תפתח את המחירים", "לך להגדרות"
        if (first in openVerbs) screenIn(tokens.drop(1))?.let { return VoiceCommand.Open(it) }
        // "תשנה את החלב ל-3 ליטר"
        if (first in quantityVerbs || (first in polite && HebrewText.matchKey(tokens.getOrNull(1) ?: "") in quantityVerbs)) {
            val rest = tokens.dropWhile { HebrewText.matchKey(it) in polite || HebrewText.matchKey(it) in quantityVerbs }
            val at = rest.indices.firstOrNull { i -> i > 0 && amountAt(rest, i) != null }
            if (at != null) {
                val name = split(rest.take(at).filterNot { HebrewText.matchKey(it) in fillers || HebrewText.matchKey(it) in setOf("כמות", "הכמות", "של") }).joinToString(" ")
                if (name.isNotBlank()) return VoiceCommand.SetQuantity(resolvePronouns(listOf(name), previous).firstOrNull() ?: name, amountAt(rest, at)!!)
            }
            return null
        }
        // "תסמן חלב כמועדף", "תוסיף את הקוטג' למועדפים"
        if (tokens.any { HebrewText.matchKey(it) in favoriteWords }) {
            val names = split(tokens.filterNot { k -> HebrewText.matchKey(k).let { it in favoriteWords || it in fillers || verbs.containsKey(it) || it in polite } })
            return if (names.isEmpty()) null else VoiceCommand.Favorite(resolvePronouns(names, previous))
        }
        // "תוסיף את המתכון של שקשוקה", "את המצרכים לעוגה"
        if (tokens.any { HebrewText.matchKey(it) in recipeWords }) {
            val kind = tokens.take(3).firstNotNullOfOrNull { verbs[HebrewText.matchKey(it)] }
            if (kind == null || kind == Kind.ADD) {
                val name = tokens.filterNot { k -> HebrewText.matchKey(k).let { it in recipeWords || it in fillers || verbs.containsKey(it) || it in polite || it == "של" } }
                    .joinToString(" ").trim()
                return if (name.isBlank()) null else VoiceCommand.AddRecipe(name)
            }
        }
        // "יש חלב ברשימה?", "האם יש לחם", "רשמתי ביצים?"
        if (first in askHas && verbs[HebrewText.matchKey(tokens.getOrNull(1) ?: "")] == null) {
            val rest = tokens.drop(1).dropWhile { HebrewText.matchKey(it) in askHas }
            // "יש לי חלב בבית" tells, it does not ask
            if (rest.any { HebrewText.matchKey(it) in setOf("לי", "לנו", "בבית") }) return null
            val names = split(rest.filterNot { HebrewText.matchKey(it) in fillers })
            if (names.isNotEmpty()) return VoiceCommand.Has(resolvePronouns(names, previous))
        }
        // "מה נשאר בירקות?", "מה צריך מהמקרר?"
        if (first in setOf("מה", "תקריא", "תקריאי", "תגיד", "תגידי").map(HebrewText::matchKey)) sectionIn(tokens.drop(1))?.let { return VoiceCommand.ReadSection(it) }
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

    private val polite: Set<String> = listOf("בבקשה", "תודה", "אז", "טוב", "אוקיי", "אוקי", "רגע", "יופי").map(HebrewText::matchKey).toSet() + hesitations

    /** Words after which only what follows counts ("תוסיף חלב, לא רגע, בעצם לחם": the bread). */
    private val corrections: List<List<String>> = listOf(
        "בעצם", "סליחה", "התכוונתי", "כלומר", "לא רגע", "רגע לא", "לא לא", "אה לא", "טעיתי", "לא משנה", "תתקן", "תתקני",
    ).map { w -> w.split(' ').map(HebrewText::matchKey) }

    /**
     * What counts of [sentence] when the speaker corrected themself on the way: the words after the last correction,
     * with the verb said before it when none follows ("תוסיף חלב, לא רגע, בעצם לחם" → "תוסיף לחם"). The sentence as
     * is when there is no correction, or nothing after it.
     */
    fun lastSaid(sentence: String): String {
        val tokens = sentence.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val keys = tokens.map { HebrewText.matchKey(it.trim(',', '.', '!', '?')) }
        var cut = -1
        for (i in keys.indices) for (c in corrections) {
            if (i + c.size <= keys.size && keys.subList(i, i + c.size) == c) cut = maxOf(cut, i + c.size)
        }
        if (cut <= 0 || cut >= tokens.size) return sentence
        // "בעצם, לא, לחם": what is left of the correction itself
        val tail = tokens.drop(cut).dropWhile { HebrewText.matchKey(it.trim(',', '.', '!', '?')).let { k -> k == "לא" || k in hesitations || k.isEmpty() } }
        if (tail.isEmpty()) return sentence
        val head = tokens.take(cut)
        val verb = head.firstOrNull { verbs.containsKey(HebrewText.matchKey(it.trim(',', '.', '!', '?'))) }?.trim(',', '.', '!', '?')
        val tailHasVerb = tail.take(4).any { verbs.containsKey(HebrewText.matchKey(it.trim(',', '.', '!', '?'))) }
        return (listOfNotNull(verb.takeUnless { tailHasVerb }) + tail).joinToString(" ")
    }

    /** Words that tell a sentence is talk, not a short command: a reason, a condition, an exception, a plan. */
    private val talkWords: Set<String> = listOf(
        "אבל", "חוץ", "מלבד", "בלי", "במקום", "כי", "אם", "בשביל", "בגלל", "מחר", "אורחים", "שבוע", "בשבת", "לשבת",
        "אולי", "נראה", "חושב", "חושבת", "כדאי", "תזכיר", "תזכירי", "כמו", "פעם", "שוב", "ככה",
    ).map(HebrewText::matchKey).toSet()

    /** The longest sentence kept as a short command; anything longer is talk. */
    private const val SHORT_COMMAND = 8

    /**
     * True when [sentence] is free talk rather than a short command: the speaker thinks aloud ("אממ"), corrects
     * themself ("לא רגע, בעצם"), gives a reason or an exception ("כי באים אורחים", "חוץ מהלחם"), mixes two kinds
     * of change ("קניתי חלב ותוסיף לחם"), or just talks at length. Such a sentence is for the model to understand
     * (what is asked, what to leave), not for the phone's word-by-word reading. Short whole commands ("מה ברשימה",
     * "זהו", "כן") are never talk.
     */
    fun isTalk(sentence: String): Boolean {
        val tokens = HebrewText.clean(sentence).replace(Regex("[.!?,]"), " ").split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val keys = tokens.map(HebrewText::matchKey)
        if (whole.containsKey(keys.joinToString(" "))) return false
        if (keys.size > SHORT_COMMAND) return true
        val plain = usualWords.fold(" " + keys.joinToString(" ") + " ") { t, w -> t.replace(" $w ", " ") }.split(' ').filter { it.isNotBlank() }
        if (plain.any { it in hesitations || it in talkWords }) return true
        if (corrections.any { c -> keys.windowed(c.size).any { it == c } }) return true
        // "לא" after the start: "תוסיף חלב לא לחם", "קניתי הכול חוץ... לא את הביצים"
        if (keys.drop(1).any { it == "לא" || it == "ולא" }) return true
        val kinds = keys.mapNotNull { k -> verbs[k] ?: verbs[k.removePrefix("ו")] }.toSet()
        return kinds.size > 1
    }

    /** Words that name a section of the supermarket, without ב / מ / ה / ל before them. */
    private val sectionWords: Map<String, Category> = buildMap {
        for (w in listOf("ירקות", "פירות", "ירקות ופירות", "פירות וירקות", "ירק")) put(w, Category.PRODUCE)
        for (w in listOf("מוצרי חלב", "חלבי", "חלביים", "מקרר", "המקרר", "מוצרי חלב וביצים")) put(w, Category.DAIRY)
        for (w in listOf("מאפים", "מאפייה", "לחמים")) put(w, Category.BAKERY)
        for (w in listOf("בשר", "עוף", "דגים", "בשרים", "קצביה", "בשר עוף ודגים")) put(w, Category.MEAT_FISH)
        for (w in listOf("מזווה", "יבשים", "מוצרים יבשים", "בישול")) put(w, Category.PANTRY)
        for (w in listOf("חטיפים", "דגני בוקר", "ממתקים")) put(w, Category.BREAKFAST_SNACKS)
        for (w in listOf("משקאות", "שתייה", "שתיה")) put(w, Category.DRINKS)
        for (w in listOf("קפואים", "מקפיא", "קפוא")) put(w, Category.FROZEN)
        for (w in listOf("ניקיון", "נקיון", "חומרי ניקוי", "חומרי ניקיון")) put(w, Category.CLEANING)
        for (w in listOf("טואלטיקה", "פארם", "היגיינה")) put(w, Category.TOILETRIES)
        for (w in listOf("תינוקות", "תינוק")) put(w, Category.BABY)
    }.mapKeys { HebrewText.matchKey(it.key) }

    /** Words around a section's name in a question about it ("מה נשאר במחלקת הירקות"). */
    private val sectionFillers: Set<String> = listOf(
        "נשאר", "נשארו", "צריך", "יש", "עוד", "לנו", "לי", "לקנות", "ברשימה", "מהרשימה", "את", "של", "רשום", "רשומים",
        "במחלקת", "מחלקת", "במחלקה", "המחלקה", "מחלקה", "באזור", "אזור", "בקטע", "של", "חסר", "חסרים",
    ).map(HebrewText::matchKey).toSet()

    /** The section [words] ask about ("בירקות", "מהמקרר", "במחלקת החלב"), or null when they name products. */
    private fun sectionIn(words: List<String>): Category? {
        val keys = words.map { HebrewText.matchKey(it) }.filterNot { it in sectionFillers }
        if (keys.isEmpty() || keys.size > 3) return null
        fun bare(k: String): List<String> {
            val out = mutableListOf(k)
            var w = k
            repeat(2) { if (w.length > 3 && w.first() in "במהל") { w = w.drop(1); out += w } }
            return out
        }
        val text = keys.joinToString(" ")
        sectionWords[text]?.let { return it }
        // with its prefixes: "בירקות", "מהמקרר", "במוצרי חלב"
        return bare(keys.first()).firstNotNullOfOrNull { h -> sectionWords[(listOf(h) + keys.drop(1)).joinToString(" ")] }
    }

    /** Words that ask for the usual amount and kind ("תוסיף חלב כרגיל", "את הרגיל של הקוטג'"). */
    private val usualWords: Set<String> = listOf("כרגיל", "הרגיל", "הרגילה", "הרגילים", "כמו תמיד", "כמו בדרך כלל", "כמו שאנחנו קונים").map(HebrewText::matchKey).toSet()

    /**
     * [entry] without the words that ask for the usual ("חלב כרגיל" → "חלב"), or null when it does not ask for it.
     */
    fun usualOf(entry: String): String? {
        var text = " " + HebrewText.matchKey(entry) + " "
        var found = false
        for (w in usualWords.sortedByDescending { it.length }) {
            if (text.contains(" $w ")) { text = text.replace(" $w ", " "); found = true }
        }
        if (!found) return null
        val rest = text.split(' ').filter { it.isNotBlank() && it != "של" && it != "את" }
        return rest.joinToString(" ").ifBlank { null }
    }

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
