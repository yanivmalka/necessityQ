package app.necessityq.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** One message of the conversation with the voice assistant: said by me ([mine]) or answered, at [at] (epoch ms). */
data class VoiceChatEntry(val mine: Boolean, val text: String, val at: Long)

/**
 * The conversation with the voice assistant as a chat that stays (on the phone, per household): kept between
 * conversations and app starts, the oldest dropped past [MAX], and shown by day ("היום", "אתמול", "יום שלישי", "3.12").
 */
object VoiceChatLog {
    /** Messages kept; older ones are dropped. */
    const val MAX = 400

    fun encode(entries: List<VoiceChatEntry>): String = JsonArray(
        trim(entries).map {
            JsonObject(mapOf("m" to JsonPrimitive(it.mine), "t" to JsonPrimitive(it.text), "a" to JsonPrimitive(it.at)))
        },
    ).toString()

    /** The saved chat; empty when there is none or it can't be read. */
    fun decode(text: String?): List<VoiceChatEntry> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching {
            Json.parseToJsonElement(text).jsonArray.mapNotNull { e ->
                val o = e.jsonObject
                val t = o["t"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                VoiceChatEntry(o["m"]?.jsonPrimitive?.boolean ?: false, t, o["a"]?.jsonPrimitive?.long ?: 0L)
            }
        }.getOrDefault(emptyList())
    }

    fun trim(entries: List<VoiceChatEntry>): List<VoiceChatEntry> = if (entries.size > MAX) entries.takeLast(MAX) else entries

    private val days = listOf("שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת", "ראשון")
    private val date = DateTimeFormatter.ofPattern("d.M.yyyy")
    private val dateThisYear = DateTimeFormatter.ofPattern("d.M")

    /** The day [at] was, as the chat shows it above that day's messages. */
    fun dayLabel(at: Long, now: Long, zone: ZoneId): String {
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val ago = ChronoUnit.DAYS.between(day, today)
        return when {
            ago == 0L -> "היום"
            ago == 1L -> "אתמול"
            ago in 2..6 -> "יום ${days[day.dayOfWeek.value - 1]}"
            day.year == today.year -> day.format(dateThisYear)
            else -> day.format(date)
        }
    }

    /** True when [at] starts a new day after [before] (null: the first message), so a day label goes above it. */
    fun newDay(before: Long?, at: Long, zone: ZoneId): Boolean =
        before == null || dayOf(before, zone) != dayOf(at, zone)

    private fun dayOf(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
}
