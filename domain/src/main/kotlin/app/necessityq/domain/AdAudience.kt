package app.necessityq.domain

import java.time.LocalDate

/**
 * How ads are requested for a household (ROADMAP 0.6, "פרופילי בני משפחה כוללים גיל"). The app is for the adults who
 * shop, but family profiles can say that children live at home. Then, decided: the ads are not personalized (no ad
 * profile is built from the phone), and their content is limited to what suits a family ([MaxRating.PG]). The ages
 * themselves never reach the ads network; only these two settings do.
 */
data class AdAudience(val nonPersonalized: Boolean, val maxRating: MaxRating) {
    /** The ad content ratings of Google's ads SDK. */
    enum class MaxRating { G, PG, T, MA }

    companion object {
        /** Under this age a member counts as a child. */
        const val ADULT_YEARS = 18

        val ADULTS = AdAudience(nonPersonalized = false, maxRating = MaxRating.T)
        val WITH_CHILDREN = AdAudience(nonPersonalized = true, maxRating = MaxRating.PG)

        /** From the family profiles: a member younger than [ADULT_YEARS] (by birth year) makes it [WITH_CHILDREN]. */
        fun of(members: List<FamilyMember>, today: LocalDate): AdAudience =
            if (members.any { m -> m.ageMonths(today)?.let { it < ADULT_YEARS * 12 } == true }) WITH_CHILDREN else ADULTS
    }
}
