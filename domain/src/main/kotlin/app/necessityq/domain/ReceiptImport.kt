package app.necessityq.domain

import java.time.LocalDate
import java.time.ZoneId

/**
 * One line of a shopping receipt as the server's reading returned it (functions/src/receipt.ts): the text [rawName] as
 * printed, the generic Hebrew [name] and [variant] the way the list writes them, the amount bought, what it cost, and
 * the supermarket section.
 */
data class ReceiptLine(
    val rawName: String,
    val name: String,
    val variant: String?,
    val amount: Double?,
    /** "piece", "package", "kilogram", "gram", "liter", "milliliter", or null. */
    val unit: String?,
    /** What the line cost in shekels (before any separate discount line); null when unreadable. */
    val lineTotal: Double?,
    /** A [Category] name; the catalogue's category wins when it knows the item. */
    val category: String,
)

/** A whole receipt as read from a photo: the shop, the date (`yyyy-MM-dd`) and the total as printed, and its lines. */
data class ReceiptReading(
    val store: String?,
    val date: String?,
    val total: Double?,
    val lines: List<ReceiptLine>,
    /** How many items the receipt says it has ("85 פריטים"); null when it does not say. A web receipt may show only the first few. */
    val itemCount: Int? = null,
)

/** Why a receipt could not be read, in words for the household ("הגעתם למכסת הקבלות להיום"). */
class ReceiptReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Port: reads a receipt (Gemini, through cloud functions). Throws [ReceiptReadException] when it cannot. */
interface ReceiptReader {
    /** A receipt file: a photo or screenshot (JPEG, the default), or the receipt's own PDF (`application/pdf`). */
    suspend fun read(householdId: String, bytes: ByteArray, mimeType: String = "image/jpeg"): ReceiptReading

    /** The digital receipt behind a link from an SMS ([ReceiptLinks.find]); the server downloads it. */
    suspend fun readLink(householdId: String, url: String): ReceiptReading
}

/**
 * Links to digital receipts that the server can read. The SMS a supermarket sends carries one
 * (`https://digi.rami-levy.co.il/…`); it may be shared or pasted inside a longer text, so the link is found in it.
 * The server checks the address again and fetches only these hosts.
 */
object ReceiptLinks {
    /** Keep in step with ALLOWED_HOSTS in functions/src/receiptLink.ts, and the host in the manifest's intent filter. */
    val hosts = listOf("digi.rami-levy.co.il")

    private val candidate = Regex("https?://[^\\s<>\"'()]+", RegexOption.IGNORE_CASE)

    /** The first receipt link in [text] (a pasted link, or a shared SMS), or null. Never a link with a login or a port. */
    fun find(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return candidate.findAll(text).map { it.value.trimEnd('.', ',', ';', ':', '!', '?', '"', '\u200f', '\u200e') }.firstOrNull { link ->
            val uri = runCatching { java.net.URI(link) }.getOrNull() ?: return@firstOrNull false
            uri.userInfo == null && (uri.port == -1 || uri.port == 443 || uri.port == 80) &&
                uri.host?.lowercase() in hosts && !uri.path.isNullOrEmpty() && uri.path != "/"
        }
    }
}

/** What a confirmed receipt did: purchases [recorded], of which [checkedOff] were lines on the list. */
data class ReceiptImported(val recorded: Int, val checkedOff: Int)

/** A product from a receipt, as the household sees it before it joins the purchase history. */
data class ReceiptItem(
    val identity: ItemIdentity,
    val quantity: Quantity,
    /** The line as printed on the receipt (shown so a wrong match can be recognised). */
    val rawName: String,
    /** Shekels paid for it (the lines of the same product added up); null when not readable. */
    val price: Double?,
)

/**
 * A receipt photo becomes purchases: every product line is matched to the item the list already knows (the same
 * identity as typed text, so a brand is dropped and "עגבניה" is "עגבניות"), and recorded as bought on the receipt's
 * day. That is all the suggestions need: the rhythm and the usual amounts are measured from purchases, so the list
 * learns from a receipt the way it learns from checking items off in the shop.
 *
 * Recording is idempotent: the purchase ids come from the receipt (day and total) and the item, so photographing
 * the same receipt twice records it once.
 */
object ReceiptImport {
    /** Lines that are not products: discounts, bags, deposits, totals, delivery. */
    private val notAProduct = Regex("הנחה|הנחת|פיקדון|שקית|שקיות|סה.?כ|מע.?מ|עיגול|משלוח|דמי ")

    /** A receipt older than this is taken as misread (a wrong year): its products count as bought now. */
    private const val MAX_AGE_DAYS = 400L

    private val units = mapOf(
        "piece" to QuantityUnit.PIECE, "package" to QuantityUnit.PACKAGE,
        "kilogram" to QuantityUnit.KILOGRAM, "gram" to QuantityUnit.GRAM,
        "liter" to QuantityUnit.LITER, "milliliter" to QuantityUnit.MILLILITER,
    )

    /**
     * How many items of the receipt were not read, when it is more than a few (the receipt counts bags and deposits that
     * are not products, so a small gap is normal). A web receipt that shows only the first items says "הצגת עוד N פריטים":
     * the household is told, so a partial receipt is not taken for the whole.
     */
    fun unreadItems(reading: ReceiptReading): Int {
        val count = reading.itemCount ?: return 0
        val missing = count - reading.lines.size
        return if (missing > maxOf(3, count / 10)) missing else 0
    }

    /** The product lines of the reading as list items; the same product on several lines is one item, amounts added. */
    fun items(reading: ReceiptReading): List<ReceiptItem> {
        val byId = LinkedHashMap<String, ReceiptItem>()
        for (line in reading.lines) {
            if (notAProduct.containsMatchIn(line.rawName) || notAProduct.containsMatchIn(line.name)) continue
            if (line.lineTotal != null && line.lineTotal < 0) continue
            val text = listOfNotNull(line.name, line.variant).joinToString(" ").trim()
            if (text.isBlank()) continue
            val identity = ItemIdentity.fromText(text).let { id ->
                if (id.category != Category.OTHER) id
                else id.copy(category = Category.entries.firstOrNull { it.name == line.category } ?: Category.OTHER)
            }
            val quantity = line.amount?.takeIf { it > 0 && it.isFinite() }
                ?.let { Quantity(it, units[line.unit] ?: QuantityUnit.PIECE) }
                ?.let { PackSizes.asPieces(line.name, line.variant, it) }
                ?: Quantity.pieces(1)
            val price = line.lineTotal?.takeIf { it >= 0 && it.isFinite() }
            val item = ReceiptItem(identity, quantity, line.rawName.ifBlank { line.name }, price)
            val earlier = byId[identity.id]
            byId[identity.id] = if (earlier == null) item else earlier.copy(
                quantity = (earlier.quantity + item.quantity) ?: earlier.quantity,
                price = if (earlier.price == null && item.price == null) null else (earlier.price ?: 0.0) + (item.price ?: 0.0),
            )
        }
        return byId.values.toList()
    }

    /**
     * The day to record: the receipt's, when it reads as a real day in the past year; otherwise [nowMillis]. A date in
     * the future (a misread) is also now. Noon, Israel time, so it is the same day whatever the phone's zone.
     */
    fun boughtAt(date: String?, nowMillis: Long, zone: ZoneId = ZoneId.of("Asia/Jerusalem")): Long {
        val day = runCatching { LocalDate.parse(date?.trim()) }.getOrNull() ?: return nowMillis
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (day.isAfter(today) || day.isBefore(today.minusDays(MAX_AGE_DAYS))) return nowMillis
        return if (day == today) nowMillis else day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    /**
     * What identifies this receipt: its day and total (printed on every receipt), else the products on it. Two
     * readings of the same photo agree on these even when the model words a product differently.
     */
    fun receiptKey(reading: ReceiptReading, items: List<ReceiptItem>): String {
        val date = reading.date?.trim().orEmpty()
        val total = reading.total
        val basis = if (date.isNotEmpty() && total != null && total > 0) "$date|${Quantity.formatNumber(total)}"
        else items.map { it.identity.id }.sorted().joinToString("|")
        return (basis.hashCode().toUInt()).toString(36)
    }

    /** The [chosen] items as purchases made by [userId] on the receipt's day. */
    fun purchases(
        reading: ReceiptReading,
        chosen: List<ReceiptItem>,
        userId: String,
        nowMillis: Long,
        householdPeople: Double? = null,
    ): List<Purchase> {
        val key = receiptKey(reading, items(reading))
        val at = boughtAt(reading.date, nowMillis)
        return chosen.map { item ->
            Purchase(
                id = "$PURCHASE_PREFIX${key}_${item.identity.id.replace('/', '_')}",
                itemId = item.identity.id,
                name = item.identity.name,
                variant = item.identity.variant,
                category = item.identity.category,
                quantity = item.quantity,
                boughtAtMillis = at,
                boughtBy = userId,
                lineId = null,
                householdPeople = householdPeople?.takeIf { it > 0 },
                paid = item.price?.takeIf { it > 0 },
                paidStore = reading.store?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    /**
     * The list lines the receipt shows were bought: a line still needed whose item is one of the [purchases], added
     * by the end of the receipt's day (a line added after the receipt is a new need, not this shopping). One line per
     * item: the oldest. Item id → line.
     */
    fun linesBought(purchases: List<Purchase>, lines: List<ListLine>, zone: ZoneId = ZoneId.of("Asia/Jerusalem")): Map<String, ListLine> {
        val out = LinkedHashMap<String, ListLine>()
        for (p in purchases) {
            val endOfDay = java.time.Instant.ofEpochMilli(p.boughtAtMillis).atZone(zone).toLocalDate()
                .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            lines.filter { it.itemId == p.itemId && it.status == LineStatus.NEEDED && it.addedAtMillis < endOfDay }
                .minByOrNull { it.addedAtMillis }
                ?.let { out[p.itemId] = it }
        }
        return out
    }

    const val PURCHASE_PREFIX = "p_rcpt_"
}
