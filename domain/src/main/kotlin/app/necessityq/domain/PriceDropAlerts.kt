package app.necessityq.domain

/** A price drop of the product the household chose for [itemId], at [branchId]. */
data class ItemPriceDrop(val itemId: String, val itemName: String, val branchId: String, val drop: PriceDrop) {
    /** Tells once per product and price change: the same drop is never announced twice. */
    val key: String get() = "$branchId/${drop.product.code}/${drop.since}"
    val title: String get() = "ירידת מחיר: $itemName"
    val text: String get() = "${drop.product.name} ${drop.label}"
}

object PriceDropAlerts {
    /**
     * Drops among the products the household chose ([chosen]: item id → product code, [names]: item id → name),
     * at the [followed] branches whose prices are loaded. A chain's own code is looked up only at its own chain.
     */
    fun find(
        chosen: Map<String, String>,
        names: Map<String, String>,
        followed: List<String>,
        prices: Map<String, BranchPrices>,
        today: String,
    ): List<ItemPriceDrop> =
        chosen.flatMap { (itemId, code) ->
            val name = names[itemId] ?: return@flatMap emptyList()
            followed.mapNotNull { branchId ->
                val product = prices[branchId]?.products?.firstOrNull { it.code == code } ?: return@mapNotNull null
                PriceDrops.of(product, today)?.let { ItemPriceDrop(itemId, name, branchId, it) }
            }
        }.sortedByDescending { it.drop.percent }
}
