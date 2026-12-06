package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class VoiceChatLogTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun at(day: Int, hour: Int = 10, month: Int = 12) = ZonedDateTime.of(2026, month, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun keepsTheChatAsWritten() {
        val chat = listOf(VoiceChatEntry(true, "תוסיף \"חלב\" 3%", at(6)), VoiceChatEntry(false, "הוספתי חלב 3%. מה עוד?", at(6, 11)))
        assertEquals(chat, VoiceChatLog.decode(VoiceChatLog.encode(chat)))
    }

    @Test
    fun aBrokenFileIsAnEmptyChat() {
        assertTrue(VoiceChatLog.decode("not json").isEmpty())
        assertTrue(VoiceChatLog.decode(null).isEmpty())
    }

    @Test
    fun keepsOnlyTheNewest() {
        val chat = (1..VoiceChatLog.MAX + 10).map { VoiceChatEntry(it % 2 == 0, "$it", it.toLong()) }
        val kept = VoiceChatLog.decode(VoiceChatLog.encode(chat))
        assertEquals(VoiceChatLog.MAX, kept.size)
        assertEquals("11", kept.first().text)
    }

    @Test
    fun daysAreNamed() {
        val now = at(6, 23) // Sunday 6.12.2026
        assertEquals("היום", VoiceChatLog.dayLabel(at(6, 1), now, zone))
        assertEquals("אתמול", VoiceChatLog.dayLabel(at(5), now, zone))
        assertEquals("יום רביעי", VoiceChatLog.dayLabel(at(2), now, zone))
        assertEquals("20.11", VoiceChatLog.dayLabel(at(20, month = 11), now, zone))
        assertTrue(VoiceChatLog.newDay(null, at(6), zone))
        assertFalse(VoiceChatLog.newDay(at(6, 8), at(6, 22), zone))
        assertTrue(VoiceChatLog.newDay(at(5, 23), at(6, 1), zone))
    }
}
