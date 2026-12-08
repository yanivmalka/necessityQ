package app.necessityq.domain

/**
 * A setting the voice assistant may turn on or off ("תכבה את המבצעים", "תפעיל מצב מדויק"). [key] is what the app and
 * the model call it; [label] is how it is said back; [words] are other ways to say it. Only on / off settings of the
 * app on this phone and its features: nothing about the account, the household's members or permissions.
 */
data class VoiceSetting(val key: String, val label: String, val words: List<String> = emptyList())

object VoiceSettings {
    const val BRIGHT = "BRIGHT"
    const val PRECISE = "PRECISE"
    const val TWO_FINGERS = "TWO_FINGERS"
    const val CHAT_SOUND = "CHAT_SOUND"
    const val LOUD_MENTIONS = "LOUD_MENTIONS"
    const val AUTO_CHECK_UPDATES = "AUTO_CHECK_UPDATES"
    const val AUTO_INSTALL_UPDATES = "AUTO_INSTALL_UPDATES"
    const val SHOW_TOTAL = "SHOW_TOTAL"
    const val SHOW_FAVORITE = "SHOW_FAVORITE"
    const val CHILLED_LAST = "CHILLED_LAST"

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
        VoiceSetting(BRIGHT, "תצוגה בהירה במיוחד", listOf("תצוגה בהירה", "מצב בהיר")),
        VoiceSetting(PRECISE, "מצב מדויק", listOf("מצב מדוייק", "המצב המדויק")),
        VoiceSetting(TWO_FINGERS, "פתיחת העוזר בשתי אצבעות", listOf("נקישה כפולה", "שתי אצבעות")),
        VoiceSetting(CHAT_SOUND, "צליל להודעות", listOf("צליל הודעות", "צלצול להודעות")),
        VoiceSetting(LOUD_MENTIONS, "תיוג נשמע גם על שקט", listOf("תיוג בקול")),
        VoiceSetting(AUTO_CHECK_UPDATES, "בדיקת עדכונים אוטומטית", listOf("בדיקת עדכונים")),
        VoiceSetting(AUTO_INSTALL_UPDATES, "התקנת עדכונים אוטומטית", listOf("התקנת עדכונים", "עדכון אוטומטי")),
        VoiceSetting(SHOW_TOTAL, "סכום משוער בתחתית הרשימה", listOf("סכום משוער", "הסכום המשוער")),
        VoiceSetting(SHOW_FAVORITE, "סימון מועדפים בהצעות", listOf("סימון מועדפים")),
        VoiceSetting(CHILLED_LAST, "מוצרי קירור בסוף הרשימה", listOf("קירור בסוף", "מוצרי קירור והקפאה בסוף")),
    )

    /** Every setting the assistant may change. */
    val all: List<VoiceSetting> = Feature.entries.map { f ->
        VoiceSetting(keyOf(f), f.label.replace("\"", ""), featureWords[f].orEmpty())
    } + device

    fun byKey(key: String): VoiceSetting? = all.firstOrNull { it.key == key }

    private val onVerbs = listOf("תפעיל", "תפעילי", "הפעל", "הפעילי", "תדליק", "תדליקי", "הדלק", "תחזיר", "תחזירי")
    private val offVerbs = listOf("תכבה", "תכבי", "כבה", "כבי", "תסתיר", "תסתירי", "הסתר")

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
}
