package app.necessityq.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreezeReportTest {
    private fun frame(cls: String, method: String, line: Int) = StackTraceElement(cls, method, "${cls.substringAfterLast('.')}.kt", line)

    private val looper = frame("android.os.Looper", "loop", 1)
    private val compose = frame("androidx.compose.runtime.Recomposer", "runRecomposeAndApplyChanges", 2)
    private val settings = frame("app.necessityq.ui.SettingsScreensKt", "SettingsScreen", 300)
    private val features = frame("app.necessityq.ui.SettingsScreensKt", "FeatureSettings", 510)
    private val list = frame("app.necessityq.ui.ListScreenKt", "ListScreen", 296)

    private fun stack(vararg top: StackTraceElement) = arrayOf(*top, compose, looper)

    @Test
    fun theAppFrameSeenMostComesFirst_deepestFirstAmongEquals() {
        val samples = listOf(stack(features, settings), stack(features, settings), stack(list))
        val hot = FreezeReport.hotFrames(samples)
        // FeatureSettings and SettingsScreen are both on 2 of 3: the deeper call (FeatureSettings) is the precise place
        assertEquals(listOf(features.toString() to 2, settings.toString() to 2, list.toString() to 1), hot)
    }

    @Test
    fun withoutAppFrames_theLooperBaseIsLeftOut() {
        val hot = FreezeReport.hotFrames(listOf(stack(), stack()))
        assertEquals(listOf(compose.toString() to 2), hot)
    }

    @Test
    fun theRepresentativeStackHasTheMostCommonTopFrame() {
        val samples = listOf(stack(list), stack(features, settings), stack(features, settings))
        assertEquals(features, FreezeReport.representative(samples).first())
    }

    @Test
    fun theTextSaysHowLongWhereAndOnWhichScreen() {
        val text = FreezeReport.text(1240, listOf(stack(features, settings)), listOf("LIST" to 4000L, "SETTINGS" to 90L), "0.8.18 (285)", ended = true)
        assertTrue(text, text.startsWith("תקיעה של 1240ms"))
        assertTrue(text, "SETTINGS (90ms לפני)" in text)
        assertTrue(text, "1/1  ${features}" in text)
        assertTrue(text, "at $features" in text)
    }

    @Test
    fun aFreezeTheAppWasClosedInIsSaidSo() {
        val text = FreezeReport.text(5000, emptyList(), emptyList(), "0.8.18 (285)", ended = false)
        assertTrue(text, "נסגרה" in text)
    }

    private val poll = frame("android.os.MessageQueue", "nativePollOnce", 0)

    @Test
    fun aMainThreadIdleOnMostSamplesIsNotTheAppsFreeze() {
        // the report of 0.8.25: 8 of 9 samples in nativePollOnce, 1 in the app's code
        val idle = List(8) { stack(poll) } + listOf(stack(list))
        assertTrue(FreezeReport.mostlyIdle(idle))
        assertTrue(FreezeReport.text(593, idle, emptyList(), "0.8.25 (292)", ended = true).contains("פנוי ב-8/9"))
        val busy = List(2) { stack(poll) } + List(7) { stack(list) }
        assertFalse(FreezeReport.mostlyIdle(busy))
        assertFalse(FreezeReport.mostlyIdle(emptyList()))
    }
}
