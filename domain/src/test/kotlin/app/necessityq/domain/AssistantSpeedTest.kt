package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantSpeedTest {
    @Test
    fun `the default is slower than the voice's normal pace, and the button goes round`() {
        assertTrue(AssistantSpeed.DEFAULT.rate < 1f)
        assertEquals(AssistantSpeed.NORMAL, AssistantSpeed.CALM.next())
        assertEquals(AssistantSpeed.SLOW, AssistantSpeed.FAST.next())
        assertEquals(AssistantSpeed.FAST, AssistantSpeed.of(1.25f))
        // nothing saved yet, or a rate from elsewhere
        assertEquals(AssistantSpeed.DEFAULT, AssistantSpeed.of(2f))
    }
}
