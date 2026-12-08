package app.necessityq.platform

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Finds freezes: the main thread (which draws the screen and handles every touch) not answering for
 * [THRESHOLD_MS] or more while the app is on screen. As [CrashReport] does for a crash, it keeps a report to show and
 * copy, and sends it to Crashlytics (as a non-fatal issue).
 *
 * How: the main thread notes the time every [BEAT_MS]. A thread of its own checks that note; when it is late, it
 * samples the main thread's stack every [SAMPLE_MS] until it answers again. The frames seen on most samples are where
 * the time went ([FreezeReport]). While still stuck, the report is kept in a file too: if the system closes the app
 * then ("האפליקציה לא מגיבה"), the next launch shows it.
 *
 * A feature of its own, on by default; turned off in "אודות" ([setEnabled]).
 */
object FreezeWatchdog {
    const val THRESHOLD_MS = 500L
    private const val BEAT_MS = 50L
    private const val SAMPLE_MS = 50L
    private const val MAX_SAMPLES = 300
    private const val KEEP_REPORTS = 5
    private const val SCREENS = 4
    private const val PREFS = "freeze_watchdog"
    private const val KEY_ON = "on"
    private const val ONGOING = "freeze_ongoing.txt"
    private const val LOG = "freezes.txt"
    private const val SEPARATOR = "\n\n──────────\n\n"

    private val _report = MutableStateFlow<String?>(null)

    /** The freeze to show now (the latest one), until [dismiss]. */
    val report: StateFlow<String?> = _report

    @Volatile private var lastBeat = 0L
    @Volatile private var started = 0
    @Volatile private var enabled = true
    private val screens = ArrayDeque<Pair<String, Long>>()
    private var dir: File? = null
    private lateinit var version: String

    fun install(app: Application) {
        if (dir != null) return
        dir = app.filesDir
        version = runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            @Suppress("DEPRECATION")
            "${info.versionName} (${info.versionCode})"
        }.getOrDefault("?")
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

        // stuck when the system closed the app: shown on this launch
        runCatching {
            val ongoing = File(app.filesDir, ONGOING)
            if (ongoing.exists()) {
                val text = ongoing.readText()
                ongoing.delete()
                if (text.isNotBlank()) keep(text)
            }
        }

        val main = Handler(Looper.getMainLooper())
        val beat = object : Runnable {
            override fun run() {
                lastBeat = SystemClock.uptimeMillis()
                // only while on screen: in the background the main thread is left to sleep
                if (started > 0) main.postDelayed(this, BEAT_MS)
            }
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) {
                    main.removeCallbacks(beat)
                    beat.run()
                }
            }
            override fun onActivityStopped(activity: Activity) { started = maxOf(0, started - 1) }
            // a freeze on the first frame is the launch (or a rebuild, e.g. after rotation): named as such in the report
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                screen(if (savedInstanceState == null) "פתיחת האפליקציה" else "בנייה מחדש של המסך")
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        Thread(::watch, "freeze-watchdog").apply { isDaemon = true }.start()
    }

    fun isEnabled(): Boolean = enabled

    fun setEnabled(context: Context, on: Boolean) {
        enabled = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    /** A screen was opened (named in the report: what was on screen, and what was tapped just before). */
    fun screen(name: String) {
        synchronized(screens) {
            screens.addLast(name to SystemClock.uptimeMillis())
            while (screens.size > SCREENS) screens.removeFirst()
        }
    }

    fun dismiss() { _report.value = null }

    /** The last [KEEP_REPORTS] freezes, newest first; null if there were none. */
    fun recent(): String? = runCatching { dir?.let { File(it, LOG) }?.takeIf { it.exists() }?.readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Shows [recent] again (from "אודות"). */
    fun showRecent(): Boolean = recent()?.also { _report.value = it } != null

    private fun watch() {
        val mainThread = Looper.getMainLooper().thread
        var samples = ArrayList<Array<StackTraceElement>>()
        var stuckSince = 0L // the last beat before the freeze; 0 = not stuck
        var lastLoop = SystemClock.uptimeMillis()
        var lastWrite = 0L
        while (true) {
            runCatching { Thread.sleep(SAMPLE_MS) }
            val now = SystemClock.uptimeMillis()
            // this thread was held too (the whole app was paused by the system): that is not a freeze
            val paused = now - lastLoop > SAMPLE_MS * 4 + 200
            lastLoop = now
            val beat = lastBeat
            if (paused || !enabled || started <= 0 || beat == 0L) {
                if (stuckSince != 0L) deleteOngoing()
                stuckSince = 0L
                samples = ArrayList()
                continue
            }
            if (now - beat > BEAT_MS + SAMPLE_MS) {
                if (stuckSince == 0L) {
                    stuckSince = beat
                    samples = ArrayList()
                }
                if (samples.size < MAX_SAMPLES) runCatching { samples.add(mainThread.stackTrace) }
                if (now - stuckSince >= THRESHOLD_MS && now - lastWrite >= 500) {
                    lastWrite = now
                    runCatching { dir?.let { File(it, ONGOING).writeText(text(now - stuckSince, samples, stuckSince, ended = false)) } }
                }
            } else if (stuckSince != 0L) {
                val duration = beat - stuckSince - BEAT_MS
                if (duration >= THRESHOLD_MS) finish(duration, samples, stuckSince)
                deleteOngoing()
                stuckSince = 0L
                samples = ArrayList()
            }
        }
    }

    private fun text(duration: Long, samples: List<Array<StackTraceElement>>, since: Long, ended: Boolean): String {
        val shown = synchronized(screens) { screens.map { (name, at) -> name to maxOf(0L, since - at) } }
        return FreezeReport.text(duration, samples, shown, version, ended)
    }

    private fun finish(duration: Long, samples: List<Array<StackTraceElement>>, since: Long) {
        val text = text(duration, samples, since, ended = true)
        // the main thread idle on most samples: not the app's code; kept for "אודות", without a popup or Crashlytics
        if (FreezeReport.mostlyIdle(samples)) { keep(text, show = false); return }
        keep(text)
        // in Crashlytics: the stack the freeze was spent in, with the report as the message
        val where = synchronized(screens) { screens.lastOrNull()?.first } ?: "?"
        CrashReport.record(
            FreezeException("Main thread froze ${duration}ms on $where").apply {
                stackTrace = FreezeReport.representative(samples).toTypedArray()
            },
        )
    }

    /** Kept with the last ones, and shown now. */
    private fun keep(text: String, show: Boolean = true) {
        runCatching {
            dir?.let { d ->
                val log = File(d, LOG)
                val old = if (log.exists()) log.readText().split(SEPARATOR).filter { it.isNotBlank() } else emptyList()
                log.writeText((listOf(text) + old).take(KEEP_REPORTS).joinToString(SEPARATOR))
            }
        }
        if (show) _report.value = text
    }

    private fun deleteOngoing() {
        runCatching { dir?.let { File(it, ONGOING).delete() } }
    }
}

/** A freeze sent to Crashlytics: its stack is where the main thread was stuck, not where this was made. */
class FreezeException(message: String) : RuntimeException(message)
