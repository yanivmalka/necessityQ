package app.necessityq.platform

/**
 * The text of a freeze report, from stack traces of the main thread sampled while it did not answer (see
 * [FreezeWatchdog]). Pure: no Android, so it is tested on the JVM.
 */
object FreezeReport {
    private const val APP_PACKAGE = "app.necessityq."
    private const val HOT_FRAMES = 12
    private const val STACK_FRAMES = 45

    /** Frames that are on every main-thread stack and say nothing about the freeze. */
    private val BASE = listOf("android.os.Looper", "android.app.ActivityThread", "com.android.internal.os.", "java.lang.reflect.Method")

    /**
     * [durationMs]: how long the main thread did not answer. [ended]: it answered again (false: the app was closed
     * while it was stuck). [screens]: the last screens opened, oldest first, as (name, ms before the freeze).
     */
    fun text(
        durationMs: Long,
        samples: List<Array<StackTraceElement>>,
        screens: List<Pair<String, Long>>,
        version: String,
        ended: Boolean,
    ): String = buildString {
        appendLine(if (ended) "תקיעה של ${durationMs}ms" else "תקיעה של ${durationMs}ms לפחות, והאפליקציה נסגרה בזמן שהייתה תקועה")
        appendLine("גרסה: $version")
        if (screens.isNotEmpty()) {
            appendLine("מסכים אחרונים: " + screens.joinToString(" ← ") { (name, ago) -> "$name (${ago}ms לפני)" })
        }
        appendLine("דגימות: ${samples.size}")
        if (samples.isEmpty()) return@buildString
        appendLine()
        appendLine("איפה עבר הזמן (בכמה דגימות מופיע):")
        hotFrames(samples).forEach { (frame, count) -> appendLine("  $count/${samples.size}  $frame") }
        appendLine()
        appendLine("המחסנית הנפוצה ביותר:")
        representative(samples).take(STACK_FRAMES).forEach { appendLine("  at $it") }
    }.trimEnd()

    /**
     * The frames the main thread was in for most of the freeze: the app's own code first (deepest first among
     * equals, the most precise place); with no app frame on any sample, the rest, without the looper's base.
     */
    fun hotFrames(samples: List<Array<StackTraceElement>>): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        val depth = HashMap<String, Int>()
        samples.forEach { stack ->
            stack.map { it.toString() }.distinct().forEach { frame ->
                counts[frame] = (counts[frame] ?: 0) + 1
                depth[frame] = maxOf(depth[frame] ?: 0, stack.size - stack.indexOfFirst { it.toString() == frame })
            }
        }
        val app = counts.filterKeys { it.startsWith(APP_PACKAGE) }
        val pool = app.ifEmpty { counts.filterKeys { f -> BASE.none { f.startsWith(it) } } }
        return pool.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { depth[it.key] ?: 0 })
            .take(HOT_FRAMES)
            .map { it.key to it.value }
    }

    /** One stack that stands for the freeze: among those with the most common top frame, the middle one. */
    fun representative(samples: List<Array<StackTraceElement>>): List<StackTraceElement> {
        val withTop = samples.filter { it.isNotEmpty() }
        if (withTop.isEmpty()) return emptyList()
        val top = withTop.groupingBy { it.first().toString() }.eachCount().maxByOrNull { it.value }!!.key
        val same = withTop.filter { it.first().toString() == top }
        return same[same.size / 2].toList()
    }
}
