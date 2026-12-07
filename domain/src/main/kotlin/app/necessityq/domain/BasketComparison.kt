package app.necessityq.domain

/**
 * One branch's cost of the whole list. [priced] lines have a price there; the [missing] ones don't, and are filled in
 * with the middle of what the other branches ask, so a branch isn't "cheapest" only because it lacks the dear items.
 */
data class BranchBasket(val branchId: String, val priced: Int, val missing: Int, val pricedTotal: Double, val estimatedTotal: Double) {
    val complete: Boolean get() = missing == 0
}

object BasketComparison {
    /**
     * [quotes]: branch id → line id → cost (see [ShoppingPlanner.plan]); every branch, cheapest estimate first. [paid]:
     * line id → what the household paid for it last (from a receipt, [PaidPrices.fillMissing]), the estimate of a line
     * that no branch prices.
     */
    fun byBranch(lineIds: List<String>, quotes: Map<String, Map<String, LineQuote>>, paid: Map<String, Double> = emptyMap()): List<BranchBasket> {
        val lines = lineIds.distinct()
        if (lines.isEmpty() || quotes.isEmpty()) return emptyList()
        val typical = lines.associateWith { id ->
            quotes.values.mapNotNull { it[id]?.cost }.sorted().let { if (it.isEmpty()) paid[id] else it[it.size / 2] }
        }
        return quotes.map { (branch, q) ->
            val priced = lines.filter { q[it] != null }
            val missing = lines - priced.toSet()
            val total = priced.sumOf { q.getValue(it).cost }
            BranchBasket(branch, priced.size, missing.size, total, total + missing.sumOf { typical[it] ?: 0.0 })
        }.sortedWith(compareBy({ it.estimatedTotal }, { it.missing }))
    }

    /** What the cheapest branch saves against [homeBranchId], when both are known; null when home is the cheapest. */
    fun savingAgainst(baskets: List<BranchBasket>, homeBranchId: String): Double? {
        val home = baskets.firstOrNull { it.branchId == homeBranchId } ?: return null
        val best = baskets.firstOrNull() ?: return null
        return (home.estimatedTotal - best.estimatedTotal).takeIf { best.branchId != homeBranchId && it >= 0.005 }
    }
}
