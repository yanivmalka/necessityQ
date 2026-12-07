package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoAdsTest {
    @Test fun `plans read in Hebrew, monthly first`() {
        val monthly = NoAds.Plan(NoAds.MONTHLY, "₪7.90", "P1M", freeTrial = "P1W")
        val yearly = NoAds.Plan(NoAds.YEARLY, "₪59.90", "P1Y")
        val lifetime = NoAds.Plan(NoAds.LIFETIME, "₪149.90", null)
        assertEquals("₪7.90 לחודש", monthly.label)
        assertEquals("שבוע ניסיון חינם", monthly.trialLabel)
        assertEquals("₪59.90 לשנה", yearly.label)
        assertNull(yearly.trialLabel)
        assertEquals("₪149.90, פעם אחת (כל עוד השירות פועל)", lifetime.label)
        assertEquals("ל-3 חודשים", NoAds.per("P3M"))
        assertEquals("שבועיים", NoAds.span("P2W"))
        assertEquals(listOf(monthly, yearly, lifetime), NoAds.ordered(listOf(lifetime, yearly, monthly)))
    }
}
