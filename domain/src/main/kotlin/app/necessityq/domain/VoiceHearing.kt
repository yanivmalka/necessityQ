package app.necessityq.domain

/**
 * What the phone's speech recognition heard, made more exact with what the household is likely to say.
 *
 *  - [best]: the recognition gives a few guesses of one sentence ("שעות ירוקה", "שעועית ירוקה"); the guess whose
 *    items are known products wins. The recognition's own first guess wins every tie.
 *  - [hints]: words to tell the recognition to expect (Android 13 and up): the household's items first, then the
 *    catalogue's names.
 */
object VoiceHearing {
    /** How many guesses to ask the recognition for. */
    const val GUESSES = 5

    /** At most this many hints: the household's own first. */
    const val MAX_HINTS = 300

    /** The guess to act on, or null when every guess is blank. [known]: the household's items and the list's names. */
    fun best(guesses: List<String>, known: Collection<ItemIdentity>): String? {
        val options = guesses.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (options.size <= 1) return options.firstOrNull()
        val scores = options.map { score(it, known) }
        val top = scores.max()
        return options[scores.indexOf(top)]
    }

    /**
     * How well a guess reads: each item named that is a known product counts 2, each that is not costs 1; a sentence
     * that is a command without items ("מה ברשימה", "תבטל") counts 1, one that is not understood 0.
     */
    internal fun score(sentence: String, known: Collection<ItemIdentity>): Int {
        val command = VoiceCommands.parse(VoiceCommands.lastSaid(sentence)) ?: return 0
        val names = VoiceCommands.namesOf(command)
        if (names.isEmpty()) return 1
        return names.sumOf { if (QuickAddIntent.needsReading(it, known)) -1 else 2 }
    }

    /** The words to expect: names on the list and bought before, then the catalogue's; each once, at most [MAX_HINTS]. */
    fun hints(householdNames: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return (householdNames + Catalog.items.flatMap { it.allNames })
            .map { HebrewText.clean(it) }
            .filter { it.isNotBlank() && seen.add(HebrewText.matchKey(it)) }
            .take(MAX_HINTS)
    }
}
