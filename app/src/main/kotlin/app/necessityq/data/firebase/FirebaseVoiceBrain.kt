package app.necessityq.data.firebase

import app.necessityq.domain.InterpretedItem
import app.necessityq.domain.VoiceAction
import app.necessityq.domain.VoiceBrain
import app.necessityq.domain.VoiceBrainProblem
import app.necessityq.domain.VoiceBrainUnavailable
import app.necessityq.domain.VoiceExchange
import app.necessityq.domain.VoiceState
import app.necessityq.domain.VoiceTurn
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.FirebaseFunctionsException.Code
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The voice assistant's understanding of what the phone could not follow, through the `voiceAssistant` cloud function
 * (Gemini, see firebase/functions/src/voice.ts). Throws [VoiceBrainUnavailable] with the reason when it could not ask
 * (offline, too slow, the daily limit, not set up), so the assistant says what is wrong (#125).
 */
class FirebaseVoiceBrain(private val functions: FirebaseFunctions) : VoiceBrain {
    override suspend fun understand(
        householdId: String,
        sentence: String,
        state: VoiceState,
        history: List<VoiceExchange>,
        people: Double,
    ): VoiceTurn? {
        val args = buildMap<String, Any> {
            put("householdId", householdId)
            put("sentence", sentence)
            put("shopping", state.shopping)
            put("precise", state.precise)
            put("chatty", state.chatty)
            put("settings", state.settings.map { mapOf("key" to it.key, "label" to it.label, "on" to it.on, "about" to it.about) })
            put("recipes", state.recipes)
            put("list", state.list.map { l ->
                buildMap<String, Any> {
                    put("name", l.name)
                    l.amount?.let { put("amount", it) }
                    put("bought", l.bought)
                    put("missing", l.missing)
                    put("category", l.category)
                }
            })
            fun products(list: List<app.necessityq.domain.VoiceProduct>) = list.map { p ->
                buildMap<String, Any> {
                    put("name", p.name)
                    p.amount?.let { put("amount", it) }
                }
            }
            put("usual", products(state.usual))
            put("due", products(state.due))
            put("history", history.map { mapOf("said" to it.said, "answer" to it.answer) })
            if (people > 0) put("people", people)
        }
        val callable = functions.getHttpsCallable("voiceAssistant").apply { setTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        val result = try {
            withTimeoutOrNull(TIMEOUT_MS) { callable.call(args).await() }
                ?: throw VoiceBrainUnavailable(VoiceBrainProblem.SLOW)
        } catch (e: VoiceBrainUnavailable) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val problem = problemOf(e)
            // what is not the household's own state (offline, the limit) is a failure worth knowing about
            if (problem == VoiceBrainProblem.FAILED || problem == VoiceBrainProblem.NOT_SET_UP) {
                app.necessityq.platform.CrashReport.record(e)
            }
            throw VoiceBrainUnavailable(problem, e)
        }
        val data = result.data as? Map<*, *> ?: return null
        val actions = (data["actions"] as? List<*>).orEmpty().mapNotNull { raw ->
            val a = raw as? Map<*, *> ?: return@mapNotNull null
            val kind = when (a["kind"]) {
                "add" -> VoiceAction.Kind.ADD
                "bought" -> VoiceAction.Kind.BOUGHT
                "remove" -> VoiceAction.Kind.REMOVE
                "missing" -> VoiceAction.Kind.MISSING
                "quantity" -> VoiceAction.Kind.QUANTITY
                "note" -> VoiceAction.Kind.NOTE
                "favorite" -> VoiceAction.Kind.FAVORITE
                "unfavorite" -> VoiceAction.Kind.UNFAVORITE
                "reopen" -> VoiceAction.Kind.REOPEN
                "start_shopping" -> VoiceAction.Kind.START_SHOPPING
                "finish_shopping" -> VoiceAction.Kind.FINISH_SHOPPING
                "clear_bought" -> VoiceAction.Kind.CLEAR_BOUGHT
                "clear_list" -> VoiceAction.Kind.CLEAR_LIST
                "open" -> VoiceAction.Kind.OPEN
                "recipe" -> VoiceAction.Kind.RECIPE
                "setting_on" -> VoiceAction.Kind.SETTING_ON
                "setting_off" -> VoiceAction.Kind.SETTING_OFF
                "voice" -> VoiceAction.Kind.VOICE
                "price" -> VoiceAction.Kind.PRICE
                else -> return@mapNotNull null
            }
            val item = a["item"] as? Map<*, *> ?: return@mapNotNull null
            val name = (item["name"] as? String)?.trim().orEmpty()
            val text = (a["text"] as? String)?.trim()?.ifEmpty { null }
            // a product action needs the product; an app action (a screen, a trip) needs none
            val itemKind = kind in setOf(
                VoiceAction.Kind.ADD, VoiceAction.Kind.BOUGHT, VoiceAction.Kind.REMOVE, VoiceAction.Kind.MISSING,
                VoiceAction.Kind.QUANTITY, VoiceAction.Kind.NOTE, VoiceAction.Kind.FAVORITE,
                VoiceAction.Kind.UNFAVORITE, VoiceAction.Kind.REOPEN, VoiceAction.Kind.PRICE,
            )
            if (itemKind && name.isEmpty()) return@mapNotNull null
            VoiceAction(
                kind,
                InterpretedItem(
                    name = name,
                    variant = (item["variant"] as? String)?.trim()?.ifEmpty { null },
                    amount = (item["amount"] as? Number)?.toDouble(),
                    unit = item["unit"] as? String,
                    category = (item["category"] as? String) ?: "OTHER",
                ),
                text,
            )
        }
        return VoiceTurn(actions, (data["reply"] as? String).orEmpty(), data["end"] == true, ignored = data["ignored"] == true)
    }

    private companion object {
        /**
         * A spoken answer that takes longer than this is not a conversation any more. Room for a cold start of the
         * function and one retry on a busy model; 15 seconds was too short (#125).
         */
        const val TIMEOUT_MS = 30_000L

        fun problemOf(e: Throwable): VoiceBrainProblem {
            if (e is IOException || e.cause is IOException) return VoiceBrainProblem.OFFLINE
            val code = (e as? FirebaseFunctionsException)?.code ?: return VoiceBrainProblem.FAILED
            return when (code) {
                Code.DEADLINE_EXCEEDED -> VoiceBrainProblem.SLOW
                Code.RESOURCE_EXHAUSTED -> VoiceBrainProblem.LIMIT
                Code.FAILED_PRECONDITION, Code.NOT_FOUND -> VoiceBrainProblem.NOT_SET_UP
                Code.UNAUTHENTICATED -> VoiceBrainProblem.NOT_SIGNED_IN
                Code.PERMISSION_DENIED -> VoiceBrainProblem.NOT_MEMBER
                else -> VoiceBrainProblem.FAILED
            }
        }
    }
}
