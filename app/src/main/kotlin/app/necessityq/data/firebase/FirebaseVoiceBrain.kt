package app.necessityq.data.firebase

import app.necessityq.domain.InterpretedItem
import app.necessityq.domain.VoiceAction
import app.necessityq.domain.VoiceBrain
import app.necessityq.domain.VoiceExchange
import app.necessityq.domain.VoiceListLine
import app.necessityq.domain.VoiceTurn
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The voice assistant's understanding of what the phone could not follow, through the `voiceAssistant` cloud function
 * (Gemini, see firebase/functions/src/voice.ts). Null when it could not ask: offline, too slow, or the daily limit.
 */
class FirebaseVoiceBrain(private val functions: FirebaseFunctions) : VoiceBrain {
    override suspend fun understand(
        householdId: String,
        sentence: String,
        list: List<VoiceListLine>,
        history: List<VoiceExchange>,
        people: Double,
    ): VoiceTurn? {
        val args = buildMap<String, Any> {
            put("householdId", householdId)
            put("sentence", sentence)
            put("list", list.map { l ->
                buildMap<String, Any> {
                    put("name", l.name)
                    l.amount?.let { put("amount", it) }
                    put("bought", l.bought)
                    put("missing", l.missing)
                }
            })
            put("history", history.map { mapOf("said" to it.said, "answer" to it.answer) })
            if (people > 0) put("people", people)
        }
        val result = withTimeoutOrNull(TIMEOUT_MS) { functions.getHttpsCallable("voiceAssistant").call(args).await() } ?: return null
        val data = result.data as? Map<*, *> ?: return null
        val actions = (data["actions"] as? List<*>).orEmpty().mapNotNull { raw ->
            val a = raw as? Map<*, *> ?: return@mapNotNull null
            val kind = when (a["kind"]) {
                "add" -> VoiceAction.Kind.ADD
                "bought" -> VoiceAction.Kind.BOUGHT
                "remove" -> VoiceAction.Kind.REMOVE
                "missing" -> VoiceAction.Kind.MISSING
                else -> return@mapNotNull null
            }
            val item = a["item"] as? Map<*, *> ?: return@mapNotNull null
            val name = (item["name"] as? String)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            VoiceAction(
                kind,
                InterpretedItem(
                    name = name,
                    variant = (item["variant"] as? String)?.trim()?.ifEmpty { null },
                    amount = (item["amount"] as? Number)?.toDouble(),
                    unit = item["unit"] as? String,
                    category = (item["category"] as? String) ?: "OTHER",
                ),
            )
        }
        return VoiceTurn(actions, (data["reply"] as? String).orEmpty(), data["end"] == true)
    }

    private companion object {
        /** A spoken answer that takes longer than this is not a conversation any more. */
        const val TIMEOUT_MS = 15_000L
    }
}
