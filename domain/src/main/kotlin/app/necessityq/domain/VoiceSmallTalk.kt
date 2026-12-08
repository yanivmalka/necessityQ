package app.necessityq.domain

import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * Talk that is not about the list ("ספר לי על עצמך", "מה שלומך", "מה השעה", "תספר בדיחה"), answered on the phone at
 * once, without waiting for the model: a conversation with the assistant feels like one, and is never held up by it.
 */
object VoiceSmallTalk {
    private enum class Topic { ABOUT, HOW_ARE_YOU, HELLO, PRAISE, SORRY, AI, TIME, DATE, JOKE, NAME }

    /** Whole sentences, matched without punctuation and polite words. */
    private val whole: Map<String, Topic> = buildMap {
        fun put(topic: Topic, vararg ws: String) { for (w in ws) put(HebrewText.matchKey(w), topic) }
        put(Topic.ABOUT,
            "ספר לי על עצמך", "תספר לי על עצמך", "ספרי לי על עצמך", "תספרי לי על עצמך", "ספר על עצמך", "תספר על עצמך",
            "מי אתה", "מי את", "מה אתה", "מה את", "מה אתה בעצם", "מי זה", "מי מדבר", "מה זה העוזר", "מה זה העוזר הקולי",
            "מה התפקיד שלך", "מה אתה עושה", "מה את עושה", "תציג את עצמך", "תציגי את עצמך", "הצג את עצמך")
        put(Topic.NAME, "איך קוראים לך", "מה השם שלך", "יש לך שם", "מה שמך")
        put(Topic.HOW_ARE_YOU,
            "מה שלומך", "מה נשמע", "מה קורה", "מה המצב", "מה העניינים", "איך אתה", "איך את", "מה איתך", "איך הולך",
            "איך היום שלך", "מה שלומך היום")
        put(Topic.HELLO,
            "היי", "הי", "הלו", "אהלן", "אהלן וסהלן", "שלום לך", "שלום שלום", "בוקר טוב", "צהריים טובים", "ערב טוב", "היי שם",
            "היי עוזר", "שלום עוזר", "מה הולך", "אהלן אחי", "היי אחי")
        put(Topic.PRAISE,
            "כל הכבוד", "יפה מאוד", "אתה גאון", "את גאונה", "אתה מעולה", "את מעולה", "אתה תותח", "את תותחית", "אתה אלוף",
            "את אלופה", "אתה חמוד", "וואו", "מדהים", "אתה הכי טוב", "את הכי טובה", "אתה עוזר טוב", "עבודה טובה", "יפה")
        put(Topic.SORRY,
            "לא הבנת", "לא הבנת אותי", "אתה לא מבין", "את לא מבינה", "אתה טיפש", "את טיפשה", "זה לא מה שאמרתי",
            "לא אמרתי את זה", "אתה לא מקשיב", "את לא מקשיבה", "מה נסגר איתך", "אוף")
        put(Topic.AI,
            "אתה רובוט", "את רובוטית", "אתה בינה מלאכותית", "את בינה מלאכותית", "אתה אמיתי", "את אמיתית", "אתה בן אדם",
            "את בת אדם", "אתה חי", "אתה צאט גיפיטי", "אתה גוגל", "אתה מחשב")
        put(Topic.TIME, "מה השעה", "מה השעה עכשיו", "כמה השעה", "השעה", "מה השעה בבקשה")
        put(Topic.DATE,
            "איזה יום היום", "איזה יום", "מה היום", "מה התאריך", "מה התאריך היום", "איזה תאריך היום", "איזה תאריך",
            "איזה יום בשבוע")
        put(Topic.JOKE,
            "ספר לי בדיחה", "תספר לי בדיחה", "ספרי לי בדיחה", "תספרי לי בדיחה", "ספר בדיחה", "תספר בדיחה", "בדיחה",
            "תצחיק אותי", "תצחיקי אותי", "יש לך בדיחה", "עוד בדיחה")
    }

    /** Distinctive words that make a sentence small talk even when said at more length ("אז ספר לי קצת על עצמך"). */
    private val within: List<Pair<List<String>, Topic>> = listOf(
        "על עצמך" to Topic.ABOUT, "בדיחה" to Topic.JOKE, "מה השעה" to Topic.TIME, "מה שלומך" to Topic.HOW_ARE_YOU,
        "איך קוראים לך" to Topic.NAME, "בינה מלאכותית" to Topic.AI,
    ).map { (w, t) -> w.split(' ').map(HebrewText::matchKey) to t }

    private val polite = listOf("בבקשה", "אז", "נו", "תגיד", "תגידי", "תגיד לי", "רגע", "אממ", "אה", "יא", "עוזר", "עוזרת")
        .map(HebrewText::matchKey).toSet()

    private val jokes = listOf(
        "למה העגבנייה האדימה? כי היא ראתה את הסלט מתלבש. מה להוסיף לרשימה?",
        "מה אמר הלחם לחמאה? בלעדייך אני סתם פרוסה. מה עוד צריך?",
        "למה הבננה הלכה לרופא? כי היא לא הרגישה טוב, היא הרגישה צהוב. מה להוסיף?",
        "מה ההבדל בין רשימת קניות לבין זיכרון? את הרשימה אני לא שוכח. מה לרשום?",
    )
    private var jokeAt = 0

    /**
     * The answer to [sentence] when it is small talk, or null when it is not. [now] tells the hour and the day;
     * [needed] is how many lines are left to buy, so an answer can lead back to the list.
     */
    fun answer(sentence: String, now: LocalDateTime, needed: Int, shopping: Boolean): String? {
        val keys = HebrewText.clean(sentence).replace(Regex("[.!?,]"), " ").split(' ').filter { it.isNotBlank() }.map(HebrewText::matchKey)
        if (keys.isEmpty()) return null
        val plain = keys.filterNot { it in polite }
        val topic = whole[keys.joinToString(" ")] ?: whole[plain.joinToString(" ")]
            ?: within.firstOrNull { (w, _) -> keys.size <= MAX_WORDS && keys.windowed(w.size).any { it == w } }?.second
            ?: return null
        val next = if (shopping) "מה קנית?" else "מה להוסיף לרשימה?"
        return when (topic) {
            Topic.ABOUT -> "אני העוזר הקולי של רשימת הקניות. אני רושם מה צריך, מסמן מה נקנה, מקריא את הרשימה, " +
                "מוסיף מצרכים למתכון ומזכיר מה עומד להיגמר. מספיק לדבר אליי רגיל, למשל: תוסיף חלב ושני לחמים. $next"
            Topic.NAME -> "אין לי שם מיוחד, אני העוזר הקולי של הרשימה. $next"
            Topic.HOW_ARE_YOU -> "מצוין, תודה ששאלת. " + when {
                shopping && needed > 0 -> if (needed == 1) "נשאר פריט אחד לקנות. מה קנית?" else "נשארו $needed פריטים לקנות. מה קנית?"
                needed == 0 -> "הרשימה ריקה. מה להוסיף?"
                needed == 1 -> "ברשימה פריט אחד. מה להוסיף?"
                else -> "ברשימה $needed פריטים. מה להוסיף?"
            }
            Topic.HELLO -> "היי! $next"
            Topic.PRAISE -> "תודה! $next"
            Topic.SORRY -> "סליחה. אפשר לנסות שוב במילים פשוטות, למשל: תוסיף חלב, קניתי לחם, או מה ברשימה."
            Topic.AI -> "אני עוזר שנבנה בשביל רשימת הקניות שלכם. אני מבין פקודות על הרשימה ועונה מיד. $next"
            Topic.TIME -> "השעה ${now.hour}:${now.minute.toString().padStart(2, '0')}. $next"
            Topic.DATE -> "היום ${day(now.dayOfWeek)}, ${now.dayOfMonth} ב${month(now.monthValue)}. $next"
            Topic.JOKE -> jokes[jokeAt++ % jokes.size]
        }
    }

    private fun day(d: DayOfWeek) = when (d) {
        DayOfWeek.SUNDAY -> "יום ראשון"
        DayOfWeek.MONDAY -> "יום שני"
        DayOfWeek.TUESDAY -> "יום שלישי"
        DayOfWeek.WEDNESDAY -> "יום רביעי"
        DayOfWeek.THURSDAY -> "יום חמישי"
        DayOfWeek.FRIDAY -> "יום שישי"
        DayOfWeek.SATURDAY -> "שבת"
    }

    private fun month(m: Int) = listOf(
        "ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר",
    )[m - 1]

    /** Longer sentences are about something else, even with one of the [within] words in them. */
    private const val MAX_WORDS = 7
}
