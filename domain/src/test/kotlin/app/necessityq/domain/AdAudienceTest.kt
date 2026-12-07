package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class AdAudienceTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test fun `children in the family make the ads not personalized and family-safe`() {
        val adults = listOf(FamilyMember("a", "אבא", birthYear = 1982), FamilyMember("b", "אמא", birthYear = 1985))
        assertEquals(AdAudience.ADULTS, AdAudience.of(adults, today))
        assertEquals(AdAudience.ADULTS, AdAudience.of(adults + FamilyMember("c", "בלי גיל"), today))
        val withChild = adults + FamilyMember("d", "נועה", birthYear = 2015)
        assertEquals(AdAudience.WITH_CHILDREN, AdAudience.of(withChild, today))
        // seventeen and a half is still a child; eighteen is not
        assertEquals(AdAudience.WITH_CHILDREN, AdAudience.of(listOf(FamilyMember("e", "x", birthYear = 2009, birthMonth = 3)), today))
        assertEquals(AdAudience.ADULTS, AdAudience.of(listOf(FamilyMember("f", "y", birthYear = 2008, birthMonth = 12)), today))
    }
}
