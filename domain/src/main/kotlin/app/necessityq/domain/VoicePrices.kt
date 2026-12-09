package app.necessityq.domain

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Prices of one branch for the voice assistant: its name as said ("רמי לוי תלפיות"), its products, and its running
 * promotions when loaded.
 */
class VoicePriceBranch(
    val title: String,
    val index: ProductIndex,
    val promotions: BranchPromotions? = null,
)

/**
 * The voice assistant's answers about prices ("כמה עולה חלב?", "מה המחיר של 2 ליטר חלב 3%?", "איפה הכי זול קוטג'?"),
 * from the branches' price files only: the exact product, its size, its price, its price per kilo or liter, and what
 * an amount would cost. Nothing is guessed: a product sold by weight whose price unit is not known gets the price as
 * published, said as such, and never a price per kilo made up for it.
 */
object VoicePrices {
    /** What was asked about: the product, its kind ("3%"), the amount when said, and whether "where is it cheapest". */
    data class Question(
        val name: String,
        val variant: String? = null,
        val quantity: Quantity? = null,
        val where: Boolean = false,
        /** A branch named in the question ("ברמי לוי"): its title words, as said. */
        val at: String? = null,
    ) {
        val displayName: String get() = if (variant.isNullOrBlank()) name else "$name $variant"
    }

    /** Openings that ask a price, longest first; the product follows them. */
    private val openings: List<List<String>> = listOf(
        "כמה בערך עולה", "כמה בערך עולים", "כמה בערך עולות", "כמה זה עולה", "כמה זה יעלה", "כמה יעלה לי", "כמה יעלו לי", "כמה תעלה לי",
        "כמה עולה לי", "כמה עולים לי", "כמה עולה", "כמה עולים", "כמה עולות", "כמה יעלה", "כמה יעלו", "כמה תעלה", "כמה תעלינה",
        "כמה עלה", "כמה עלו", "כמה עלתה", "כמה עולה פה", "כמה צריך לשלם על", "כמה משלמים על", "כמה נשלם על",
        "מה המחיר של", "מה המחירים של", "מה המחיר", "מה מחיר", "מה מחירי", "מה עולה", "מחיר של", "המחיר של", "מחיר", "מחירים של",
        "בכמה נמכר", "בכמה נמכרת", "בכמה נמכרים", "בכמה מוכרים", "בכמה",
        "תגיד לי כמה עולה", "תגידי לי כמה עולה", "תגיד כמה עולה", "תגידי כמה עולה", "תגיד לי את המחיר של", "תגידי לי את המחיר של",
        "תבדוק כמה עולה", "תבדקי כמה עולה", "תבדוק את המחיר של", "תבדקי את המחיר של",
    ).map { o -> o.split(' ').map(HebrewText::matchKey) }.sortedByDescending { it.size }

    /** Openings that ask where a product is cheapest. */
    private val whereOpenings: List<List<String>> = listOf(
        "איפה הכי זול לקנות", "איפה הכי זול", "איפה זול יותר", "איפה יותר זול", "באיזה סופר הכי זול", "באיזה סניף הכי זול",
        "איפה כדאי לקנות", "באיזה סופר כדאי לקנות", "איפה הכי משתלם לקנות", "איפה הכי משתלם",
    ).map { o -> o.split(' ').map(HebrewText::matchKey) }.sortedByDescending { it.size }

    /** Words around the product that are not part of it ("את", "ה", "לי", "בבקשה", "בסופר", "עכשיו"). */
    private val around = listOf(
        "את", "לי", "בבקשה", "עכשיו", "היום", "בסופר", "פה", "כאן", "בערך", "של", "לנו", "ליחידה", "אחד", "אחת", "כרגע",
    ).map(HebrewText::matchKey).toSet()

    /** Words that mean the list or the trip, not a product: the cost of the list is not a product's price. */
    private val notProducts = listOf("הרשימה", "רשימה", "הקנייה", "הקניה", "קנייה", "קניה", "הכל", "הכול", "הסל", "סל", "כל הרשימה", "כל הקנייה")
        .map(HebrewText::matchKey).toSet()

    /** Pronouns: "כמה זה עולה?" after talking about a product means that product. */
    private val pronouns = listOf("זה", "הוא", "היא", "הם", "הן", "אותו", "אותה", "אותם").map(HebrewText::matchKey).toSet()

    /**
     * The price question in [sentence], or null when it asks no price. [previous] answers a bare "כמה זה עולה?" (the
     * product talked about just before); [branchTitles] lets "ברמי לוי" pick a branch.
     */
    fun question(sentence: String, previous: String? = null, branchTitles: List<String> = emptyList()): Question? {
        val tokens = HebrewText.clean(sentence).replace(Regex("[.!?,]"), " ").split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        val keys = tokens.map(HebrewText::matchKey)
        // "תגיד לי, כמה עולה חלב": the opening may come after a word or two
        var where = false
        var start = -1
        loop@ for (i in 0..minOf(2, keys.size - 1)) {
            for (o in whereOpenings) if (keys.size >= i + o.size && keys.subList(i, i + o.size) == o) { where = true; start = i + o.size; break@loop }
            for (o in openings) if (keys.size >= i + o.size && keys.subList(i, i + o.size) == o) { start = i + o.size; break@loop }
        }
        if (start < 0) return null
        var rest = tokens.drop(start)
        // "כמה עולה חלב ברמי לוי": the branch named at the end
        var at: String? = null
        for (title in branchTitles) {
            val words = title.split(' ').filter { it.isNotBlank() }.map(HebrewText::matchKey)
            if (words.isEmpty()) continue
            val restKeys = rest.map(HebrewText::matchKey)
            for (n in words.size downTo 1) {
                val said = words.take(n)
                val i = restKeys.indices.firstOrNull { i -> i + n <= restKeys.size && restKeys[i].removePrefix("ב") == said[0] && restKeys.subList(i + 1, i + n) == said.drop(1) && restKeys[i].startsWith("ב") }
                if (i != null && i > 0) { at = title; rest = rest.take(i); break }
            }
            if (at != null) break
        }
        val words = rest.filter { HebrewText.matchKey(it) !in around }
        val text = words.joinToString(" ").trim()
        if (text.isEmpty() || words.all { HebrewText.matchKey(it) in pronouns }) {
            val before = previous?.takeIf { it.isNotBlank() } ?: return null
            return Question(before, null, null, where, at).let { q -> parse(before)?.copy(where = where, at = at) ?: q }
        }
        if (HebrewText.matchKey(text) in notProducts) return null
        val parsed = parse(text) ?: parse(text.removeDefinite()) ?: return null
        return parsed.copy(where = where, at = at)
    }

    /** "2 ליטר חלב 3%" → חלב, 3%, 2 ליטר; the article ("החלב") is dropped when the product is known without it. */
    private fun parse(text: String): Question? {
        val p = QuickEntryParser.parse(text) ?: return null
        val name = p.item.name.trim().ifEmpty { return null }
        val bare = name.removeDefinite()
        val known = bare != name && (Catalog.lookup(bare) != null || Catalog.canonicalName(bare) != null)
        // the brand said ("חלב תנובה") narrows the products: the item's own name leaves it out, the price keeps it
        val taken = HebrewText.matchKey(listOfNotNull(name, bare, p.item.variant).joinToString(" ")).split(' ').toSet()
        val brand = p.nameText.ifBlank { text }.split(' ').filter { w ->
            val k = HebrewText.matchKey(w)
            k.isNotEmpty() && k !in taken && k.removePrefix("ה") !in taken && k.none { it.isDigit() } && k !in around
        }
        val variant = (listOfNotNull(p.item.variant) + brand).joinToString(" ").ifBlank { null }
        return Question(if (known) Catalog.canonicalName(bare) ?: bare else name, variant, p.quantity)
    }

    private fun String.removeDefinite(): String =
        split(' ').joinToString(" ") { w -> if (w.length > 2 && w.startsWith("ה")) w.drop(1) else w }

    /**
     * The spoken answer to [q] from [branches] (the household's main branch first). [preferredCode] is the product
     * the household chose for this item, said first when sold there. [nowLocal] ("yyyy-mm-ddThh:mm:ss") checks that a
     * promotion is running; [nowMillis] how old the prices are.
     */
    fun answer(
        q: Question,
        branches: List<VoicePriceBranch>,
        preferredCode: String? = null,
        weightUnit: WeightPriceUnit = WeightPriceUnit.KILO,
        nowMillis: Long = System.currentTimeMillis(),
        nowLocal: String = "",
    ): String {
        if (branches.isEmpty()) return NO_BRANCH
        val named = q.at?.let { t -> branches.firstOrNull { it.title == t } }
        val main = named ?: branches.first()
        val found = branches.associateWith { ItemPrices.candidates(it.index, q.name, q.variant) }
        if (q.where && named == null) return where(q, branches, found, preferredCode, weightUnit)
        val candidates = found[main].orEmpty()
        if (candidates.isEmpty()) {
            val elsewhere = branches.filter { it !== main && found[it].orEmpty().isNotEmpty() }.map { it.title }
            return buildString {
                append("לא מצאתי ${q.displayName} במחירים של ${main.title}.")
                if (elsewhere.isNotEmpty()) append(" יש ${HebrewText.nameList(elsewhere.map { "ב$it" }, MAX_OTHER_BRANCHES)}.")
            }
        }
        val lead = lead(candidates, preferredCode, q.quantity)
        return buildString {
            append("ב${main.title}: ")
            append(product(lead, weightUnit))
            q.quantity?.let { cost(lead, it, q.name) }?.let { append(' ').append(it) }
            promotion(lead, main.promotions, nowLocal)?.let { append(' ').append(it) }
            // the same product at the other branches the household follows, by barcode
            if (!lead.internalCode) {
                val others = branches.filter { it !== main }.mapNotNull { b -> b.index.byCode[lead.code]?.let { b to it } }
                if (others.isNotEmpty()) append(" באותו מוצר: ").append(others.take(MAX_OTHER_BRANCHES).joinToString(", ") { (b, p) -> "ב${b.title} ${shownPrice(p, weightUnit)}" }).append('.')
            }
            val rest = candidates.filter { it !== lead }
            if (rest.isNotEmpty()) {
                val also = rest.take(MAX_MORE)
                append(" יש עוד ${if (rest.size == 1) "סוג אחד" else "${rest.size} סוגים"}")
                append(if (rest.size > also.size) ", למשל " else ": ")
                append(also.joinToString("; ") { product(it, weightUnit).removeSuffix(".") }).append('.')
            }
            if (PriceFreshness.isStale(main.index.updatedAtMillis, nowMillis)) append(' ').append(PriceFreshness.label(main.index.updatedAtMillis, nowMillis)).append('.')
        }
    }

    /** The product said first: the household's choice; for an amount, a product whose pack fits it; else the cheapest. */
    private fun lead(candidates: List<BranchProduct>, preferredCode: String?, quantity: Quantity?): BranchProduct {
        preferredCode?.let { c -> candidates.firstOrNull { it.code == c } }?.let { return it }
        if (quantity != null) HouseholdPacks.offers(candidates, null, quantity).firstOrNull { it.fits }?.let { return it.product }
        return candidates.first()
    }

    /** "איפה הכי זול חלב?": the same product (by barcode) across the branches, else each branch's cheapest. */
    private fun where(
        q: Question,
        branches: List<VoicePriceBranch>,
        found: Map<VoicePriceBranch, List<BranchProduct>>,
        preferredCode: String?,
        weightUnit: WeightPriceUnit,
    ): String {
        val having = branches.filter { found[it].orEmpty().isNotEmpty() }
        if (having.isEmpty()) return "לא מצאתי ${q.displayName} במחירים של הסופרים שלכם."
        if (having.size == 1) return "מצאתי ${q.displayName} רק ב${having[0].title}: ${product(lead(found[having[0]].orEmpty(), preferredCode, q.quantity), weightUnit)}"
        // one product, by its barcode, at every branch that sells it
        val reference = lead(found[having[0]].orEmpty(), preferredCode, q.quantity)
        if (!reference.internalCode) {
            val same = branches.mapNotNull { b -> b.index.byCode[reference.code]?.let { b to it } }
            if (same.size >= 2) {
                val sorted = same.sortedBy { (_, p) -> comparable(p) }
                return buildString {
                    append("${spokenName(reference)}${size(reference)?.let { ", $it" }.orEmpty()} הכי זול ב${sorted[0].first.title}: ${shownPrice(sorted[0].second, weightUnit)}.")
                    append(' ').append(sorted.drop(1).take(MAX_OTHER_BRANCHES).joinToString(", ") { (b, p) -> "ב${b.title} ${shownPrice(p, weightUnit)}" }).append('.')
                }
            }
        }
        // different products: compare per kilo or liter, which is what tells cheap from small
        val cheapest = having.map { b -> b to found[b].orEmpty().minBy { comparable(it) } }.sortedBy { (_, p) -> comparable(p) }
        return buildString {
            append("הכי זול ב${cheapest[0].first.title}: ${product(cheapest[0].second, weightUnit)}")
            for ((b, p) in cheapest.drop(1).take(MAX_OTHER_BRANCHES)) append(" ב${b.title}: ").append(product(p, weightUnit))
        }
    }

    /** What makes two products comparable: per kilo or liter when known, else the price itself. */
    private fun comparable(p: BranchProduct): Double = p.pricePerKilo ?: perBase(p)?.let { it * 1000 } ?: p.price

    /** Price per gram or milliliter of a package, from its size; null when its size is not known. */
    private fun perBase(p: BranchProduct): Double? {
        val total = ProductPacks.of(p)?.total ?: return null
        if (total.dimension == Dimension.COUNT || total.baseAmount <= 0) return null
        return p.price / total.baseAmount
    }

    /** One product as said: its name, its size, its price, and its price per kilo or liter ("…, 1 ליטר, 6 שקלים ו-90 אגורות."). */
    fun product(p: BranchProduct, weightUnit: WeightPriceUnit = WeightPriceUnit.KILO): String = buildString {
        append(spokenName(p))
        size(p)?.let { append(", ").append(it) }
        append(", ").append(shownPrice(p, weightUnit))
        unitPrice(p, weightUnit)?.let { append(", ").append(it) }
        append('.')
    }

    /** The price as it applies: per kilo (or 100 g) for what is sold by weight, else the package's price. */
    private fun shownPrice(p: BranchProduct, weightUnit: WeightPriceUnit): String {
        if (!p.soldByWeight) return shekels(p.price)
        val shown = weightUnit.of(p) ?: return "${shekels(p.price)} לפי המחיר שפורסם, בלי שכתוב לאיזו כמות"
        return "${shekels(shown)} ${if (weightUnit == WeightPriceUnit.KILO) "לקילו" else "ל-100 גרם"}"
    }

    /** "כלומר 6 שקלים ו-90 אגורות לליטר": the package's price per kilo or liter, or per piece in a pack of pieces. */
    private fun unitPrice(p: BranchProduct, weightUnit: WeightPriceUnit): String? {
        if (p.soldByWeight) return null
        val pack = ProductPacks.of(p) ?: return null
        val total = pack.total
        if (total == null || total.dimension == Dimension.COUNT) {
            if (pack.pieces < 2) return null
            return "כלומר ${shekels(p.price / pack.pieces)} ליחידה"
        }
        // a package of exactly one kilo or liter says it all
        if (abs(total.baseAmount - 1000.0) < 1e-6) return null
        val per = if (weightUnit == WeightPriceUnit.HUNDRED_GRAMS || total.baseAmount < 1000.0) 100.0 else 1000.0
        val unit = when {
            total.dimension == Dimension.WEIGHT && per == 1000.0 -> "לקילו"
            total.dimension == Dimension.WEIGHT -> "ל-100 גרם"
            per == 1000.0 -> "לליטר"
            else -> "ל-100 מיליליטר"
        }
        return "כלומר ${shekels(p.price / total.baseAmount * per)} $unit"
    }

    /** The size of one package in words ("1 ליטר", "מארז של 30 יחידות", "6 יחידות של 1.5 ליטר"), or "במשקל". */
    fun size(p: BranchProduct): String? {
        if (p.soldByWeight) return "במשקל"
        val pack = ProductPacks.of(p) ?: return null
        return when {
            pack.pieces > 1 && pack.each != null -> "${pack.pieces} יחידות של ${spokenQuantity(pack.each)}"
            pack.pieces > 1 -> "מארז של ${pack.pieces} יחידות"
            pack.each != null -> spokenQuantity(pack.each)
            else -> null
        }?.takeUnless { sizeInName(p, pack) }
    }

    /** The name already says the size ("חלב 3% 1 ליטר"): said once, not twice. */
    private fun sizeInName(p: BranchProduct, pack: Pack): Boolean {
        val name = spokenName(p)
        val each = pack.each ?: return pack.pieces > 1 && Regex("""(?<![\d.])${pack.pieces}(?![\d.])""").containsMatchIn(name) &&
            name.contains("יחידות")
        if (pack.pieces > 1 && !Regex("""(?<![\d.])${pack.pieces}(?![\d.])""").containsMatchIn(name)) return false
        return Regex("""(?<![\d.])${Regex.escape(Quantity.formatNumber(each.amount))}\s*${Regex.escape(spokenUnitWord(each))}""").containsMatchIn(name)
    }

    /** "2 ליטר חלב": what the amount costs, in packages of [p] ("ל-2 ליטר צריך 2 יחידות של 1 ליטר, ביחד …"). */
    private fun cost(p: BranchProduct, q: Quantity, itemName: String): String? {
        val amount = spokenQuantity(q)
        if (p.soldByWeight) {
            val perKilo = p.pricePerKilo ?: return null
            val grams = PieceWeights.gramsPerPiece(itemName)
            val kilos = ListCost.packages(q, true, grams) ?: return null
            // pieces of produce are weighed: what they cost is as near as their usual weight
            if (q.dimension == Dimension.COUNT) {
                val pieces = if (q.unit == QuantityUnit.PIECE) "${Quantity.formatNumber(q.amount)} $itemName" else amount
                return "ל-$pieces, בערך ${spokenKilos(kilos)}: בערך ${shekels(perKilo * kilos)}."
            }
            return "$amount יעלו ${shekels(perKilo * kilos)}."
        }
        val pack = ProductPacks.of(p)
        val n = ListCost.packages(q, false, null, p.piecesPerPack, pack) ?: return null
        val packs = n.roundToLong().toInt().coerceAtLeast(1)
        val inPacks = when {
            pack == null || q.unit == QuantityUnit.PACKAGE -> if (packs == 1) "יחידה אחת" else "$packs יחידות"
            pack.pieces > 1 -> if (packs == 1) "מארז אחד" else "$packs מארזים"
            pack.each != null -> if (packs == 1) "יחידה אחת של ${spokenQuantity(pack.each)}" else "$packs יחידות של ${spokenQuantity(pack.each)}"
            else -> if (packs == 1) "יחידה אחת" else "$packs יחידות"
        }
        // the amount is one package as it is sold: its price was said already
        if (packs == 1 && pack != null && pack.packsIn(q)?.let { abs(it - 1.0) < 1e-6 } == true) return null
        val exact = pack?.packsIn(q)?.let { abs(it - Math.round(it)) < 1e-6 } ?: true
        return "ל-$amount ${if (exact) "צריך" else "צריך לקנות"} $inPacks, ביחד ${shekels(p.price * packs)}."
    }

    /** A running promotion on [p] at the branch, open to every customer; null when none (or not loaded). */
    private fun promotion(p: BranchProduct, promos: BranchPromotions?, nowLocal: String): String? {
        if (promos == null || nowLocal.isBlank()) return null
        val running = promos.byCode[p.code].orEmpty().filter { PromoOffers.usable(it, nowLocal, includeMembers = false) }
        val promo = running.firstOrNull()?.description?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return "יש עליו מבצע: ${speakable(promo)}."
    }

    /** The product's name for speech: units in words ("ק\"ג" → "קילו", "מ\"ל" → "מיליליטר"), extra spaces gone. */
    fun spokenName(p: BranchProduct): String = speakable(p.name)

    private val unitWords: List<Pair<Regex, String>> = listOf(
        Regex("""(?<=\d|\s|^)ק"ג(?![\p{L}])""") to "קילו",
        Regex("""(?<=\d|\s|^)קג(?![\p{L}])""") to "קילו",
        Regex("""(?<=\d|\s|^)מ"ל(?![\p{L}])""") to "מיליליטר",
        Regex("""(?<=\d|\s|^)מל(?![\p{L}])""") to "מיליליטר",
        Regex("""(?<=\d|\s|^)(?:גר'|גר|ג')(?![\p{L}])""") to "גרם",
        Regex("""(?<=\d|\s|^)(?:ל'|ליט')(?![\p{L}])""") to "ליטר",
        Regex("""(?<=\d|\s|^)(?:יח'|יח)(?![\p{L}])""") to "יחידות",
    )

    private fun speakable(text: String): String {
        var t = text.replace('׳', '\'').replace('״', '"')
        // "1.5ליטר" → "1.5 ליטר", so the unit is read as a word
        t = t.replace(Regex("""(\d)(?=[\p{L}"'])"""), "$1 ")
        for ((r, w) in unitWords) t = r.replace(t, w)
        return t.replace(Regex("""\s+"""), " ").trim()
    }

    private fun spokenUnitWord(q: Quantity): String = when (q.unit) {
        QuantityUnit.KILOGRAM -> "קילו"
        QuantityUnit.GRAM -> "גרם"
        QuantityUnit.LITER -> "ליטר"
        QuantityUnit.MILLILITER -> "מיליליטר"
        QuantityUnit.PIECE -> "יחידות"
        QuantityUnit.PACKAGE -> "חבילות"
    }

    /** "1.5 ליטר", "500 גרם", "קילו", "3 יחידות", "יחידה אחת". */
    fun spokenQuantity(q: Quantity): String = when {
        q.unit == QuantityUnit.KILOGRAM && q.amount == 1.0 -> "קילו"
        q.unit == QuantityUnit.LITER && q.amount == 1.0 -> "1 ליטר"
        q.unit == QuantityUnit.PIECE && q.amount == 1.0 -> "יחידה אחת"
        q.unit == QuantityUnit.PACKAGE && q.amount == 1.0 -> "חבילה אחת"
        else -> "${Quantity.formatNumber(q.amount)} ${spokenUnitWord(q)}"
    }

    private fun spokenKilos(kilos: Double): String =
        if (kilos < 1.0) "${Quantity.formatNumber((kilos * 1000 / 10.0).roundToLong() * 10.0)} גרם" else if (kilos == 1.0) "קילו" else "${Quantity.formatNumber(kilos)} קילו"

    /**
     * A price as said aloud, exact to the agora: "6 שקלים ו-90 אגורות", "12 שקלים", "שקל אחד", "90 אגורות". A speech
     * engine reads "6.90 ₪" badly ("שש נקודה תשעים").
     */
    fun shekels(price: Double): String {
        val agorot = (price * 100).roundToLong()
        val whole = agorot / 100
        val cents = agorot % 100
        val main = when (whole) {
            0L -> ""
            1L -> "שקל אחד"
            else -> "$whole שקלים"
        }
        return when {
            cents == 0L -> main.ifEmpty { "0 שקלים" }
            main.isEmpty() -> "$cents אגורות"
            else -> "$main ו-$cents אגורות"
        }
    }

    const val NO_BRANCH = "עוד לא נבחר סופר למחירים, אז אין לי מחירים מדויקים. אפשר לבחור סופר במסך המחירים, ואז לשאול אותי שוב."

    private const val MAX_MORE = 2
    private const val MAX_OTHER_BRANCHES = 3
}
