package app.necessityq.domain

/** A circle around a supermarket: entering it and staying a moment means the household is shopping there. */
data class StoreFence(val branchId: String, val title: String, val latitude: Double, val longitude: Double, val radiusMeters: Float)

/**
 * Knowing a supermarket was entered while the app is closed (ROADMAP 0.8): the phone watches circles around
 * supermarkets (Android's geofences) and wakes the app when the household stays in one. Android watches at most 100
 * circles for an app, so the ones chosen are the followed branches and then the nearest others, all with exact
 * coordinates (a branch known only by its city centre is never a circle). The position of the phone stays on it.
 */
object StoreFences {
    /** Android allows 100; some room is left. */
    const val MAX = 90
    /** Branches farther than this from the phone are not watched (they are re-chosen when the app is opened there). */
    const val RADIUS_KM = 25.0
    /** The circle: a supermarket and its parking, not the street outside. */
    const val FENCE_METERS = 120f
    /** Staying this long inside counts as a visit (passing by in a car does not). */
    const val DWELL_MILLIS = 3 * 60_000

    fun choose(
        branches: List<PriceBranch>,
        followed: Collection<String>,
        latitude: Double?,
        longitude: Double?,
        max: Int = MAX,
    ): List<StoreFence> {
        val exact = branches.filter { !it.approximate && it.latitude != null && it.longitude != null }
        fun distance(b: PriceBranch): Double? =
            if (latitude == null || longitude == null) null else Stores.distanceMeters(latitude, longitude, b.latitude!!, b.longitude!!)
        val mine = exact.filter { it.id in followed }
        val near = if (latitude == null || longitude == null) emptyList() else exact.asSequence()
            .filter { it.id !in followed }
            .map { it to distance(it)!! }
            .filter { it.second <= RADIUS_KM * 1000 }
            .sortedBy { it.second }
            .map { it.first }
            .toList()
        return (mine + near).distinctBy { it.id }.take(max)
            .map { StoreFence(it.id, it.title, it.latitude!!, it.longitude!!, FENCE_METERS) }
    }

    /** Told once a day per supermarket: the key of a visit. */
    fun visitKey(branchId: String, epochDay: Long): String = "$branchId@$epochDay"
}
