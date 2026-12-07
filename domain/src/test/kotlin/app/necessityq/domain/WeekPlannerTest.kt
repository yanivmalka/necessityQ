package app.necessityq.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeekPlannerTest {
    private val today = LocalDate.of(2026, 12, 6) // a Sunday
    private val day0 = today.toEpochDay()

    private val shakshuka = Dish("d1", "שקשוקה", listOf("8 ביצים", "6 עגבניות", "בצל"), flavor = Flavor.SALTY)
    private val pasta = Dish("d2", "פסטה", listOf("500 גרם פסטה", "רסק", "200 גרם גבינה צהובה"), flavor = Flavor.SALTY)
    private val mushrooms = Dish("d3", "פשטידת פטריות", listOf("פטריות", "4 ביצים", "שמנת"), flavor = Flavor.SALTY)
    private val kit = Dish("k", "ערכת ניקיון", listOf("סבון כלים"), kind = DishKind.KIT)

    private val dad = FamilyMember("m1", "אבא", birthYear = 1980, gender = Gender.MALE, dislikes = listOf("פטריות"))
    private val kid = FamilyMember("m2", "נועה", birthYear = 2018, gender = Gender.FEMALE)

    @Test fun `fills the empty dinners by taste and what is at home, without repeats, ruling out dislikes and kits`() {
        val data = MealData(
            members = listOf(dad, kid),
            dishes = listOf(shakshuka, pasta, mushrooms, kit),
            ratings = mapOf("m2" to mapOf("d2" to 5)),
        )
        val eggsAndTomatoes = setOf(ItemIdentity.fromText("ביצים").id, ItemIdentity.fromText("עגבניות").id)
        val picks = WeekPlanner.fill(data, day0, 3, have = eggsAndTomatoes)
        assertEquals(3, picks.size)
        assertTrue(picks.all { it.slot == MealSlot.DINNER })
        assertFalse(picks.any { it.dishId == "d3" || it.dishId == "k" })
        // the loved pasta and the shakshuka (its ingredients at home) on the first two days, not twice in a row
        assertEquals(setOf("d1", "d2"), picks.take(2).map { it.dishId }.toSet())
        assertTrue(picks.zipWithNext().none { (a, b) -> a.dishId == b.dishId })

        // a dinner already planned is left as it is
        val withMeal = MealPlanner.setMeal(data, day0, MealSlot.DINNER, "d1", emptySet(), null, onlyThisDate = true)
        val again = WeekPlanner.fill(withMeal, day0, 3, have = eggsAndTomatoes)
        assertEquals(listOf(day0 + 1, day0 + 2), again.map { it.epochDay })
        // applying the picks puts them on their dates
        val applied = WeekPlanner.apply(withMeal, again)
        assertEquals(again.first().dishId, MealPlanner.mealsOn(applied, day0 + 1).single { it.slot == MealSlot.DINNER }.dishId)
    }

    @Test fun `needs by age, and what the planned meals give`() {
        assertEquals(Nutrients(2500.0, 56.0), NutritionGoals.dailyNeed(dad, today))
        assertEquals(Nutrients(1400.0, 19.0), NutritionGoals.dailyNeed(kid, today))
        assertEquals(NutritionGoals.ADULT, NutritionGoals.dailyNeed(FamilyMember("x", "בלי גיל"), today))

        val index = NutritionIndex(
            listOf(
                NutritionFood(1, "ביצה, טרייה", kcal = 150.0, protein = 12.0, measures = listOf(FoodMeasure("יחידה בינונית", 50.0))),
                NutritionFood(2, "עגבנייה, טרייה", kcal = 20.0, protein = 1.0, measures = listOf(FoodMeasure("יחידה בינונית", 100.0))),
            ),
        )
        // 8 eggs (400 g) and 6 tomatoes (600 g) for 4: (600 + 120) / 4 kcal, (48 + 6) / 4 protein; the onion is unknown
        val serving = NutritionGoals.perServing(shakshuka, index)!!
        assertEquals(180.0, serving.kcal, 1e-6)
        assertEquals(13.5, serving.protein, 1e-6)
        assertNull(NutritionGoals.perServing(pasta, index))

        val data = MealPlanner.setMeal(MealData(members = listOf(dad, kid), dishes = listOf(shakshuka, pasta)), day0, MealSlot.DINNER, "d1", emptySet(), 2, true)
            .let { MealPlanner.setMeal(it, day0 + 1, MealSlot.DINNER, "d2", emptySet(), null, true) }
        val week = NutritionGoals.week(data, index, day0, 2, today)
        assertEquals(2, week.meals)
        assertEquals(1, week.unknownMeals)
        assertEquals(360.0, week.planned.kcal, 1e-6)
        assertEquals(7800.0, week.needed.kcal, 1e-6)
        assertNotNull(week.summary())
    }
}
