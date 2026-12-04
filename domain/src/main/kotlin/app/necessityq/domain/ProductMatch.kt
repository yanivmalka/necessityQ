package app.necessityq.domain

/**
 * The same product at another branch when the barcode can't say so (a chain's own code is not a barcode): same brand,
 * same name, same package size. Strict on purpose: a wrong match would put a different product's price next to it.
 */
object ProductMatch {
    fun find(reference: BranchProduct, products: List<BranchProduct>, byBarcode: Boolean = true): BranchProduct? {
        if (byBarcode && !reference.internalCode) products.firstOrNull { it.code == reference.code && !it.internalCode }?.let { return it }
        val name = key(reference.name)
        // without a brand and a size nothing says it is the same product ("חלב" is any milk)
        if (name.isEmpty() || key(reference.brand).isEmpty() || reference.packageSize == null) return null
        return products.firstOrNull { o ->
            key(o.name) == name && key(o.brand) == key(reference.brand) && sameSize(reference, o)
        }
    }

    private fun key(s: String) = HebrewText.matchKey(s).replace(Regex("""[\s'"׳״.,\-]+"""), "")

    private fun sameSize(a: BranchProduct, b: BranchProduct): Boolean {
        val x = a.packageSize
        val y = b.packageSize
        if (x == null || y == null) return x == null && y == null
        if (kotlin.math.abs(x - y) < 1e-9 && key(a.unit) == key(b.unit)) return true
        val kx = WeightUnits.kilos(a.unit)?.let { it * x }
        val ky = WeightUnits.kilos(b.unit)?.let { it * y }
        return kx != null && ky != null && kotlin.math.abs(kx - ky) < 1e-9
    }
}
