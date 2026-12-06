package app.necessityq.platform

import app.necessityq.domain.ExternalProduct
import app.necessityq.domain.OpenFoodFacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** What a barcode that is in no price file is, from Open Food Facts (only the barcode is sent). */
object ProductLookup {
    private const val MAX_BYTES = 200_000

    /** The product, or null when the database does not know it or cannot be reached. */
    suspend fun byBarcode(code: String): ExternalProduct? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = (URL(OpenFoodFacts.url(code)).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                // the database asks clients to name themselves
                setRequestProperty("User-Agent", "necessityQ-android/1.0")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (connection.responseCode != 200) return@runCatching null
                val text = connection.inputStream.use { String(it.readNBytesCompat(MAX_BYTES), Charsets.UTF_8) }
                OpenFoodFacts.parse(text)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < max) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
