package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StoreFencesTest {
    private fun branch(id: String, lat: Double?, lon: Double?, approximate: Boolean = false) =
        PriceBranch(id, "c", "רשת", id, "סניף $id", "", "", lat, lon, approximate)

    @Test fun `followed branches first, then the nearest exact ones, within reach and the limit`() {
        val here = 31.78 to 35.21
        val branches = listOf(
            branch("far", 32.80, 35.00), // ~110 km
            branch("near2", 31.79, 35.21),
            branch("near1", 31.781, 35.211),
            branch("city", 31.78, 35.21, approximate = true),
            branch("nocoords", null, null),
            branch("mine", 32.08, 34.78), // followed, far away: still watched
        )
        val fences = StoreFences.choose(branches, setOf("mine"), here.first, here.second)
        assertEquals(listOf("mine", "near1", "near2"), fences.map { it.branchId })
        assertEquals(listOf("mine", "near1"), StoreFences.choose(branches, setOf("mine"), here.first, here.second, max = 2).map { it.branchId })
        // without a position only the followed ones
        assertEquals(listOf("mine"), StoreFences.choose(branches, setOf("mine"), null, null).map { it.branchId })
    }
}
