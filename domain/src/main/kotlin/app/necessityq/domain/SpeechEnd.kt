package app.necessityq.domain

/**
 * When a spoken sentence is over, decided by the app and not left to the phone's speech recognition alone: on some
 * phones, with a little noise in the room, the recognition never decides by itself, and the household has to tap
 * "done" after every sentence. Here the sentence ends once words were heard and then no new word came for a short
 * quiet ([quietMs]); longer when the words so far end in a joining word ("חלב ו...", "וגם", "עם"), since more is
 * coming. A sentence never runs past [longestMs], and listening with no word at all ends after [noWordMs], so the
 * assistant never hangs on a microphone that hears only noise.
 *
 * Times are in milliseconds, from any clock that only moves forward.
 */
class SpeechEnd(
    private val quietMs: Long = QUIET_MS,
    private val joiningQuietMs: Long = JOINING_QUIET_MS,
    private val longestMs: Long = LONGEST_MS,
    private val noWordMs: Long = NO_WORD_MS,
) {
    enum class Decision {
        /** Go on listening. */
        LISTEN,
        /** The sentence is over: what was heard is the answer. */
        END,
        /** Nothing was said: stop, and listen afresh. */
        NOTHING,
    }

    private var startedAt = 0L
    private var lastChange = 0L
    private var words = ""

    /** The words heard so far, as the recognition last wrote them. */
    val heard: String get() = words

    fun start(now: Long) {
        startedAt = now
        lastChange = now
        words = ""
    }

    /** The recognition's words so far ([text]); only a change counts as speech going on. */
    fun partial(text: String, now: Long) {
        val t = text.trim()
        if (t.isEmpty() || t == words) return
        words = t
        lastChange = now
    }

    /** Sound was heard (the recognition's own "speech began"): a word is probably coming, so the quiet restarts. */
    fun sound(now: Long) {
        if (words.isNotEmpty()) lastChange = maxOf(lastChange, now - quietMs / 2)
    }

    fun decide(now: Long): Decision {
        if (words.isEmpty()) return if (now - startedAt >= noWordMs) Decision.NOTHING else Decision.LISTEN
        if (now - startedAt >= longestMs) return Decision.END
        val quiet = if (endsJoined(words)) joiningQuietMs else quietMs
        return if (now - lastChange >= quiet) Decision.END else Decision.LISTEN
    }

    companion object {
        const val QUIET_MS = 1_400L
        const val JOINING_QUIET_MS = 2_600L
        const val LONGEST_MS = 25_000L
        const val NO_WORD_MS = 9_000L

        private val joining: Set<String> = listOf(
            "ו", "וגם", "גם", "עם", "של", "את", "ועוד", "או", "בלי", "קצת", "כמה", "תוסיף", "תוסיפי", "צריך", "צריכים",
        ).map(HebrewText::matchKey).toSet()

        /** True when [text] ends in a word that joins it to more ("חלב וגם", "שני", "תוסיף"): more is coming. */
        fun endsJoined(text: String): Boolean {
            val last = text.trim().split(' ').lastOrNull { it.isNotBlank() } ?: return false
            val key = HebrewText.matchKey(last.trimEnd(',', '.'))
            return key in joining || QuickEntryParser.wordNumbers.containsKey(key) || last.endsWith(",")
        }
    }
}
