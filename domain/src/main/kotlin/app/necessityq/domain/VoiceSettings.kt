package app.necessityq.domain

/**
 * A setting the voice assistant may turn on or off ("תכבה את המבצעים", "תפעיל מצב מדויק"). [key] is what the app and
 * the model call it; [label] is how it is said back; [words] are other ways to say it; [about] is what it does, said
 * when asked ("מה זה מצב מדויק?"). Only on / off settings of the app on this phone and its features: nothing about the
 * account, the household's members or permissions.
 */
data class VoiceSetting(val key: String, val label: String, val words: List<String> = emptyList(), val about: String = "")

object VoiceSettings {
    const val BRIGHT = "BRIGHT"
    const val PRECISE = "PRECISE"
    const val CHATTY = "CHATTY"
    const val TWO_FINGERS = "TWO_FINGERS"
    const val CHAT_SOUND = "CHAT_SOUND"
    const val LOUD_MENTIONS = "LOUD_MENTIONS"
    const val AUTO_CHECK_UPDATES = "AUTO_CHECK_UPDATES"
    const val AUTO_INSTALL_UPDATES = "AUTO_INSTALL_UPDATES"
    const val SHOW_TOTAL = "SHOW_TOTAL"
    const val SHOW_FAVORITE = "SHOW_FAVORITE"
    const val CHILLED_LAST = "CHILLED_LAST"
    const val VOICE_CHAT = "VOICE_CHAT"

    /** The key of a [Feature]'s setting. */
    fun keyOf(feature: Feature) = "FEATURE_${feature.name}"

    /** The [Feature] a key turns on or off, or null for a setting that is not a feature. */
    fun featureOf(key: String): Feature? = Feature.entries.firstOrNull { keyOf(it) == key }

    private val featureWords = mapOf(
        Feature.MENU_TAB to listOf("תפריט", "לשונית תפריט", "לשונית התפריט"),
        Feature.PRICES_TAB to listOf("לשונית מחירים", "לשונית המחירים"),
        Feature.CHAT to listOf("צאט פוד", "צאט", "הצאט"),
        Feature.RUNNING_LOW to listOf("כנראה נגמר בקרוב", "נגמר בקרוב"),
        Feature.FREQUENT to listOf("קונים בדרך כלל"),
        Feature.TRIP_PLAN to listOf("איפה הכי משתלם לקנות", "איפה הכי משתלם", "תכנון קנייה"),
        Feature.PRICES to listOf("מחירים", "המחירים", "מחירים על האריחים"),
        Feature.PROMOS to listOf("מבצעים", "המבצעים"),
        Feature.BRANCH_COMPARE to listOf("השוואה בין הסופרים", "השוואת סופרים"),
        Feature.RECIPES_ON_LIST to listOf("מתכונים ברשימה"),
        Feature.TILE_EXTRAS to listOf("ידית גרירה", "סטטיסטיקה"),
    )

    private val device = listOf(
        VoiceSetting(BRIGHT, "תצוגה בהירה במיוחד", listOf("תצוגה בהירה", "מצב בהיר"),
            "צבעים בהירים וחזקים יותר, כדי לראות את הרשימה טוב גם בשמש או בסופר מואר."),
        VoiceSetting(PRECISE, "מצב מדויק", listOf("מצב מדוייק", "המצב המדויק"),
            "לפני שאני מוסיף מוצר, אני שואל איזה סוג, איזו חברה וכמה, כדי שהרשימה תהיה מדויקת."),
        VoiceSetting(CHATTY, "סגנון שיחתי", listOf(
            "דיבור שיחתי", "סגנון דיבור שיחתי", "הסגנון השיחתי", "תשובות מפורטות", "התשובות המפורטות", "תשובות ארוכות", "התשובות הארוכות", "שיחתי",
        ),
            "אני עונה במשפטים מלאים וחמים, עם קצת הסבר ושאלת המשך כשמתאים. כשהוא כבוי, אני עונה בקצרה ולעניין."),
        VoiceSetting(TWO_FINGERS, "פתיחת העוזר בשתי אצבעות", listOf("נקישה כפולה", "שתי אצבעות"),
            "נקישה כפולה בשתי אצבעות, מכל מסך באפליקציה, פותחת אותי."),
        VoiceSetting(CHAT_SOUND, "צליל להודעות", listOf("צליל הודעות", "צלצול להודעות"),
            "צליל קצר כשמגיעה הודעה חדשה בצ'אט פוד."),
        VoiceSetting(LOUD_MENTIONS, "תיוג נשמע גם על שקט", listOf("תיוג בקול"),
            "כשמתייגים אותך בצ'אט פוד, הצליל נשמע גם כשהטלפון על שקט."),
        VoiceSetting(AUTO_CHECK_UPDATES, "בדיקת עדכונים אוטומטית", listOf("בדיקת עדכונים"),
            "האפליקציה בודקת בעצמה אם יש גרסה חדשה, ומציעה לעדכן."),
        VoiceSetting(AUTO_INSTALL_UPDATES, "התקנת עדכונים אוטומטית", listOf("התקנת עדכונים", "עדכון אוטומטי"),
            "גרסה חדשה מורדת ומותקנת בלי לשאול קודם."),
        VoiceSetting(SHOW_TOTAL, "סכום משוער בתחתית הרשימה", listOf("סכום משוער", "הסכום המשוער"),
            "בתחתית הרשימה מופיע כמה בערך תעלה הקנייה, לפי המחירים בסופר."),
        VoiceSetting(SHOW_FAVORITE, "סימון מועדפים בהצעות", listOf("סימון מועדפים"),
            "בהצעות להוספה, מוצר שסימנתם כמועדף מקבל סימן."),
        VoiceSetting(CHILLED_LAST, "מוצרי קירור בסוף הרשימה", listOf("קירור בסוף", "מוצרי קירור והקפאה בסוף"),
            "בזמן קנייה, מוצרי המקרר והמקפיא מופיעים אחרונים, כדי לאסוף אותם בסוף ושיישארו קרים."),
        VoiceSetting(VOICE_CHAT, "השיחה בכתב בעוזר הקולי", listOf(
            "השיחה", "השיחה בכתב", "שיחה בכתב", "הצאט של העוזר", "צאט העוזר", "הצאט של העוזר הקולי", "השיחה של העוזר", "השיחה עם העוזר",
            "השיחה על המסך", "הכתוביות", "התמלול", "הכיתוב", "הטקסט של העוזר", "החלון של השיחה", "חלון השיחה",
        ), "כשהיא כבויה, על המסך מופיעה רק העגלה, בלי השיחה בכתב. השיחה עצמה ממשיכה להישמר, ואפשר להחזיר אותה בכל רגע."),
    )

    /** Every setting the assistant may change. */
    val all: List<VoiceSetting> = Feature.entries.map { f ->
        VoiceSetting(keyOf(f), f.label.replace("\"", ""), featureWords[f].orEmpty(), f.description)
    } + device

    fun byKey(key: String): VoiceSetting? = all.firstOrNull { it.key == key }

    private val onVerbs = listOf("תפעיל", "תפעילי", "הפעל", "הפעילי", "תדליק", "תדליקי", "הדלק", "תחזיר", "תחזירי", "תציג", "תציגי", "הצג")
    private val offVerbs = listOf("תכבה", "תכבי", "כבה", "כבי", "תסתיר", "תסתירי", "הסתר", "תעלים", "תעלימי", "תבטל", "תבטלי", "בטל")

    /** "תכבה את המבצעים": the setting and whether to turn it on; null when the sentence is not that, or unclear. */
    fun parse(sentence: String): Pair<VoiceSetting, Boolean>? {
        val words = HebrewText.matchKey(sentence).replace(Regex("[.,!?]"), " ").split(' ').filter { it.isNotBlank() }
        val verb = words.firstOrNull() ?: return null
        val on = when (verb) {
            in onVerbs -> true
            in offVerbs -> false
            else -> return null
        }
        var rest = words.drop(1)
        if (rest.firstOrNull() == "את") rest = rest.drop(1)
        val said = rest.joinToString(" ").removeSuffix(" בבקשה").trim()
        return find(said)?.let { it to on }
    }

    /** The setting [said] names: by its name or another way to say it, exactly, else the longest contained in it. */
    fun find(said: String): VoiceSetting? {
        val key = HebrewText.matchKey(said)
        if (key.isBlank()) return null
        val tries = listOf(key, key.removePrefix("ה"), key.removePrefix("ל")).distinct()
        fun names(s: VoiceSetting) = (listOf(s.label) + s.words).map(HebrewText::matchKey)
        all.firstOrNull { s -> names(s).any { it in tries } }?.let { return it }
        val contained = all.flatMap { s -> names(s).filter { n -> " $key ".contains(" $n ") }.map { it to s } }
        val longest = contained.maxOfOrNull { it.first.length } ?: return null
        val best = contained.filter { it.first.length == longest }.map { it.second }.distinct()
        return best.singleOrNull()
    }

    /** What was asked about the settings: what one does, whether it is on, or which there are. */
    sealed interface Question {
        /** "מה זה מצב מדויק?", "תסביר לי על המבצעים". */
        data class About(val setting: VoiceSetting) : Question
        /** "המבצעים מופעלים?", "האם מצב מדויק דלוק?". */
        data class IsOn(val setting: VoiceSetting) : Question
        /** "אילו הגדרות יש?", "תסביר לי על ההגדרות"; [on]: only those on (true), only those off (false), or all. */
        data class Which(val on: Boolean?) : Question
    }

    /** Openings that ask what a setting is or does ("מה זה", "תסביר לי על"), longest first. */
    private val aboutOpenings: List<List<String>> = listOf(
        "מה זה אומר", "מה זה", "מה זאת", "מה עושה", "מה עושים עם", "מה זה עושה", "מה המשמעות של", "מה הכוונה ב",
        "תסביר לי מה זה", "תסבירי לי מה זה", "תסביר מה זה", "תסבירי מה זה", "תסביר לי על", "תסבירי לי על", "תסביר על", "תסבירי על",
        "תסביר לי", "תסבירי לי", "תסביר את", "תסבירי את", "תסביר", "תסבירי", "הסבר על", "הסבר", "תספר לי על", "תספרי לי על",
        "ספר לי על", "ספרי לי על", "למה משמש", "למה משמשת", "בשביל מה", "מה התפקיד של",
    ).map { o -> o.split(' ').map(HebrewText::matchKey) }.sortedByDescending { it.size }

    /** Words that ask whether a setting is on, at its end ("מופעל?"). */
    private val stateWords: Set<String> = listOf(
        "מופעל", "מופעלת", "מופעלים", "מופעלות", "דלוק", "דלוקה", "דלוקים", "פועל", "פועלת", "פועלים", "פעיל", "פעילה", "פעילים",
        "כבוי", "כבויה", "כבויים", "כבויות", "מכובה", "מכובים", "דולק", "דולקת",
    ).map(HebrewText::matchKey).toSet()

    /** Words around the setting's name that are not part of it ("ההגדרה של", "בבקשה"). */
    private val questionFillers: Set<String> = listOf(
        "לי", "את", "על", "של", "ההגדרה", "הגדרה", "הגדרת", "האפשרות", "אפשרות", "בבקשה", "בהגדרות", "עכשיו", "כרגע", "האם", "יש",
    ).map(HebrewText::matchKey).toSet()

    /** Whole questions about the settings in general. */
    private val whichQuestions: Map<String, Boolean?> = buildMap {
        for (w in listOf(
            "אילו הגדרות יש", "איזה הגדרות יש", "מה ההגדרות", "מה ההגדרות שיש", "מה יש בהגדרות", "אילו הגדרות אפשר לשנות", "איזה הגדרות אפשר לשנות",
            "מה אפשר להדליק", "מה אפשר לכבות", "מה אפשר להדליק ולכבות", "מה אפשר לשנות בהגדרות", "תסביר לי על ההגדרות", "תסבירי לי על ההגדרות",
            "תסביר את ההגדרות", "תסבירי את ההגדרות", "תסביר לי את ההגדרות", "תסבירי לי את ההגדרות", "עזרה בהגדרות", "עזרה עם ההגדרות",
            "אילו הגדרות אתה יכול לשנות", "אילו הגדרות את יכולה לשנות", "מה אתה יכול לשנות בהגדרות", "מה את יכולה לשנות בהגדרות",
            "תקריא את ההגדרות", "תקריאי את ההגדרות", "הגדרות", "ההגדרות",
        )) put(HebrewText.matchKey(w), null)
        for (w in listOf(
            "אילו הגדרות מופעלות", "איזה הגדרות מופעלות", "מה מופעל", "מה דלוק", "מה פועל", "אילו הגדרות דלוקות", "מה מופעל עכשיו",
            "מה מופעל בהגדרות", "מה דלוק בהגדרות", "אילו הגדרות פעילות",
        )) put(HebrewText.matchKey(w), true)
        for (w in listOf(
            "אילו הגדרות כבויות", "איזה הגדרות כבויות", "מה כבוי", "מה מכובה", "מה כבוי בהגדרות", "מה כבוי עכשיו", "אילו הגדרות לא פעילות",
        )) put(HebrewText.matchKey(w), false)
    }

    /** The question about the settings in [sentence], or null when it asks nothing about them. */
    fun question(sentence: String): Question? {
        val words = HebrewText.matchKey(sentence).replace(Regex("[.,!?]"), " ").split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        // a value of null asks about all the settings: looked up by key, not by value
        for (w in listOf(words, words.filterNot { it == "בבקשה" })) {
            val key = w.joinToString(" ")
            if (whichQuestions.containsKey(key)) return Question.Which(whichQuestions[key])
        }
        // "מה זה מצב מדויק", "תסביר לי על המבצעים"
        aboutOpenings.firstOrNull { o -> words.size > o.size && words.take(o.size) == o }?.let { o ->
            val said = words.drop(o.size).filterNot { it in questionFillers }.joinToString(" ")
            find(said)?.let { return Question.About(it) }
        }
        // "המבצעים מופעלים?", "האם מצב מדויק דלוק", "מצב מדויק פועל עכשיו?"
        val stateAt = words.indexOfLast { it in stateWords }
        if (stateAt > 0) {
            val said = words.take(stateAt).filterNot { it in questionFillers }.joinToString(" ")
            find(said)?.let { return Question.IsOn(it) }
        }
        return null
    }
}
