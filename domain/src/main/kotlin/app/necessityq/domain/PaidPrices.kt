package app.necessityq.domain

/**
 * What the household last paid for an item, from a receipt ([Purchase.paid]): the shekels, the amount they were for,
 * the supermarket and the day. [unitPrice] is per piece, per kilo or per liter ([per]), so it can price another amount
 * of the same item.
 */
data class PaidPrice(
    val paid: Double,
    val quantity: Quantity?,
    val store: String?,
    val atMillis: Long,
) {
    /** Shekels per piece / kilo / liter; the whole [paid] when the amount is unknown (taken as one). */
    val unitPrice: Double get() = when (quantity?.dimension) {
        null, Dimension.COUNT -> paid / (quantity?.baseAmount ?: 1.0)
        Dimension.WEIGHT, Dimension.VOLUME -> paid / (quantity.baseAmount / 1000.0)
    }

    /** "ליח'", "לק\"ג", "לליטר". */
    val per: String get() = when (quantity?.dimension) {
        null, Dimension.COUNT -> "ליח'"
        Dimension.WEIGHT -> "לק\"ג"
        Dimension.VOLUME -> "לליטר"
    }
}

/**
 * Prices the household really paid, read from its receipts: shown on the item's page next to the supermarkets' prices,
 * and used to price a list line that no followed supermarket has, so the list's estimate does not leave it out.
 */
object PaidPrices {
    /** A receipt price older than this is not used for an estimate (prices move). */
    const val FRESH_DAYS = 120L
    private const val DAY_MS = 86_400_000L

    /** The most recent paid price of [itemId], or null when no receipt priced it. */
    fun last(purchases: List<Purchase>, itemId: String): PaidPrice? =
        purchases.asSequence()
            .filter { it.itemId == itemId && (it.paid ?: 0.0) > 0.0 }
            .maxByOrNull { it.boughtAtMillis }
            ?.let { PaidPrice(it.paid!!, it.quantity, it.paidStore, it.boughtAtMillis) }

    /** The latest paid price of every item that has one: item id → price. */
    fun latestByItem(purchases: List<Purchase>): Map<String, PaidPrice> =
        purchases.filter { (it.paid ?: 0.0) > 0.0 }
            .groupBy { it.itemId }
            .mapValues { (_, ps) -> ps.maxBy { it.boughtAtMillis }.let { PaidPrice(it.paid!!, it.quantity, it.paidStore, it.boughtAtMillis) } }

    /**
     * What [line] would cost at the price paid last time: the unit price times the line's amount when both are in the
     * same dimension (pieces, weight or volume), the price paid as is when the line has no amount. Null when there is
     * no recent paid price, or the amounts can't be compared (a kilo against pieces).
     */
    fun estimate(line: ListLine, paid: PaidPrice?, nowMillis: Long): Double? {
        paid ?: return null
        if (nowMillis - paid.atMillis > FRESH_DAYS * DAY_MS) return null
        val q = line.quantity ?: return paid.paid
        val bought = paid.quantity ?: return if (q.dimension == Dimension.COUNT) paid.unitPrice * q.baseAmount else null
        if (bought.dimension != q.dimension) return null
        return paid.paid * (q.baseAmount / bought.baseAmount)
    }

    /**
     * The list's lines that no supermarket priced, priced from the receipts instead: line id → shekels. [priced] are
     * the line ids that already have a supermarket price.
     */
    fun fillMissing(lines: List<ListLine>, priced: Set<String>, purchases: List<Purchase>, nowMillis: Long): Map<String, Double> {
        val latest = latestByItem(purchases)
        return lines.filter { it.id !in priced }
            .mapNotNull { l -> estimate(l, latest[l.itemId], nowMillis)?.let { l.id to it } }
            .toMap()
    }
}
