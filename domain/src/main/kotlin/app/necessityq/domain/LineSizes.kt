package app.necessityq.domain

/**
 * A line asked for in its own size ([ListLine.packSize]: "3 ליטר חלב" as three 1 L bottles) is priced by a product of
 * that size, not by the household's product of another size (a 2 L carton).
 */
object LineSizes {
    /**
     * The product code to price [line] by: the household's product when it is of the line's size (or the line has no
     * size of its own); else the product of that size of the same brand, else the cheapest of that size; null when the
     * branch has none of that size (then the line is priced by the item's range).
     */
    fun preferredCode(index: ProductIndex, line: ListLine, preferredCode: String?): String? {
        val size = line.packSize ?: return preferredCode
        val want = HouseholdPacks.packOf(size)
        val preferred = preferredCode?.let { index.byCode[it] }
        if (preferred != null && ProductPacks.of(preferred)?.sameSize(want) == true) return preferredCode
        val fits = ItemPrices.candidates(index, line.name, line.variant).filter { ProductPacks.of(it)?.sameSize(want) == true }
        val brand = preferred?.brand?.trim()?.takeIf { it.isNotBlank() }
        return (brand?.let { b -> fits.firstOrNull { it.brand.trim() == b } } ?: fits.firstOrNull())?.code
    }
}
