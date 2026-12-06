package app.necessityq.domain

// ---------- barcode scanning and "which branch am I in" ----------

object Barcodes {
    /**
     * Digits of a scanned code, or null when it is not a product barcode. Leading zeros are dropped
     * while at least 8 digits remain — the same rule the ingestion applies to the price files, so a
     * UPC-A read as "0729…" matches the stored "729…".
     */
    fun normalize(raw: String): String? {
        val digits = raw.trim().filter { it.isDigit() }
        if (digits.length < 4 || digits.length > 14 || digits.length != raw.trim().length) return null
        return digits.replace(Regex("^0+(?=\\d{8,})"), "")
    }

    /**
     * Is the check digit of a retail code right (EAN-8, UPC-A, EAN-13: the last digit completes the weighted sum to
     * a multiple of 10). A camera that read before it focused usually yields a code that fails this. Codes of other
     * lengths cannot be checked and count as fine.
     */
    fun hasValidCheckDigit(raw: String): Boolean {
        val digits = raw.trim()
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return false
        if (digits.length != 8 && digits.length != 12 && digits.length != 13) return true
        val body = digits.dropLast(1)
        // weights 3,1,3,1… counted from the digit next to the check digit
        val sum = body.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
        return (10 - sum % 10) % 10 == digits.last() - '0'
    }

    /** Same product code, ignoring leading zeros. */
    fun same(a: String, b: String): Boolean = a.trimStart('0') == b.trimStart('0')
}

/** A branch whose price file a scan searched, and how many products it held. */
data class SearchedBranch(val branchId: String, val products: Int)

/** A product as an open product database (Open Food Facts) describes a barcode. */
data class ExternalProduct(val name: String, val brand: String = "", val quantity: String = "") {
    val title: String get() = listOf(name, brand, quantity).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Open Food Facts, the open product database: the name of a barcode that is in no price file, so a scan still says what
 * the product is (and finds the same kind of product at the branch). Only the barcode is sent.
 */
object OpenFoodFacts {
    fun url(code: String) =
        "https://world.openfoodfacts.org/api/v2/product/$code.json?fields=product_name,product_name_he,brands,quantity"

    /** The product in an API answer, or null when the code is not known (or has no name). */
    fun parse(json: String): ExternalProduct? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as? kotlinx.serialization.json.JsonObject ?: return null
        fun str(o: kotlinx.serialization.json.JsonObject?, key: String) =
            (o?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        if ((root["status"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "0") return null
        val product = root["product"] as? kotlinx.serialization.json.JsonObject ?: return null
        val name = str(product, "product_name_he").ifBlank { str(product, "product_name") }
        if (name.isBlank()) return null
        // "brands" is a comma separated list: the first is the maker
        ExternalProduct(name, str(product, "brands").split(',').first().trim(), str(product, "quantity"))
    }.getOrNull()
}

/** A scanned product found at one of the household's branches. */
data class ScanHit(val branchId: String, val product: BranchProduct)

/** Everything the scan sheet shows for one barcode. */
data class ScanResult(
    val code: String,
    /** branch the lookup was made for (the one the user is in, else the primary one) */
    val branchId: String?,
    /** the product at [branchId] */
    val here: BranchProduct?,
    /** the product at the household's other loaded branches */
    val elsewhere: List<ScanHit>,
    /** open (or already bought) list line this product belongs to */
    val line: ListLine?,
    /** generic item for adding it to the list: the household's own wording when known */
    val identity: ItemIdentity?,
    /** the item already has this exact product as its chosen product */
    val alreadyPreferred: Boolean,
    /** is the price here reasonable, unusually high or low (null when there is nothing to compare with) */
    val verdict: PriceVerdict? = null,
    /** the branches whose price files were searched, with how many products each had: "חיפשנו ב…" when not found */
    val searched: List<SearchedBranch> = emptyList(),
    /** not in any price file: what an open product database says the code is (name, brand, size) */
    val external: ExternalProduct? = null,
    /** not in any price file: products of the same kind at [branchId] (by the name from [external]), cheapest first */
    val similar: List<BranchProduct> = emptyList(),
) {
    val product: BranchProduct? get() = here ?: elsewhere.firstOrNull()?.product
    val found: Boolean get() = product != null

    /**
     * Branch id → the price there in the price unit of [product] (per 100 g, per kg or per package; see
     * [PriceComparisons.inUnitOf]). Branches where it can't be put in that unit are left out.
     */
    val prices: Map<String, Double> get() {
        val reference = product ?: return emptyMap()
        return all().mapNotNull { (id, p) -> PriceData.inUnitOf(reference, p)?.let { id to it } }.toMap()
    }

    /** Range over the branches, in the price unit of [product]; branches whose unit can't be matched are left out. */
    val range: CrossBranchRange? get() = product?.let { PriceData.rangeIn(it, all()) }

    private fun all(): List<Pair<String, BranchProduct>> =
        listOfNotNull(here?.let { branchId!! to it }) + elsewhere.map { it.branchId to it.product }
}

object Scan {
    private val size = Regex(
        """\d+(?:[.,]\d+)?\s*(?:ק"ג|קג|קילו|גרם|גר'|גר|ג'|ג|מ"ל|מל|ליטר|ל'|ל|יח'|יחידות|יח|מ"ר|x|X)(?=\s|$)""",
    )
    private val count = Regex("""(?<=\s|^)\d+\s*(?:x|X|\*)\s*\d+[^\s]*""")
    private val bareNumber = Regex("""(?<=\s|^)\d+(?:[.,]\d+)?(?=\s|$)""")

    /**
     * Generic item for a product name as printed by the chain: brand, package size and stray numbers
     * are dropped, the percentage kept ("קוטג' 5% תנובה 250 גרם" → קוטג' 5%).
     */
    fun genericIdentity(product: BranchProduct): ItemIdentity {
        var text = HebrewText.clean(product.name)
        product.brand.trim().takeIf { it.length > 1 }?.let { brand ->
            text = text.replace(brand, " ")
            brand.split(' ').filter { it.length > 2 }.forEach { text = text.replace(Regex("(?<=\\s|^)${Regex.escape(it)}(?=\\s|$)"), " ") }
        }
        text = count.replace(text, " ")
        text = size.replace(text, " ")
        text = bareNumber.replace(text, " ")
        text = HebrewText.clean(text.replace(Regex("[*,]"), " "))
        return ItemIdentity.fromText(text.ifBlank { product.name })
    }

    /** Does [product] belong to the generic item (name, variant) — the same matching the price ranges use. */
    fun belongsTo(product: BranchProduct, name: String, variant: String?): Boolean =
        ItemPrices.candidates(ProductIndex("", 0, listOf(product)), name, variant).isNotEmpty()

    /** How specific a name is: a longer match ("קוטג' 5%") wins over a shorter one ("קוטג'"). */
    private fun specificity(name: String, variant: String?) = HebrewText.matchKey(name).length + HebrewText.matchKey(variant.orEmpty()).length

    /**
     * Looks the code up at [branchId] and at the other loaded branches, and finds the household item it
     * belongs to: an item that chose exactly this product, else a list line / known item whose generic
     * name matches the product.
     */
    fun lookup(
        rawCode: String,
        branchId: String?,
        prices: Map<String, BranchPrices>,
        lines: List<ListLine>,
        known: List<ItemIdentity>,
        preferred: Map<String, String>,
    ): ScanResult? {
        val code = Barcodes.normalize(rawCode) ?: return null
        fun at(bp: BranchPrices) = bp.products.firstOrNull { Barcodes.same(it.code, code) }
        val here = branchId?.let { prices[it] }?.let(::at)
        // cheapest first, per kilo for those sold by weight (4.90 per 100 g is dearer than 39 per kg); unknown units last
        val elsewhere = prices.filterKeys { it != branchId }.mapNotNull { (id, bp) -> at(bp)?.let { ScanHit(id, it) } }
            .sortedWith(compareBy({ it.product.soldByWeight && it.product.pricePerKilo == null }, { it.product.pricePerKilo ?: it.product.price }))
        val product = here ?: elsewhere.firstOrNull()?.product

        val live = lines.filter { it.status == LineStatus.NEEDED || it.status == LineStatus.BOUGHT }
        val byPreferred = preferred.filterValues { Barcodes.same(it, code) }.keys
        val line = live.filter { it.itemId in byPreferred }.minByOrNull { if (it.status == LineStatus.NEEDED) 0 else 1 }
            ?: product?.let { p ->
                live.filter { belongsTo(p, it.name, it.variant) }
                    .sortedWith(compareBy<ListLine> { if (it.status == LineStatus.NEEDED) 0 else 1 }.thenByDescending { specificity(it.name, it.variant) })
                    .firstOrNull()
            }
        val identity = line?.let { ItemIdentity(it.name, it.variant, it.category) }
            ?: known.firstOrNull { it.id in byPreferred }
            ?: product?.let { p -> known.filter { belongsTo(p, it.name, it.variant) }.maxByOrNull { specificity(it.name, it.variant) } }
            ?: product?.let(::genericIdentity)
        val similar = if (here != null && branchId != null && identity != null) {
            prices[branchId]?.let { bp -> ItemPrices.candidates(ProductIndex(branchId, bp.updatedAtMillis, bp.products), identity.name, identity.variant) }
        } else null
        // the other branches' prices in this product's unit; those that can't be matched are not compared
        val verdict = here?.let { PriceVerdicts.of(it, elsewhere.mapNotNull { h -> PriceComparisons.inUnitOf(it, h.product) }, similar.orEmpty()) }
        return ScanResult(
            searched = prices.map { (id, bp) -> SearchedBranch(id, bp.products.size) },
            verdict = verdict,
            code = code,
            branchId = branchId,
            here = here,
            elsewhere = elsewhere,
            line = line,
            identity = identity,
            alreadyPreferred = identity != null && preferred[identity.id]?.let { Barcodes.same(it, code) } == true,
        )
    }
}

/** A code that is in no price file, completed by what an open product database says it is. */
fun ScanResult.withExternal(product: ExternalProduct, prices: Map<String, BranchPrices>, limit: Int = 5): ScanResult {
    val generic = Scan.genericIdentity(BranchProduct(code, product.name, product.brand, null, "", false, false, 0.0, null, "", 0.0, 0.0))
    val at = (branchId?.let { prices[it] } ?: prices.values.firstOrNull())
    val similar = at?.let { bp ->
        ItemPrices.candidates(ProductIndex(bp.branchId, bp.updatedAtMillis, bp.products), generic.name, generic.variant)
            .sortedBy { it.price }.take(limit)
    }.orEmpty()
    return copy(external = product, identity = identity ?: generic, similar = similar)
}

object BranchLocator {
    /**
     * The branch the user is standing in: the nearest exactly-geocoded branch within [maxMeters]
     * (widened to the fix accuracy, up to 400 m). Branches known only by their city centre never match.
     */
    fun branchAt(
        branches: List<PriceBranch>,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double? = null,
        maxMeters: Double = 200.0,
    ): NearbyBranch? {
        val limit = maxOf(maxMeters, minOf(accuracyMeters ?: 0.0, 400.0))
        return branches.asSequence()
            .filter { !it.approximate && it.latitude != null && it.longitude != null }
            .map { NearbyBranch(it, Stores.distanceMeters(latitude, longitude, it.latitude!!, it.longitude!!)) }
            .filter { it.distanceMeters!! <= limit }
            .minByOrNull { it.distanceMeters!! }
    }

    /** A household store name for a branch ("רמי לוי תלפיות"), unless the branch name already carries the chain. */
    fun storeName(branch: PriceBranch): String {
        val name = branch.name.trim()
        return if (name.isBlank()) branch.chainName
        else if (HebrewText.matchKey(name).contains(HebrewText.matchKey(branch.chainName))) name
        else "${branch.chainName} $name"
    }
}

enum class PriceLevel(val label: String) {
    CHEAP("זול מהרגיל"),
    FAIR("מחיר סביר"),
    EXPENSIVE("יקר מהרגיל"),
}

data class PriceVerdict(val level: PriceLevel, val reasons: List<String>)

object PriceVerdicts {
    private const val NOTABLE = 0.08

    private fun pct(x: Double) = "${kotlin.math.round(kotlin.math.abs(x) * 100).toInt()}%"

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /**
     * Judges the price of [here] against: the same barcode at the household's other branches (strongest
     * evidence), the product's own recent range at this branch, and similar products of the same generic
     * item at this branch by unit price (only when sizes can be compared). Null with nothing to compare.
     */
    fun of(here: BranchProduct, otherBranches: List<Double>, similar: List<BranchProduct>): PriceVerdict? {
        val reasons = mutableListOf<String>()
        var score = 0
        if (otherBranches.isNotEmpty()) {
            val m = median(otherBranches)
            val diff = (here.price - m) / m
            when {
                diff >= NOTABLE -> { score += 2; reasons += "יקר ב-${pct(diff)} מהסופרים שאתם קונים בהם (${PriceData.formatPrice(m)})" }
                diff <= -NOTABLE -> { score -= 2; reasons += "זול ב-${pct(diff)} מהסופרים שאתם קונים בהם (${PriceData.formatPrice(m)})" }
                else -> reasons += "דומה לסופרים שאתם קונים בהם (${PriceData.formatRange(otherBranches.min(), otherBranches.max())})"
            }
        }
        if (here.high - here.low >= 0.01) {
            when {
                here.price >= here.high - 0.005 -> { score += 1; reasons += "המחיר הגבוה ביותר בסופר בתקופה האחרונה (היה גם ${PriceData.formatPrice(here.low)})" }
                here.price <= here.low + 0.005 -> { score -= 1; reasons += "המחיר הנמוך ביותר בסופר בתקופה האחרונה (היה עד ${PriceData.formatPrice(here.high)})" }
            }
        }
        val unit = here.unitPrice
        val peers = similar.filter { it.code != here.code && it.unitPrice != null && it.weighted == here.weighted }.mapNotNull { it.unitPrice }
        if (unit != null && peers.size >= 3) {
            val (lo, hi) = ItemPrices.typicalRange(peers)!!
            when {
                unit > hi * (1 + NOTABLE) -> { score += 1; reasons += "יקר ממוצרים דומים בסופר לפי מחיר ליחידת מידה" }
                unit < lo * (1 - NOTABLE) -> { score -= 1; reasons += "זול ממוצרים דומים בסופר לפי מחיר ליחידת מידה" }
                else -> reasons += "בטווח של מוצרים דומים בסופר לפי מחיר ליחידת מידה"
            }
        }
        if (reasons.isEmpty()) return null
        val level = when {
            score >= 1 -> PriceLevel.EXPENSIVE
            score <= -1 -> PriceLevel.CHEAP
            else -> PriceLevel.FAIR
        }
        return PriceVerdict(level, reasons)
    }
}

/**
 * A barcode is accepted only after the camera has read the same code several times, like a fingerprint reader that
 * waits for a steady match: a read taken before the lens focused (a wrong digit, a wrong check digit) never comes back
 * as a result. Feed every frame's reads to [offer]; it returns the code once it is confirmed.
 *
 * - A retail code (EAN-8, UPC-A, EAN-13) with a wrong check digit is dropped at once.
 * - A code must be read [needed] times; a code that cannot be checked (other lengths) needs [neededUnchecked].
 * - Reads of a different code do not reset the count: the code that reaches the count first wins, so a stray misread
 *   between good frames costs nothing.
 */
class BarcodeConsensus(private val needed: Int = 3, private val neededUnchecked: Int = 5) {
    private val counts = LinkedHashMap<String, Int>()
    private val required = HashMap<String, Int>()

    /** Reads of the code leading so far (0 before any read), for "מאמת 2/3" on the scanning screen. */
    val progress: Int get() = leader()?.value ?: 0

    /** How many reads the leading code needs. */
    val target: Int get() = leader()?.key?.let { required[it] } ?: needed

    /** The confirmed code, or null while still reading. Reads that are not product barcodes are ignored. */
    fun offer(raw: String): String? {
        val trimmed = raw.trim()
        val code = Barcodes.normalize(trimmed) ?: return null
        if (!Barcodes.hasValidCheckDigit(trimmed)) return null
        val n = (counts[code] ?: 0) + 1
        counts[code] = n
        val need = required.getOrPut(code) { if (checkable(trimmed)) needed else neededUnchecked }
        return code.takeIf { n >= need }
    }

    fun reset() {
        counts.clear()
        required.clear()
    }

    private fun leader() = counts.maxByOrNull { it.value }

    private fun checkable(digits: String) = digits.length == 8 || digits.length == 12 || digits.length == 13
}

/**
 * The branch whose prices the list shows. The branch the user is standing in comes first, followed or not, as soon as
 * its prices are here (a visit to a branch the household does not follow loads them without following it); then the
 * stop of the trip, then the first followed branch.
 */
object BranchVisits {
    fun primary(hereId: String?, followed: List<String>, loaded: Set<String>, stop: String?): String? =
        hereId?.takeIf { it in followed || it in loaded } ?: stop?.takeIf { it in followed } ?: followed.firstOrNull()

    /** A branch the user is standing in whose prices should be fetched for the visit: known, and not followed. */
    fun toLoad(hereId: String?, followed: List<String>): String? = hereId?.takeIf { it !in followed }
}
