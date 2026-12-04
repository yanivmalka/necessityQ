package app.necessityq.data.firebase

import android.util.Base64
import app.necessityq.domain.ReceiptLine
import app.necessityq.domain.ReceiptReadException
import app.necessityq.domain.ReceiptReader
import app.necessityq.domain.ReceiptReading
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads a photo of a receipt through the `readReceipt` cloud function (Gemini, see firebase/functions/src/receipt.ts).
 * The picture is sent once and not kept. Throws a [ReceiptReadException] whose message says why it could not.
 */
class FirebaseReceiptReader(private val functions: FirebaseFunctions) : ReceiptReader {
    override suspend fun read(householdId: String, bytes: ByteArray, mimeType: String): ReceiptReading = call(
        "readReceipt",
        mapOf(
            "householdId" to householdId,
            "image" to Base64.encodeToString(bytes, Base64.NO_WRAP),
            "mimeType" to mimeType,
        ),
    )

    override suspend fun readLink(householdId: String, url: String): ReceiptReading = call(
        "readReceiptLink",
        mapOf("householdId" to householdId, "url" to url),
    )

    private suspend fun call(function: String, args: Map<String, Any>): ReceiptReading {
        val reply = try {
            withTimeoutOrNull(TIMEOUT_MS) { functions.getHttpsCallable(function).call(args).await() }
        } catch (e: FirebaseFunctionsException) {
            throw ReceiptReadException(
                when (e.code) {
                    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> "הגעתם למכסת הקבלות להיום. אפשר שוב מחר."
                    FirebaseFunctionsException.Code.UNAUTHENTICATED -> "צריך להיכנס לחשבון כדי לקרוא קבלה."
                    FirebaseFunctionsException.Code.PERMISSION_DENIED -> "הקבלה נקראת רק בתוך בית משותף."
                    FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> "הקריאה לקחה יותר מדי זמן. נסו שוב."
                    // the server says why a link could not be read (expired, empty page, not a supported provider)
                    FirebaseFunctionsException.Code.FAILED_PRECONDITION, FirebaseFunctionsException.Code.INVALID_ARGUMENT ->
                        e.message?.takeIf { it.any { c -> c in '\u0590'..'\u05FF' } } ?: "לא ניתן לקרוא את הקישור הזה."
                    FirebaseFunctionsException.Code.UNAVAILABLE -> "קריאת הקבלה לא זמינה כרגע (אין חיבור או שהשירות עמוס). נסו שוב בעוד רגע."
                    else -> "קריאת הקבלה נכשלה" + (e.message?.let { ": $it" } ?: "")
                },
                e,
            )
        } catch (e: java.io.IOException) {
            throw ReceiptReadException("אין חיבור לאינטרנט. הקבלה נקראת בשרת, ולכן צריך חיבור.", e)
        } ?: throw ReceiptReadException("הקריאה לקחה יותר מדי זמן. נסו שוב.")
        val data = reply.data as? Map<*, *> ?: throw ReceiptReadException("התשובה מהשרת לא הובנה")
        val lines = (data["lines"] as? List<*>).orEmpty().mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val name = (m["name"] as? String)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            ReceiptLine(
                rawName = (m["rawName"] as? String)?.trim().orEmpty().ifEmpty { name },
                name = name,
                variant = (m["variant"] as? String)?.trim()?.ifEmpty { null },
                amount = (m["amount"] as? Number)?.toDouble(),
                unit = m["unit"] as? String,
                lineTotal = (m["lineTotal"] as? Number)?.toDouble(),
                category = (m["category"] as? String) ?: "OTHER",
            )
        }
        return ReceiptReading(
            store = (data["store"] as? String)?.trim()?.ifEmpty { null },
            date = (data["date"] as? String)?.trim()?.ifEmpty { null },
            total = (data["total"] as? Number)?.toDouble(),
            itemCount = (data["itemCount"] as? Number)?.toInt()?.takeIf { it > 0 },
            lines = lines,
        )
    }

    private companion object {
        /** The server waits up to 120 seconds (retries when the model is busy); longer than this, the user tries again. */
        const val TIMEOUT_MS = 100_000L
    }
}
