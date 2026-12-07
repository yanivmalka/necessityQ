package app.necessityq.domain

import java.time.LocalDate

/** Energy and protein for a day, or for a dish. */
data class Nutrients(val kcal: Double, val protein: Double) {
    operator fun plus(o: Nutrients) = Nutrients(kcal + o.kcal, protein + o.protein)
    operator fun times(f: Double) = Nutrients(kcal * f, protein * f)

    companion object {
        val ZERO = Nutrients(0.0, 0.0)
    }
}

/**
 * Nutrition goals for the menu (ROADMAP 0.8): what the planned meals give the family, against what the family needs.
 *
 * The daily needs are general reference values by age and sex (rounded from the US/Canada dietary reference intakes,
 * which Israel's Ministry of Health uses as well): a rough guide for a household, not advice for a person. The dishes'
 * values come from Tzameret ([NutritionIndex]) through their ingredients and amounts; a dish whose ingredients are
 * mostly unknown is left out and counted ([WeekNutrition.unknownMeals]).
 */
object NutritionGoals {
    /** An adult whose age is unknown. */
    val ADULT = Nutrients(2200.0, 50.0)

    /** The member's daily need by age (in months) and sex. */
    fun dailyNeed(member: FamilyMember, today: LocalDate): Nutrients {
        val months = member.ageMonths(today) ?: return ADULT
        val years = months / 12
        val male = member.gender == Gender.MALE
        val female = member.gender == Gender.FEMALE
        fun bySex(m: Double, f: Double) = if (male) m else if (female) f else (m + f) / 2
        return when {
            months < 12 -> Nutrients(700.0, 11.0)
            years < 4 -> Nutrients(1000.0, 13.0)
            years < 9 -> Nutrients(1400.0, 19.0)
            years < 14 -> Nutrients(bySex(1800.0, 1600.0), 34.0)
            years < 19 -> Nutrients(bySex(2400.0, 1800.0), bySex(52.0, 46.0))
            years < 51 -> Nutrients(bySex(2500.0, 2000.0), bySex(56.0, 46.0))
            else -> Nutrients(bySex(2200.0, 1800.0), bySex(56.0, 46.0))
        }
    }

    /** The household's need per day: its members, or one adult when none are listed. */
    fun householdNeed(members: List<FamilyMember>, today: LocalDate): Nutrients =
        if (members.isEmpty()) ADULT else members.fold(Nutrients.ZERO) { acc, m -> acc + dailyNeed(m, today) }

    /**
     * One serving of [dish], from its ingredients' Tzameret values; null when less than half of the ingredients can be
     * weighed and matched (the estimate would say more about what is missing than about the dish).
     */
    fun perServing(dish: Dish, index: NutritionIndex): Nutrients? {
        val ingredients = Recipes.scaled(dish, dish.servings)
        if (ingredients.isEmpty()) return null
        var known = 0
        var total = Nutrients.ZERO
        for (ing in ingredients) {
            val q = ing.quantity ?: continue
            val food = index.match(ing.base.name) ?: continue
            val grams = index.grams(ing.base.name, q) ?: continue
            val kcal = food.kcal ?: continue
            total += Nutrients(kcal, food.protein ?: 0.0) * (grams / 100.0)
            known++
        }
        if (known * 2 < ingredients.size) return null
        return total * (1.0 / dish.servings.coerceAtLeast(1))
    }

    /** What the planned meals of [days] days from [fromEpochDay] give, against what the household needs then. */
    fun week(data: MealData, index: NutritionIndex, fromEpochDay: Long, days: Int, today: LocalDate): WeekNutrition {
        val dishes = data.dishes.associateBy { it.id }
        var planned = Nutrients.ZERO
        var meals = 0
        var unknown = 0
        val cache = mutableMapOf<String, Nutrients?>()
        for (d in fromEpochDay until fromEpochDay + days) {
            for (meal in MealPlanner.mealsOn(data, d)) {
                val dish = dishes[meal.dishId] ?: continue
                if (dish.isKit) continue
                meals++
                val serving = cache.getOrPut(dish.id) { perServing(dish, index) }
                if (serving == null) { unknown++; continue }
                planned += serving * (meal.servings ?: dish.plannedServings).toDouble()
            }
        }
        return WeekNutrition(planned, householdNeed(data.members, today) * days.toDouble(), meals, unknown)
    }
}

/** The planned meals' nutrition for some days: [planned] against [needed], over [meals] meals ([unknownMeals] not counted). */
data class WeekNutrition(val planned: Nutrients, val needed: Nutrients, val meals: Int, val unknownMeals: Int) {
    val kcalShare: Double get() = if (needed.kcal <= 0) 0.0 else planned.kcal / needed.kcal
    val proteinShare: Double get() = if (needed.protein <= 0) 0.0 else planned.protein / needed.protein

    /** "הארוחות המתוכננות נותנות כ-45% מהאנרגיה ו-60% מהחלבון שהמשפחה צריכה". */
    fun summary(): String? {
        if (meals == 0 || meals == unknownMeals) return null
        val pct = { x: Double -> "${(x * 100).toInt()}%" }
        return "הארוחות המתוכננות נותנות כ-${pct(kcalShare)} מהאנרגיה ו-${pct(proteinShare)} מהחלבון שהמשפחה צריכה בימים האלה" +
            (if (unknownMeals > 0) " (בלי $unknownMeals ארוחות שאין להן נתונים)" else "") + "."
    }
}
