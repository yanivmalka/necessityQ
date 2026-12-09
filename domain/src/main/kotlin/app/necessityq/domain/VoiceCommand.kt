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
 *  - "כמה נשאר?" → [Count];  "תדבר לאט יותר", "תשתוק" → [Voice]
 *
 * Acting in the app: "תשנה את החלב ל-3" → [SetQuantity], "תסמן חלב כמועדף" → [Favorite], "יוצאים לקנות" →
 * [StartShopping], "סיימתי לקנות" → [FinishShopping], "תנקה את מה שנקנה" → [ClearBought], "תמחק את כל הרשימה" →
 * [ClearList], "תוסיף את המתכון של שקשוקה" → [AddRecipe], "תבנה רשימה לשבוע" → [WeekList], "תפתח את המחירים" → [Open].
 *
 * Taking back one item: "לא קניתי את החלב", "תחזיר את הלחם לרשימה", "מצאתי ביצים" → [Reopen]; "תבטל את החלב" →
 * [Cancel]; "תוריד את הקוטג' מהמועדפים" → [Favorite] off; "תוסיף הערה לחלב 3 אחוז" → [Note].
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
    /** "כמה נשאר לקנות?": how many lines are left, without reading them all. */
    data object Count : VoiceCommand
    /** "תדבר לאט יותר", "תשתוק", "תענה בקול": how the assistant answers, not the list. */
    data class Voice(val change: VoiceChange) : VoiceCommand
    /** "יש חלב ברשימה?": are these on the list. */
    data class Has(val names: List<String>) : VoiceCommand
    data object Undo : VoiceCommand
    data object End : VoiceCommand
    data object Help : VoiceCommand
    data object Yes : VoiceCommand
    data object No : VoiceCommand
    /** "תשנה את החלב ל-3 ליטר": [amount] as said ("3 ליטר"). */
    data class SetQuantity(val name: String, val amount: String) : VoiceCommand
    /** "תסמן חלב כמועדף" ([on]), "תוריד את החלב מהמועדפים" (not [on]). */
    data class Favorite(val names: List<String>, val on: Boolean = true) : VoiceCommand
    /**
     * "לא קניתי את החלב", "תחזיר את הלחם לרשימה", "מצאתי ביצים": the lines back to plain "to buy": what was marked
     * bought is not, what was missing is not, and what was removed is back on the list.
     */
    data class Reopen(val names: List<String>) : VoiceCommand
    /** "תבטל את החלב": the line's last mark is taken off (bought, missing), or the line itself when it has none. */
    data class Cancel(val names: List<String>) : VoiceCommand
    /**
     * "תוסיף הערה לחלב 3 אחוז": [said] is what came after "הערה" (the line's name, then the note), told apart by the
     * conversation, which knows the lines; [clear]: "תמחק את ההערה של החלב".
     */
    data class Note(val said: String, val clear: Boolean = false) : VoiceCommand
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

/** A change in how the assistant answers: in writing only, aloud again, or at a slower or faster pace. */
enum class VoiceChange { QUIET, ALOUD, SLOWER, FASTER }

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
        // bringing and buying, and the plural "we need" ("תביא חלב", "תקנה לחם", "אנחנו צריכים ביצים")
        for (w in listOf("תביא", "תביאי", "תביאו", "הבא", "הביאי", "תקנה", "תקני", "תקנו", "קח", "קחי", "תיקח", "תקח", "תקחי", "לקחת",
            "צריכים", "צריכות", "נצטרך", "חייבים", "תזמין", "תזמיני"))
            put(HebrewText.matchKey(w), Kind.ADD)
        // the plural, and how speech recognition often hears "תוסיף" ("אוסף חלב", "תוסף חלב"), so the verb is not
        // taken for part of the product's name (#125)
        for (w in listOf("תוסיפו", "הוסיפו", "תכניסו", "תרשמו", "תשים", "תשימי", "תשימו", "שים", "אוסיף", "נוסיף", "אוסף", "תוסף"))
            put(HebrewText.matchKey(w), Kind.ADD)
        for (w in listOf("קניתי", "קנינו", "לקחתי", "לקחנו", "סמן", "סמני", "תסמן", "תסמני"))
            put(HebrewText.matchKey(w), Kind.BOUGHT)
        for (w in listOf("תמחק", "תמחקי", "מחק", "מחקי", "תסיר", "תסירי", "הסר", "הסירי", "תוריד", "תורידי", "הורד", "הורידי"))
            put(HebrewText.matchKey(w), Kind.REMOVE)
        for (w in listOf("נגמר", "נגמרה", "נגמרו", "חסר", "חסרה", "חסרים", "אזל", "אזלה", "אזלו", "אין"))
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
        for (w in listOf("זהו", "זה הכל", "זה הכול", "זהו זה", "סיימתי", "סיימנו", "תודה", "תודה רבה", "זהו תודה", "ביי", "להתראות", "די", "יאללה ביי", "זה מספיק", "אין עוד", "לא תודה", "זהו זה תודה",
            "זהו להיום", "זה הכל להיום", "זה הכול להיום", "זהו בינתיים", "זה הכל בינתיים", "זה הכול בינתיים", "סיימנו להיום",
            "לא תודה זהו", "זהו לא תודה", "יופי תודה", "מצוין תודה", "אחלה תודה", "תודה יופי", "תודה זה הכל", "תודה זה הכול",
            "אפשר לסגור", "תסגור", "תסגרי", "סגור", "לסגור", "תסגור את העוזר", "תסגרי את העוזר", "שלום", "יאללה להתראות", "לילה טוב"))
            put(HebrewText.matchKey(w), VoiceCommand.End)
        for (w in listOf("עזרה", "הצילו", "מה אפשר להגיד", "מה אפשר לעשות", "מה אתה יודע לעשות", "מה את יודעת לעשות", "איך זה עובד", "מה אני יכול להגיד", "מה אני יכולה להגיד"))
            put(HebrewText.matchKey(w), VoiceCommand.Help)
        for (w in listOf("כן", "כן כן", "כן בבקשה", "בטח", "בטח בבקשה", "נכון", "אוקיי", "אוקי", "בסדר", "יאללה", "סבבה", "כן תוסיף", "כן תוסיפי", "למה לא",
            "כן בטח", "בטח שכן", "כן כן כן", "כמובן", "ודאי", "בוודאי", "בהחלט", "נכון מאוד", "קדימה", "אחלה", "מצוין", "יופי",
            "כן תוסיף את זה", "כן תוסיפי את זה", "כן תעשה את זה", "כן תעשי את זה", "תעשה את זה", "תעשי את זה", "כן תמחק", "כן תמחקי",
            "כן תסיים", "כן תסיימי", "כן בבקשה תוסיף", "כן בבקשה תוסיפי"))
            put(HebrewText.matchKey(w), VoiceCommand.Yes)
        for (w in listOf("לא", "לא לא", "לא צריך", "עזוב", "עזבי", "לא תוסיף", "לא תוסיפי", "אל תוסיף", "אל תוסיפי", "לא עכשיו",
            "אין צורך", "לא משנה", "שכח מזה", "תשכח מזה", "תשכחי מזה", "עזוב את זה", "עזבי את זה", "לא רוצה", "ממש לא", "בכלל לא",
            "אל תעשה את זה", "אל תעשי את זה", "אל תמחק", "אל תמחקי", "לא תמחק", "לא תמחקי", "לא לא תודה"))
            put(HebrewText.matchKey(w), VoiceCommand.No)
        for (w in listOf(
            "מה ברשימה", "מה יש ברשימה", "מה יש ברשימת הקניות", "מה ברשימת הקניות", "מה צריך לקנות", "מה צריך", "מה עוד צריך",
            "מה נשאר", "מה נשאר לקנות", "מה חסר", "מה חסר לנו", "מה חסר בבית", "מה אני צריך לקנות", "מה אני צריכה לקנות",
            "תקריא את הרשימה", "תקריאי את הרשימה", "תקרא את הרשימה", "תקראי את הרשימה", "תגיד מה ברשימה", "תגידי מה ברשימה",
            "מה יש לנו ברשימה", "מה רשום", "מה רשום ברשימה", "רשימה", "הרשימה", "מה נשאר ברשימה",
            "מה עוד נשאר", "מה נשאר עוד", "מה עוד חסר", "מה עוד יש ברשימה", "מה עוד צריך לקנות", "תקריא לי את הרשימה",
            "תקריאי לי את הרשימה", "מה כתוב ברשימה", "מה רשמנו", "מה רשמנו עד עכשיו", "מה יש עד עכשיו",
        )) put(HebrewText.matchKey(w), VoiceCommand.ReadList)
        for (w in listOf(
            "כמה נשאר", "כמה נשאר לקנות", "כמה עוד נשאר", "כמה פריטים יש ברשימה", "כמה פריטים ברשימה", "כמה פריטים נשארו",
            "כמה פריטים נשאר", "כמה דברים נשארו", "כמה דברים נשאר", "כמה דברים יש ברשימה", "כמה מוצרים ברשימה", "כמה מוצרים יש ברשימה",
            "כמה מוצרים נשארו", "כמה עוד צריך לקנות", "כמה זה ברשימה", "כמה יש ברשימה",
        )) put(HebrewText.matchKey(w), VoiceCommand.Count)
        for (w in listOf(
            "תשתוק", "תשתקי", "שקט", "תהיה בשקט", "תהיי בשקט", "תפסיק לדבר", "תפסיקי לדבר", "די לדבר", "בלי קול", "בלי לדבר",
            "רק בכתב", "תענה בכתב", "תעני בכתב", "תענה רק בכתב", "תעני רק בכתב", "בלי להקריא", "אל תדבר", "אל תדברי",
        )) put(HebrewText.matchKey(w), VoiceCommand.Voice(VoiceChange.QUIET))
        for (w in listOf(
            "תדבר", "תדברי", "תענה בקול", "תעני בקול", "תחזור לדבר", "תחזרי לדבר", "עם קול", "תקריא בקול", "תקריאי בקול", "תדבר איתי", "תדברי איתי",
        )) put(HebrewText.matchKey(w), VoiceCommand.Voice(VoiceChange.ALOUD))
        for (w in listOf(
            "תדבר לאט", "תדברי לאט", "תדבר יותר לאט", "תדברי יותר לאט", "תדבר לאט יותר", "תדברי לאט יותר", "לאט יותר", "יותר לאט",
            "תאט", "תאטי", "לאט", "לאט לאט", "לאט בבקשה", "יותר לאט בבקשה", "מהר מדי", "אתה מדבר מהר", "את מדברת מהר",
        )) put(HebrewText.matchKey(w), VoiceCommand.Voice(VoiceChange.SLOWER))
        for (w in listOf(
            "תדבר מהר", "תדברי מהר", "תדבר יותר מהר", "תדברי יותר מהר", "תדבר מהר יותר", "תדברי מהר יותר", "מהר יותר", "יותר מהר",
            "תאיץ", "תאיצי", "תזרז", "תזרזי", "לאט מדי", "אתה מדבר לאט", "את מדברת לאט",
        )) put(HebrewText.matchKey(w), VoiceCommand.Voice(VoiceChange.FASTER))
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
        "תפתח", "תפתחי", "פתח", "פתחי", "תראה", "תראי", "תעבור", "תעברי", "עבור", "לך", "תלך", "תלכי", "תיכנס", "תכנס", "תכנסי", "תקפוץ", "תקפצי", "תחזור", "תחזרי", "חזור", "חזרי",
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

    private val quantityVerbs: Set<String> = listOf("תשנה", "תשני", "שנה", "שני", "תעדכן", "תעדכני", "עדכן", "עדכני", "תתקן", "תתקני", "תגדיל", "תגדילי", "תקטין", "תקטיני", "תעלה", "תעלי").map(HebrewText::matchKey).toSet()
    private val favoriteWords: Set<String> = listOf("מועדף", "כמועדף", "למועדפים", "מועדפים", "במועדפים", "המועדפים", "מהמועדפים", "ממועדפים", "המועדף", "מועדפת", "כמועדפת").map(HebrewText::matchKey).toSet()
    /** Words that take a mark off rather than put it on ("תוריד מהמועדפים", "לא מועדף"). */
    private val unmarkWords: Set<String> = listOf(
        "תוריד", "תורידי", "הורד", "הורידי", "תמחק", "תמחקי", "מחק", "תסיר", "תסירי", "הסר", "תבטל", "תבטלי", "בטל", "בטלי", "לא", "כבר",
        "מהמועדפים", "ממועדפים",
    ).map(HebrewText::matchKey).toSet()

    /** Openings that take one item back to "to buy" ("לא קניתי", "תחזיר", "מצאתי"), longest first. */
    private val reopenOpenings: List<List<String>> = listOf(
        "עוד לא קניתי", "עוד לא קנינו", "בעצם לא קניתי", "בעצם לא קנינו", "לא קניתי", "לא קנינו", "לא לקחתי", "לא לקחנו",
        "תחזיר", "תחזירי", "החזר", "החזירי", "תשחזר", "תשחזרי", "שחזר", "שחזרי", "מצאתי", "מצאנו",
        "תבטל את הסימון של", "תבטלי את הסימון של", "תבטל את הסימון", "תבטלי את הסימון", "תבטל סימון", "תבטלי סימון",
        "תוריד את הסימון של", "תורידי את הסימון של", "תוריד את הסימון", "תורידי את הסימון", "תוריד סימון", "תורידי סימון",
        "תוריד את החסר", "תורידי את החסר", "תוריד חסר", "תורידי חסר",
    ).map { o -> o.split(' ').map(HebrewText::matchKey) }.sortedByDescending { it.size }

    /** Endings that say a line is not missing after all ("החלב כבר לא חסר", "יש חלב בבית"). */
    private val notMissingEndings: List<List<String>> = listOf(
        "כבר לא חסר", "כבר לא חסרה", "כבר לא חסרים", "כבר לא חסרות", "לא חסר", "לא חסרה", "לא חסרים", "לא חסרות", "לא נגמר", "לא נגמרה", "לא נגמרו",
        "לא נקנה", "לא נקנתה", "לא נקנו",
    ).map { o -> o.split(' ').map(HebrewText::matchKey) }.sortedByDescending { it.size }

    /** "תבטל את החלב": a verb that cancels one item (not "תבטל" alone, which takes back the last change). */
    private val cancelVerbs: Set<String> = listOf("תבטל", "תבטלי", "בטל", "בטלי").map(HebrewText::matchKey).toSet()

    /** "הערה" and its forms ("תוסיף הערה לחלב", "תמחק את ההערה של הלחם"). */
    private val noteWords: Set<String> = listOf("הערה", "ההערה", "הערות", "ההערות", "הערה:", "ההערה:").map(HebrewText::matchKey).toSet()
    private val clearNoteVerbs: Set<String> = listOf("תמחק", "תמחקי", "מחק", "תוריד", "תורידי", "הורד", "תסיר", "תסירי", "הסר", "תבטל", "תבטלי", "בטל", "תנקה", "תנקי").map(HebrewText::matchKey).toSet()

    /** Words around the items of [Reopen] that are not part of them ("לרשימה", "בבית"). */
    private val reopenFillers: Set<String> = listOf("את", "לרשימה", "לרשימת", "הקניות", "בחזרה", "בבית", "לנו", "לי", "בעצם", "יש", "ה", "של", "מ").map(HebrewText::matchKey).toSet()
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
        is VoiceCommand.Favorite -> command.names
        is VoiceCommand.Reopen -> command.names
        is VoiceCommand.Cancel -> command.names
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

        // "תוריד קצב", "תעלה את המהירות", "אתה מדבר מהר מדי": the pace, said in words the whole sentences don't have
        paceOf(tokens)?.let { return VoiceCommand.Voice(it) }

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
        // "תוסיף הערה לחלב 3 אחוז", "תמחק את ההערה של הלחם"
        val noteAt = tokens.indexOfFirst { HebrewText.matchKey(it).trimEnd(':') in noteWords }
        if (noteAt in 0..3) {
            val clear = tokens.take(noteAt).any { HebrewText.matchKey(it) in clearNoteVerbs }
            val said = tokens.drop(noteAt + 1).joinToString(" ").trim()
            return if (said.isBlank()) null else VoiceCommand.Note(said, clear)
        }
        // "תסמן חלב כמועדף", "תוסיף את הקוטג' למועדפים", "תוריד את החלב מהמועדפים"
        if (tokens.any { HebrewText.matchKey(it) in favoriteWords }) {
            val keys = tokens.map(HebrewText::matchKey)
            val off = keys.any { it in unmarkWords && it !in setOf("כבר") }
            val names = split(tokens.filterNot { k -> HebrewText.matchKey(k).let { it in favoriteWords || it in fillers || verbs.containsKey(it) || it in polite || it in unmarkWords } })
            return if (names.isEmpty()) null else VoiceCommand.Favorite(resolvePronouns(names, previous), on = !off)
        }
        // "לא קניתי את החלב", "תחזיר את הלחם לרשימה", "מצאתי ביצים", "החלב כבר לא חסר"
        reopenOf(tokens, previous)?.let { return it }
        // "תבטל את החלב": one item cancelled ("תבטל" alone, or "תבטל את זה", is the undo, matched whole above)
        if (first in cancelVerbs || (first in polite && HebrewText.matchKey(tokens.getOrNull(1) ?: "") in cancelVerbs)) {
            val rest = tokens.dropWhile { HebrewText.matchKey(it) in polite || HebrewText.matchKey(it) in cancelVerbs }
            val names = split(rest.filterNot { HebrewText.matchKey(it) in fillers })
            if (names.isNotEmpty()) {
                val words = names.singleOrNull()?.split(' ')?.map(HebrewText::matchKey)
                // "תבטל אותו" with nothing before it is the undo
                if (words != null && words.all { it in pronouns } && namesOf(previous).isEmpty()) return VoiceCommand.Undo
                return VoiceCommand.Cancel(resolvePronouns(names, previous))
            }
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

        // "אל תשכח חלב", "לא לשכוח לחם": a reminder to buy
        val words = forgetNot.firstOrNull { f -> tokens.size > f.size && tokens.take(f.size).map(HebrewText::matchKey) == f }
            ?.let { f -> listOf("תוסיף") + tokens.drop(f.size) } ?: tokens
        // the verb may follow "אני" / "בבקשה" ("אני צריך חלב", "בבקשה תוסיף חלב"); the first verb found decides
        val verbIndex = words.take(4).indexOfFirst { verbs.containsKey(HebrewText.matchKey(it)) }
        var kind = if (verbIndex >= 0) verbs.getValue(HebrewText.matchKey(words[verbIndex])) else Kind.ADD
        // "צריך לקנות חלב", "תוסיף לקנות": a second verb of the same kind is part of the asking, not of the product
        var rest = if (verbIndex >= 0) words.drop(verbIndex + 1).dropWhile { verbs[HebrewText.matchKey(it)] == kind || HebrewText.matchKey(it) in fillers } else words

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

        val parts = resolvePronouns(split(joined(rest).filterNot { HebrewText.matchKey(it) in fillers }), previous)
        if (parts.isEmpty()) return null
        // "אין חלב" is missing milk, but "אין לי מושג" names no product: only known products are read so
        if (verbIndex >= 0 && HebrewText.matchKey(words[verbIndex]) == NONE && parts.any { QuickAddIntent.needsReading(it, emptyList()) }) return null
        return when (kind) {
            Kind.ADD -> VoiceCommand.Add(parts)
            Kind.BOUGHT -> VoiceCommand.Bought(parts)
            Kind.REMOVE -> VoiceCommand.Remove(parts)
            Kind.MISSING -> VoiceCommand.Missing(parts)
        }
    }

    /** Words that say the talk is about the assistant's speaking ("קצב", "מהירות", "מדבר"), not a product. */
    private val paceWords: Set<String> = listOf(
        "קצב", "הקצב", "בקצב", "מהירות", "המהירות", "במהירות", "דיבור", "הדיבור", "בדיבור", "הדיבור", "לדבר", "תדבר", "תדברי",
        "מדבר", "מדברת", "תקריא", "תקריאי", "להקריא", "מקריא", "מקריאה",
    ).map(HebrewText::matchKey).toSet()
    private val slowWords: Set<String> = listOf("לאט", "איטי", "איטית", "יותר לאט", "בנחת").map(HebrewText::matchKey).toSet()
    private val fastWords: Set<String> = listOf("מהר", "מהיר", "מהירה", "יותר מהר").map(HebrewText::matchKey).toSet()
    private val LESS = HebrewText.matchKey("פחות")
    private val tooWords: Set<String> = listOf("מדי", "מידי", "מדיי", "מידיי").map(HebrewText::matchKey).toSet()
    private val downWords: Set<String> = listOf(
        "תוריד", "תורידי", "להוריד", "הורד", "הורידי", "תנמיך", "תנמיכי", "להנמיך", "תקטין", "תקטיני", "להקטין", "תאט", "תאטי",
        "להאט", "תפחית", "תפחיתי", "להפחית", "פחות", "תרגיע", "תרגיעי", "להרגיע", "תרגע", "תירגע", "תירגעי",
    ).map(HebrewText::matchKey).toSet()
    private val upWords: Set<String> = listOf(
        "תעלה", "תעלי", "להעלות", "תגביר", "תגבירי", "להגביר", "תגדיל", "תגדילי", "להגדיל", "תאיץ", "תאיצי", "להאיץ",
        "תזרז", "תזרזי", "לזרז", "תמהר", "תמהרי", "למהר",
    ).map(HebrewText::matchKey).toSet()

    /**
     * A change of the assistant's pace said in other words than the whole sentences ("תוריד קצב", "להעלות את
     * המהירות", "אתה מדבר מהר מדי"): a word about speaking, and which way. Null when the sentence names no speaking
     * ("תביא מהר חלב" is milk) or no direction.
     */
    private fun paceOf(tokens: List<String>): VoiceChange? {
        val keys = tokens.map { HebrewText.matchKey(it.trim(',', '.', '!', '?')) }.filter { it.isNotEmpty() }
        // "תקריא את הרשימה לאט" asks for the list
        if (keys.size > 7 || keys.none { it in paceWords } || keys.any { "רשימ" in it }) return null
        // "מהר מדי" and "פחות מהר" ask for the other way
        val too = keys.any { it in tooWords } != keys.any { it == LESS }
        return when {
            keys.any { it in slowWords } -> if (too) VoiceChange.FASTER else VoiceChange.SLOWER
            keys.any { it in fastWords } -> if (too) VoiceChange.SLOWER else VoiceChange.FASTER
            keys.any { it in downWords } -> VoiceChange.SLOWER
            keys.any { it in upWords } -> VoiceChange.FASTER
            else -> null
        }
    }

    /** The [VoiceCommand.Reopen] in [tokens] ("לא קניתי חלב", "החלב לא חסר"), or null. */
    private fun reopenOf(tokens: List<String>, previous: VoiceCommand?): VoiceCommand? {
        val keys = tokens.map { HebrewText.matchKey(it).trimEnd(',') }
        val start = keys.indexOfFirst { it !in polite }.takeIf { it >= 0 } ?: return null
        val rest = keys.drop(start)
        val opening = reopenOpenings.firstOrNull { o -> rest.size > o.size && rest.take(o.size) == o }
        val words: List<String> = when {
            opening != null -> tokens.drop(start + opening.size)
            else -> {
                val ending = notMissingEndings.firstOrNull { e -> rest.size > e.size && rest.takeLast(e.size) == e } ?: return null
                tokens.drop(start).dropLast(ending.size)
            }
        }
        // "תוריד את הסימון מהחלב": the item joined to "מ"
        val marked = opening?.lastOrNull()?.let { it.endsWith("סימון") || it.endsWith("חסר") } == true
        val cleaned = words.mapIndexed { i, w -> if (i == 0 && marked && w.startsWith("מ") && w.length > 3) w.drop(1) else w }
            .filterNot { HebrewText.matchKey(it) in reopenFillers || HebrewText.matchKey(it) in fillers }
        val names = split(cleaned)
        if (names.isEmpty()) return null
        val resolved = resolvePronouns(names, previous)
        // "תחזיר אותו" with nothing before it: the last change taken back
        return if (resolved.isEmpty()) VoiceCommand.Undo else VoiceCommand.Reopen(resolved)
    }

    /** "זה" / "אותם" alone stand for the items of the sentence before; without one, nothing is meant. */
    private fun resolvePronouns(parts: List<String>, previous: VoiceCommand?): List<String> {
        if (parts.size != 1) return parts
        val words = parts.single().split(' ').map(HebrewText::matchKey)
        if (words.isEmpty() || !words.all { it in pronouns }) return parts
        return namesOf(previous)
    }

    /** Openings that ask not to forget something, which is asking to add it. */
    private val forgetNot: List<List<String>> = listOf(
        "אל תשכח", "אל תשכחי", "אל תשכחו", "לא לשכוח", "שלא נשכח", "שלא תשכח", "שלא תשכחי", "אסור לשכוח",
    ).map { w -> w.split(' ').map(HebrewText::matchKey) }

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
     * "זהו", "כן") are never talk. [byLength] false: length alone does not make talk (a long list of products is
     * still a command the phone can do at once).
     */
    fun isTalk(sentence: String, byLength: Boolean = true): Boolean {
        val tokens = HebrewText.clean(sentence).replace(Regex("[.!?,]"), " ").split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val keys = tokens.map(HebrewText::matchKey)
        if (whole.containsKey(keys.joinToString(" "))) return false
        if (byLength && keys.size > SHORT_COMMAND) return true
        val plain = usualWords.fold(" " + keys.joinToString(" ") + " ") { t, w -> t.replace(" $w ", " ") }.split(' ').filter { it.isNotBlank() }
        if (plain.any { it in hesitations || it in talkWords }) return true
        if (corrections.any { c -> keys.windowed(c.size).any { it == c } }) return true
        // "לא" after the start: "תוסיף חלב לא לחם", "קניתי הכול חוץ... לא את הביצים"; but "עוד לא קניתי חלב" and
        // "החלב כבר לא חסר" are short commands of their own
        val plainNo = reopenOpenings.none { o -> keys.size > o.size && keys.take(o.size) == o } &&
            notMissingEndings.none { e -> keys.size > e.size && keys.takeLast(e.size) == e }
        if (plainNo && keys.drop(1).any { it == "לא" || it == "ולא" }) return true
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
        "אני", "אנחנו", "צריכה", "צריכים", "עוד",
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
     * beginning with ו is cut only when what is left is a number or a known word ("וגבינה", "ו3", "והביצים"), so
     * "וניל" stays. Names said one after another with no word between them, as speech recognition writes them
     * ("חלב לחם ביצים"), are cut where each is a product of the catalogue ([byProducts]).
     */
    /** "לחמים וגם ביצים": "וגם" between products parts them, before it is dropped with the other filler words. */
    private fun joined(words: List<String>): List<String> = words.mapIndexed { i, w ->
        val next = words.getOrNull(i + 1)?.let(HebrewText::matchKey)
        if (next == ALSO && !w.endsWith(",")) "$w," else w
    }

    private val ALSO = HebrewText.matchKey("וגם")

    private fun split(words: List<String>): List<String> {
        val parts = mutableListOf<MutableList<String>>(mutableListOf())
        words.forEachIndexed { i, raw ->
            var word = raw
            val comma = word.endsWith(",")
            if (comma) word = word.dropLast(1)
            if (HebrewText.matchKey(word) == "ועוד") { parts.add(mutableListOf()); return@forEachIndexed }
            if (i > 0 && word.length >= 2 && word.startsWith("ו")) {
                val stripped = word.drop(1)
                val key = HebrewText.matchKey(stripped)
                if (parts.last().isNotEmpty() && (key.firstOrNull()?.isDigit() == true || QuickEntryParser.wordNumbers.containsKey(key) || vocabulary.isWord(key) || withoutArticle(key) != null)) {
                    parts.add(mutableListOf())
                    word = stripped
                }
            }
            // "החלב" is "חלב": the article is dropped when what is left is a known word and the whole is not
            if (word.length > 3 && word.startsWith("ה") && !vocabulary.isWord(HebrewText.matchKey(word)) && vocabulary.isWord(HebrewText.matchKey(word.drop(1)))) {
                word = word.drop(1)
            }
            if (word.isNotEmpty()) parts.last().add(word)
            if (comma) parts.add(mutableListOf())
        }
        return parts.map { it.joinToString(" ").trim() }.filter { it.isNotBlank() }.flatMap(::byProducts)
    }

    /** [key] without ה when that is a known word and [key] is not ("הביצים" → "ביצים"); else null. */
    private fun withoutArticle(key: String): String? =
        if (key.length > 3 && key.startsWith("ה") && !vocabulary.isWord(key) && vocabulary.isWord(key.drop(1))) key.drop(1) else null

    /** "אין": missing, when what follows is a product. */
    private val NONE = HebrewText.matchKey("אין")

    /** Words that are a product ("לבן", the dairy) but after another product describe it ("קמח לבן"). */
    private val describing: Set<String> = listOf(
        "לבן", "לבנה", "לבנים", "לבנות", "שחור", "שחורה", "שחורים", "אדום", "אדומה", "אדומים", "ירוק", "ירוקה", "ירוקים",
        "צהוב", "צהובה", "צהובים", "כתום", "כתומה", "מלא", "מלאה", "מלאים", "מתוק", "מתוקה", "חריף", "חריפה", "טרי", "טרייה",
        "טריים", "קפוא", "קפואה", "קפואים", "מעושן", "מעושנת", "מתובל", "מתובלת", "קלוי", "קלויה", "קלויים", "טבעי", "טבעית",
        "דל", "רגיל", "רגילה", "גדול", "גדולה", "גדולים", "קטן", "קטנה", "קטנים", "שלם", "שלמה", "טחון", "טחונה", "פרוס", "פרוסה",
    ).map(HebrewText::matchKey).toSet()

    /** The first word of each catalogue name of more than one word ("גבינה" of "גבינה לבנה"): never a word that only describes. */
    private val nameStarts: Set<String> by lazy {
        Catalog.items.flatMap { it.allNames }.map(HebrewText::matchKey).filter { ' ' in it }.map { it.substringBefore(' ') }.toSet()
    }

    /**
     * Products named by what they are made of ("קמח" of "קמח תפוחי אדמה", "מיץ" of "מיץ תפוזים"): followed by a
     * fruit, a vegetable or one of [sources], the two are one product, not two.
     */
    private val madeOf: Set<String> = listOf(
        "קמח", "מיץ", "רסק", "ריבה", "ריבת", "חמאת", "ממרח", "תמצית", "אבקת", "סירופ", "נקטר", "מחית", "פירה", "שמן",
        "עוגת", "גלידת", "רוטב", "מרק", "פתיתי", "צ'יפס",
    ).map(HebrewText::matchKey).toSet()

    /** What, besides fruit and vegetables, a product is often made of ("קמח שקדים", "חמאת בוטנים"). */
    private val sources: Set<String> = setOf("שקדים", "בוטנים", "תירס", "קוקוס", "אגוזים", "אגוזי מלך", "שומשום")

    /** The longest run of words read as one product. */
    private const val LONGEST_NAME = 4

    /**
     * [part] cut into the catalogue products it names one after another ("חלב לחם ביצים" → three), longest names
     * first ("גבינה צהובה ביצים" → "גבינה צהובה", "ביצים"). Kept whole when it is a product by itself, holds an
     * amount, or any of its words is not part of a product ("לחם מלא", "חלב סויה"): then it is one name.
     */
    private fun byProducts(part: String): List<String> {
        val words = part.split(' ').filter { it.isNotBlank() }
        if (words.size < 2 || Catalog.lookup(part) != null) return listOf(part)
        if (words.any { w -> HebrewText.matchKey(w).let { it.firstOrNull()?.isDigit() == true || QuickEntryParser.wordNumbers.containsKey(it) } }) return listOf(part)
        fun known(run: List<String>, first: Boolean): Boolean {
            val key = HebrewText.matchKey(run.joinToString(" "))
            // "קמח לבן", "יין אדום": a word that describes the product before it is not a product of its own there
            if (!first && run.size == 1 && key in describing) return false
            if (Catalog.lookup(key) != null || (run.first().startsWith("ה") && Catalog.lookup(key.drop(1)) != null)) return true
            // "קמח תפוחי אדמה", "מיץ תפוזים", "ריבת תותים": a product made of the produce named after it is one name
            if (run.size >= 2 && HebrewText.matchKey(run.first()).let { it in madeOf || it.removePrefix("ה") in madeOf } &&
                Catalog.lookup(HebrewText.matchKey(run.drop(1).joinToString(" "))).let { it != null && (it.category == Category.PRODUCE || it.name in sources) }
            ) return true
            // a product and, after it, a word that is no product of its own ("שוקולד מריר", "חלב סויה"): the word
            // tells which, so the two are one name, and the other products said around them are still cut apart
            if (run.size != 2) return false
            val last = HebrewText.matchKey(run.last())
            val head = HebrewText.matchKey(run.first())
            return (last in describing || (Catalog.lookup(last) == null && last !in nameStarts)) &&
                (Catalog.lookup(head) != null || (head.startsWith("ה") && Catalog.lookup(head.drop(1)) != null))
        }
        // the cut with the fewest products, so a longer name wins over its words ("שמן זית" over "שמן", "זית")
        val best = arrayOfNulls<List<Int>>(words.size + 1)
        best[0] = emptyList()
        for (end in 1..words.size) {
            for (len in 1..minOf(LONGEST_NAME, end)) {
                val before = best[end - len] ?: continue
                if (!known(words.subList(end - len, end), first = end - len == 0)) continue
                val cut = before + end
                if (best[end] == null || cut.size < best[end]!!.size) best[end] = cut
            }
        }
        val cuts = best[words.size] ?: return listOf(part)
        if (cuts.size < 2) return listOf(part)
        var from = 0
        return cuts.map { to -> words.subList(from, to).joinToString(" ").also { from = to } }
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
