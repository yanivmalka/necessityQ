package app.necessityq.domain

import java.time.LocalDate

/**
 * "מילוי השבוע" (ROADMAP 0.8): fills the empty meals of the coming days with the household's own recipes, weighing
 * three things. Tastes: the family's stars and flavour ([MealPlanner.rank]; a "בכלל לא" or a disliked food rules a
 * dish out). What is at home: a recipe whose ingredients are mostly in the house (the pantry, the staples, what was
 * bought in the last days) costs less shopping. Variety: a dish cooked or planned in the last week, or already picked
 * for this week, falls back. The picks are only offered; the household keeps the ones it wants.
 */
object WeekPlanner {
    data class Pick(val epochDay: Long, val slot: MealSlot, val dishId: String, val atHomeShare: Double, val liked: Boolean)

    private const val STOCK_WEIGHT = 6.0
    private const val REPEAT_PENALTY = 8.0
    private const val RECENT_DAYS = 7

    /**
     * Picks for the empty [slots] of [days] days from [fromEpochDay]. [have]: item ids the household has now (bought
     * lately, or marked at home); the pantry and the staples count by themselves. Kits are never picked.
     */
    fun fill(
        data: MealData,
        fromEpochDay: Long,
        days: Int,
        slots: List<MealSlot> = listOf(MealSlot.DINNER),
        have: Set<String> = emptySet(),
    ): List<Pick> {
        val ranked = MealPlanner.rank(data, emptySet()).filter { !it.first.isKit && it.first.ingredients.isNotEmpty() }
        if (ranked.isEmpty()) return emptyList()
        val stock = ranked.associate { (dish, _) -> dish.id to atHomeShare(data, dish, have) }
        // what was cooked or planned before the days being filled, by day
        val earlier = (fromEpochDay - RECENT_DAYS until fromEpochDay).flatMap { d -> MealPlanner.mealsOn(data, d).map { d to it.dishId } }
        val picks = mutableListOf<Pick>()
        for (day in fromEpochDay until fromEpochDay + days) {
            val planned = MealPlanner.mealsOn(data, day)
            for (slot in slots) {
                if (planned.any { it.slot == slot }) continue
                val recent = earlier.filter { it.first >= day - RECENT_DAYS }.map { it.second } +
                    (fromEpochDay until fromEpochDay + days).flatMap { d -> MealPlanner.mealsOn(data, d).map { it.dishId } } +
                    picks.map { it.dishId }
                val best = ranked.maxByOrNull { (dish, taste) ->
                    taste + STOCK_WEIGHT * stock.getValue(dish.id) - REPEAT_PENALTY * recent.count { it == dish.id }
                } ?: continue
                picks += Pick(day, slot, best.first.id, stock.getValue(best.first.id), liked = best.second > 0)
            }
        }
        return picks
    }

    /** The share of the dish's ingredients the household has. */
    fun atHomeShare(data: MealData, dish: Dish, have: Set<String>): Double {
        val ingredients = Recipes.scaled(dish, dish.plannedServings)
        if (ingredients.isEmpty()) return 0.0
        return ingredients.count { it.baseId in have || it.item.id in have || data.isAtHome(it) }.toDouble() / ingredients.size
    }

    /** Puts the [picks] into the plan, each for its date only (the repeating cycle is left as it is). */
    fun apply(data: MealData, picks: List<Pick>): MealData = picks.fold(data) { d, p ->
        MealPlanner.setMeal(d, p.epochDay, p.slot, p.dishId, emptySet(), null, onlyThisDate = true)
    }

    /** "אוהבים · 80% מהמרכיבים בבית". */
    fun reason(pick: Pick): String = listOfNotNull(
        if (pick.liked) "אוהבים" else null,
        if (pick.atHomeShare >= 0.05) "${(pick.atHomeShare * 100).toInt()}% מהמרכיבים בבית" else null,
    ).joinToString(" · ")

    /** Item ids bought in the last [days] days: taken as at home for the plan. */
    fun recentlyBought(purchases: List<Purchase>, today: LocalDate, days: Long = 5): Set<String> {
        val since = today.minusDays(days).toEpochDay() * 86_400_000L
        return purchases.filter { it.boughtAtMillis >= since }.map { it.itemId }.toSet()
    }
}
