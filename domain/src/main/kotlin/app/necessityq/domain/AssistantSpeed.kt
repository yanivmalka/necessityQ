package app.necessityq.domain

/**
 * How fast the voice assistant speaks: a rate for the phone's text-to-speech (1 = the voice's normal pace). Set by
 * the app itself, so the phone's own default (which on some phones is fast) does not decide it. One button steps
 * through them.
 */
enum class AssistantSpeed(val rate: Float, val label: String) {
    SLOW(0.7f, "איטי"),
    CALM(0.85f, "רגוע"),
    NORMAL(1.0f, "רגיל"),
    FAST(1.25f, "מהיר"),
    ;

    /** The next speed, back to the slowest after the fastest. */
    fun next(): AssistantSpeed = entries[(ordinal + 1) % entries.size]

    /** One step slower ("תדבר לאט יותר"); the slowest stays. */
    fun slower(): AssistantSpeed = entries[(ordinal - 1).coerceAtLeast(0)]

    /** One step faster ("תדבר מהר יותר"); the fastest stays. */
    fun faster(): AssistantSpeed = entries[(ordinal + 1).coerceAtMost(entries.size - 1)]

    companion object {
        /** A calm pace: answers are short sentences heard while doing something else. */
        val DEFAULT = CALM

        /** The speed saved as [rate]; the default when it is none of them. */
        fun of(rate: Float): AssistantSpeed = entries.firstOrNull { kotlin.math.abs(it.rate - rate) < 0.01f } ?: DEFAULT
    }
}
