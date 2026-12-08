package app.necessityq.domain

import app.necessityq.domain.SpeechEnd.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechEndTest {

    @Test
    fun `a sentence ends by itself after a short quiet, with no tap`() {
        val end = SpeechEnd()
        end.start(0)
        end.partial("שוקולד מריר", 800)
        end.partial("שוקולד מריר שוקולד חלב", 1_600)
        assertEquals(Decision.LISTEN, end.decide(2_500))
        // a pause between products, shorter than the quiet, does not end it
        end.partial("שוקולד מריר שוקולד חלב עגבניות", 2_700)
        assertEquals(Decision.LISTEN, end.decide(3_900))
        assertEquals(Decision.END, end.decide(2_700 + SpeechEnd.QUIET_MS))
        assertEquals("שוקולד מריר שוקולד חלב עגבניות", end.heard)
    }

    @Test
    fun `the same words again are not speech going on`() {
        val end = SpeechEnd()
        end.start(0)
        end.partial("חלב", 500)
        end.partial("חלב ", 1_500)
        assertEquals(Decision.END, end.decide(500 + SpeechEnd.QUIET_MS))
    }

    @Test
    fun `a joining word at the end waits longer, since more is coming`() {
        val end = SpeechEnd()
        end.start(0)
        end.partial("חלב וגם", 500)
        assertEquals(Decision.LISTEN, end.decide(500 + SpeechEnd.QUIET_MS))
        assertEquals(Decision.END, end.decide(500 + SpeechEnd.JOINING_QUIET_MS))
        assertTrue(SpeechEnd.endsJoined("תוסיף שני"))
        assertTrue(SpeechEnd.endsJoined("לחם,"))
        assertFalse(SpeechEnd.endsJoined("חלב לחם ביצים"))
    }

    @Test
    fun `listening that hears no word ends, and does not hang`() {
        val end = SpeechEnd()
        end.start(1_000)
        assertEquals(Decision.LISTEN, end.decide(5_000))
        assertEquals(Decision.NOTHING, end.decide(1_000 + SpeechEnd.NO_WORD_MS))
    }

    @Test
    fun `a sentence that never pauses still ends`() {
        val end = SpeechEnd()
        end.start(0)
        var t = 0L
        while (t < SpeechEnd.LONGEST_MS) {
            t += 500
            end.partial("מילה $t", t)
        }
        assertEquals(Decision.END, end.decide(t))
    }
}
