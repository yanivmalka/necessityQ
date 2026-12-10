package app.necessityq.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.necessityq.domain.VoiceChange
import app.necessityq.domain.VoiceChatLog
import app.necessityq.domain.VoiceHearing
import app.necessityq.domain.VoiceReplies
import app.necessityq.domain.SpeechEnd
import app.necessityq.ui.icons.Icons
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume

/** What the ear brought back from one turn of listening. */
private sealed interface Heard {
    data class Said(val guesses: List<String>) : Heard
    data object Silence : Heard
    /**
     * Listening failed. [retry]: a passing fault of the phone's recognition (busy, a dropped connection), tried
     * again by itself before the household is told anything; [message] is said only when it keeps failing.
     */
    data class Failed(val message: String, val retry: Boolean = false) : Heard
}

/**
 * The assistant's ear: the phone's speech recognition (Hebrew) inside the app, so a conversation goes on without the
 * system's dialog each turn. Needs the microphone permission; without it, [VoiceAssistantSheet] uses the system dialog.
 *
 * When a sentence is over is decided here ([SpeechEnd]), not left to the recognition alone: on some phones, with a
 * little noise in the room, it never ends a sentence by itself, and a tap was needed after each one. And it never
 * hangs: past the quiet, what was heard so far is the answer even when the recognition does not send its result.
 */
private class VoiceEar(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    /** Ends the sentence being listened to, if there is one. */
    private var ending: (() -> Unit)? = null
    /** The recognizer failed and is not to be used again: the next sentence gets a new one. */
    private var stale = false
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Listens for one sentence; [onPartial] gets the words as they are heard, [onLevel] the loudness. Main thread. */
    suspend fun listen(hints: List<String>, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): Heard = suspendCancellableCoroutine { cont ->
        if (stale) destroy()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        val end = SpeechEnd()
        var endNowRef: (() -> Unit)? = null
        val endThis: () -> Unit = { endNowRef?.invoke() }
        var stopping = false
        fun finish(heard: Heard) {
            if (!cont.isActive) return
            main.removeCallbacksAndMessages(TICK)
            if (ending === endThis) ending = null
            cont.resume(heard)
        }
        /** What was heard so far, as the answer, when the recognition gives nothing better. */
        fun soFar(): Heard = end.heard.takeIf { it.isNotBlank() }?.let { Heard.Said(listOf(it)) } ?: Heard.Silence
        /** The sentence is over: the recognition is asked for its result, and what was heard is used if none comes. */
        fun endNow() {
            if (stopping || !cont.isActive) return
            stopping = true
            recognizer?.stopListening()
            main.postAtTime({
                // no result: the recognition is stopped, so a late one is not taken for the next sentence
                if (cont.isActive) recognizer?.cancel()
                finish(soFar())
            }, TICK, SystemClock.uptimeMillis() + RESULT_WAIT_MS)
        }
        endNowRef = ::endNow
        ending = endThis
        fun tick() {
            if (!cont.isActive) return
            val now = SystemClock.uptimeMillis()
            when {
                stopping -> Unit
                else -> when (end.decide(now)) {
                    SpeechEnd.Decision.LISTEN -> Unit
                    SpeechEnd.Decision.END -> endNow()
                    SpeechEnd.Decision.NOTHING -> {
                        stopping = true
                        recognizer?.cancel()
                        finish(Heard.Silence)
                    }
                }
            }
            if (!stopping) main.postAtTime({ tick() }, TICK, SystemClock.uptimeMillis() + TICK_MS)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = end.sound(SystemClock.uptimeMillis())
            override fun onRmsChanged(rmsdB: Float) = onLevel(rmsdB)
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let {
                        end.partial(it, SystemClock.uptimeMillis())
                        onPartial(it)
                    }
            }
            override fun onResults(results: Bundle?) {
                val heard = heardOf(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
                finish(if (heard is Heard.Silence) soFar() else heard)
            }
            override fun onError(error: Int) {
                // words were heard before the fault: they are the answer, not lost
                if (end.heard.isNotBlank() && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) return finish(soFar())
                finish(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Heard.Silence
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Heard.Failed("כדי לדבר עם העוזר צריך הרשאת מיקרופון.")
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                            Heard.Failed("זיהוי הדיבור צריך חיבור לאינטרנט.", retry = true)
                        else -> {
                            // busy or stuck: a new recognizer next time
                            stale = true
                            Heard.Failed("זיהוי הדיבור נעצר. נגיעה במיקרופון כדי לנסות שוב.", retry = true)
                        }
                    },
                )
            }
        })
        end.start(SystemClock.uptimeMillis())
        val intent = recognizeIntent(prompt = null, hints).apply {
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // a pause between products is not the end: the app ends the sentence ([SpeechEnd]), not the recognition
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SpeechEnd.JOINING_QUIET_MS + 1_000)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SpeechEnd.JOINING_QUIET_MS + 1_000)
        }
        try {
            r.startListening(intent)
        } catch (_: Exception) {
            stale = true
            finish(Heard.Failed("זיהוי הדיבור נעצר. נגיעה במיקרופון כדי לנסות שוב.", retry = true))
        }
        main.postAtTime({ tick() }, TICK, SystemClock.uptimeMillis() + TICK_MS)
        cont.invokeOnCancellation { main.post { main.removeCallbacksAndMessages(TICK); recognizer?.cancel() } }
    }

    /** Ends the sentence now: what was heard so far is the answer. */
    fun stop() {
        main.post { ending?.invoke() ?: recognizer?.stopListening() }
    }

    fun destroy() {
        main.removeCallbacksAndMessages(TICK)
        stale = false
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private companion object {
        val TICK = Any()
        const val TICK_MS = 150L
        /** After the sentence is over, how long the recognition's own result is awaited before what was heard is used. */
        const val RESULT_WAIT_MS = 1_500L
    }
}

/**
 * The speech recognition request: Hebrew, free speech, a few guesses to choose from ([VoiceHearing.best]), and from
 * Android 13 the words to expect ([hints]: the household's items and the catalogue's), where the recognition takes them.
 */
private fun recognizeIntent(prompt: String?, hints: List<String>) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "he-IL")
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, VoiceHearing.GUESSES)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hints.isNotEmpty()) {
        putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints))
    }
    if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
}

/** The guesses that were heard, or silence when there are none. */
private fun heardOf(guesses: List<String>?): Heard {
    val said = guesses.orEmpty().map { it.trim() }.filter { it.isNotBlank() }
    return if (said.isEmpty()) Heard.Silence else Heard.Said(said)
}

/** The assistant's voice: the phone's text-to-speech in Hebrew. Says nothing when the phone has no Hebrew voice. */
private class VoiceMouth(context: Context, private var rate: Float) {
    private val ready = CompletableDeferred<Boolean>()
    private var speaking: CompletableDeferred<Unit>? = null
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS && tts.setLanguage(Locale.forLanguageTag("he-IL")).let {
                it != TextToSpeech.LANG_MISSING_DATA && it != TextToSpeech.LANG_NOT_SUPPORTED
            }
            // the app's own pace: left alone, some phones speak Hebrew about twice as fast as is comfortable
            if (ok) tts.setSpeechRate(rate)
            ready.complete(ok)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { speaking?.complete(Unit) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { speaking?.complete(Unit) }
            override fun onError(utteranceId: String?, errorCode: Int) { speaking?.complete(Unit) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { speaking?.complete(Unit) }
        })
    }

    /** False once known that the phone can't speak Hebrew. */
    suspend fun canSpeak(): Boolean = withTimeoutOrNull(3_000) { ready.await() } ?: false

    /** Says [text] and returns when it was said (or stopped). */
    suspend fun say(text: String) {
        if (!canSpeak()) return
        val done = CompletableDeferred<Unit>()
        speaking?.complete(Unit)
        speaking = done
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice-${System.nanoTime()}")
        // the voice's own "done" can fail to come: past the time the words take, the assistant goes on
        withTimeoutOrNull(3_000 + (text.length * 120 / rate.coerceAtLeast(0.3f)).toLong()) { done.await() }
    }

    /** Speaks at [rate] from the next sentence on. */
    fun setRate(rate: Float) {
        this.rate = rate
        if (ready.isCompleted) tts.setSpeechRate(rate)
    }

    fun stop() {
        tts.stop()
        speaking?.complete(Unit)
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}

/**
 * Holds the audio focus for as long as the assistant is open: a music or video app playing in the background pauses
 * (a passing loss of focus), and plays on when [release] hands the focus back. The phone's speech recognition and
 * voice may take the focus for a moment meanwhile; it comes back here, so the music stays paused until the end.
 */
private class MusicPause(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener { }
        .build()

    init {
        runCatching { audio.requestAudioFocus(request) }
    }

    fun release() {
        runCatching { audio.abandonAudioFocusRequest(request) }
    }
}

private enum class Phase { LISTENING, THINKING, SPEAKING, PAUSED }

/** What the assistant does now, in two or three words: so it is plain whose turn it is to speak. */
private fun phaseTitle(phase: Phase): String = when (phase) {
    Phase.LISTENING -> "מקשיב, אפשר לדבר"
    Phase.THINKING -> "רגע, חושב…"
    Phase.SPEAKING -> "עונה…"
    Phase.PAUSED -> "ממתין. נגיעה בעגלה כדי להמשיך"
}

/** One message of the voice conversation: what I said ([mine]) or what the assistant answered, and when (epoch ms). */
data class Bubble(val mine: Boolean, val text: String, val at: Long = System.currentTimeMillis())

/** Without a word for this long, listening pauses (a tap on the microphone goes on): a run of products needs no tap. */
private const val LISTEN_IDLE_MS = 2 * 60 * 1000L

/** Passing faults of the speech recognition tried again in a row, before the household is told. */
private const val RETRIES = 3

/**
 * A conversation with the voice assistant, shown as a chat that stays: it listens, does what was asked on the list,
 * answers aloud, and listens again, so products can be said one after another without a tap, until "זהו" or
 * [LISTEN_IDLE_MS] without a word (then a tap on the microphone goes on). What the phone did not follow
 * is understood by the model ([AppViewModel.voiceRespond]). [systemDialog]: no microphone permission, so each turn
 * uses the system's speech dialog instead of listening in the app.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun VoiceAssistantSheet(vm: AppViewModel, systemDialog: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    // the conversation lives in the view model: closing the assistant does not forget it (#125)
    var session by remember { mutableStateOf(vm.voiceSession()) }
    val current = session
    if (current == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val conversation = current.conversation
    val ear = remember { VoiceEar(context) }
    var speed by remember { mutableStateOf(vm.voiceAssistantSpeed) }
    val mouth = remember { VoiceMouth(context, speed.rate) }
    DisposableEffect(Unit) { onDispose { ear.destroy(); mouth.shutdown() } }
    // music playing in the background pauses while the assistant is open, and goes on when it closes
    DisposableEffect(Unit) {
        val hush = MusicPause(context)
        onDispose { hush.release() }
    }
    val inApp = !systemDialog && ear.available

    val bubbles = current.bubbles
    var phase by remember { mutableStateOf(Phase.LISTENING) }
    var partial by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var speaks by remember { mutableStateOf(vm.voiceAssistantSpeaks) }
    val precise by vm.voiceAssistantPreciseState.collectAsStateWithLifecycle()
    val chatty by vm.voiceAssistantChattyState.collectAsStateWithLifecycle()
    // off: only the cart on the screen; the conversation goes on, and is kept and saved, all the same
    val showChat by vm.voiceAssistantChat.collectAsStateWithLifecycle()
    var canUndo by remember(conversation) { mutableStateOf(conversation.canUndo) }
    var mute by remember { mutableStateOf(false) }
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }
    val dialogResult = remember { Channel<Heard>(Channel.CONFLATED) }
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }

    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        } else null
        dialogResult.trySend(heardOf(text))
    }

    suspend fun listenOnce(): Heard = if (inApp) {
        ear.listen(conversation.hearingHints(), onPartial = { partial = it }, onLevel = { level = it })
    } else {
        try {
            dialog.launch(recognizeIntent(prompt = "אפשר לדבר. למשל: תוסיף חלב ושני לחמים", conversation.hearingHints()))
            dialogResult.receive()
        } catch (_: ActivityNotFoundException) {
            Heard.Failed("זיהוי דיבור לא זמין במכשיר הזה.")
        }
    }

    /** True when the conversation ended with this answer. */
    suspend fun answer(sentence: String): Boolean {
        bubbles += Bubble(mine = true, text = sentence)
        partial = ""
        phase = Phase.THINKING
        val reply = vm.voiceRespond(conversation, sentence)
        canUndo = reply.canUndo
        // said to someone else in the room: nothing to answer, it goes on listening
        if (reply.quiet) return false
        // "תדבר לאט יותר", "תשתוק": the voice changes before the answer is said, and the answer tells the new pace
        var text = reply.text
        when (val change = reply.voice) {
            VoiceChange.QUIET -> { speaks = false; vm.voiceAssistantSpeaks = false; mouth.stop() }
            VoiceChange.ALOUD -> { speaks = true; vm.voiceAssistantSpeaks = true }
            VoiceChange.SLOWER, VoiceChange.FASTER -> {
                val before = speed
                speed = if (change == VoiceChange.SLOWER) speed.slower() else speed.faster()
                vm.voiceAssistantSpeed = speed
                mouth.setRate(speed.rate)
                // the model may have done more in the same sentence: what it said stays, and the pace is told after it
                val paced = VoiceReplies.paced(before, speed)
                text = if (reply.text in setOf(VoiceReplies.voice(VoiceChange.SLOWER), VoiceReplies.voice(VoiceChange.FASTER))) paced else "${reply.text} $paced"
            }
            null -> Unit
        }
        bubbles += Bubble(mine = false, text = text)
        if (speaks) {
            phase = Phase.SPEAKING
            if (!mouth.canSpeak()) mute = true else mouth.say(text)
        }
        if (reply.end) {
            delay(400)
            onClose()
            reply.open?.let(vm::openVoiceScreen)
        }
        return reply.end
    }

    // the chat is saved on the phone as it grows
    LaunchedEffect(current, bubbles.size) { vm.saveVoiceChat(current) }

    LaunchedEffect(conversation) {
        // the assistant speaks first: a greeting, then it listens
        val opening = vm.voiceOpening(current)
        if (speaks) {
            phase = Phase.SPEAKING
            if (!mouth.canSpeak()) mute = true else mouth.say(opening)
        }
        var lastWord = System.currentTimeMillis()
        // passing faults of the recognition in a row: tried again by itself, and told only when they go on
        var faults = 0
        while (true) {
            phase = Phase.LISTENING
            partial = ""
            val heard = listenOnce()
            level = 0f
            when (heard) {
                is Heard.Said -> {
                    faults = 0
                    lastWord = System.currentTimeMillis()
                    // of the guesses, the one naming products of the list or the house ("שעועית", not "שעות")
                    if (answer(conversation.choose(heard.guesses) ?: heard.guesses.first())) return@LaunchedEffect
                }
                Heard.Silence -> {
                    faults = 0
                    // the system dialog closed without a word: the person stopped; in the app it listens on, and
                    // pauses only after a long quiet
                    if (!inApp || System.currentTimeMillis() - lastWord >= LISTEN_IDLE_MS) {
                        phase = Phase.PAUSED
                        wake.receive()
                        lastWord = System.currentTimeMillis()
                    }
                }
                is Heard.Failed -> {
                    if (heard.retry && faults < RETRIES) {
                        faults++
                        delay(500L * faults)
                        continue
                    }
                    faults = 0
                    bubbles += Bubble(mine = false, text = heard.message)
                    phase = Phase.PAUSED
                    wake.receive()
                }
            }
        }
    }

    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("למחוק את השיחה?") },
            text = { Text("כל מה שנאמר לעוזר הקולי במכשיר הזה יימחק. הרשימה עצמה לא משתנה.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    mouth.stop()
                    session = vm.clearVoiceChat()
                }) { Text("מחיקה") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ביטול") } },
        )
    }

    val listState = rememberLazyListState()
    LaunchedEffect(bubbles.size, partial) {
        val last = bubbles.size - 1 + if (partial.isNotBlank()) 1 else 0
        if (last >= 0) listState.animateScrollToItem(last)
    }

    // a tap on the cart or the microphone: go on, end the sentence, or stop the answer
    val tap: () -> Unit = {
        when (phase) {
            Phase.PAUSED -> wake.trySend(Unit)
            Phase.LISTENING -> if (inApp) ear.stop()
            Phase.SPEAKING -> mouth.stop()
            Phase.THINKING -> Unit
        }
        Unit
    }
    val tapLabel = when (phase) {
        Phase.LISTENING -> "סיום המשפט"
        Phase.SPEAKING -> "עצירת התשובה"
        else -> "דיבור עם העוזר"
    }

    // the sheet fills the screen: the 3D cart in the upper part, over the dimmed app, and the conversation below;
    // with the conversation hidden, the cart alone in the middle
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RectangleShape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight()) {
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // a tap beside the cart closes, as a tap outside a sheet does
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "סגירת העוזר", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                // as large as the space above the conversation allows, up to 300dp; alone, up to 360dp
                val side = if (showChat) minOf(maxHeight * 0.9f, maxWidth * 0.8f, 300.dp) else minOf(maxHeight * 0.6f, maxWidth * 0.85f, 360.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(side)
                            .clip(CircleShape)
                            // without the conversation, a long press on the cart shows it again
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = tapLabel,
                                onLongClickLabel = if (showChat) null else "הצגת השיחה בכתב",
                                onLongClick = if (showChat) null else ({ vm.setVoiceAssistantChat(true) }),
                                onClick = tap,
                            )
                            .semantics {
                                contentDescription = when (phase) {
                                    Phase.LISTENING -> "העוזר מקשיב"
                                    Phase.THINKING -> "העוזר חושב"
                                    Phase.SPEAKING -> "העוזר עונה"
                                    Phase.PAUSED -> "העוזר ממתין"
                                }
                            },
                    ) {
                        VoiceCart(
                            mood = when (phase) {
                                Phase.LISTENING -> CartMood.LISTENING
                                Phase.THINKING -> CartMood.THINKING
                                Phase.SPEAKING -> CartMood.SPEAKING
                                Phase.PAUSED -> CartMood.RESTING
                            },
                            level = level,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    // the cart alone: what it does now, what it hears, and what it last said, in words too, on a card
                    // that reads well over the dimmed app
                    if (!showChat) {
                        val lastAnswer = bubbles.lastOrNull { !it.mine }?.text
                        val heardNow = partial.ifBlank { null }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.padding(horizontal = 24.dp).padding(top = 12.dp),
                        ) {
                            Column(
                                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    phaseTitle(phase),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                // while it listens, the words heard so far; else what the assistant last said
                                (heardNow ?: lastAnswer)?.let { line ->
                                    Text(
                                        line,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (heardNow != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 4,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (showChat) Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                    BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("עוזר קולי", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (speaks) {
                            TextButton(onClick = {
                                speed = speed.next()
                                vm.voiceAssistantSpeed = speed
                                mouth.setRate(speed.rate)
                            }) { Text("קצב: ${speed.label}") }
                        }
                        IconButton(onClick = {
                            speaks = !speaks
                            vm.voiceAssistantSpeaks = speaks
                            if (!speaks) mouth.stop()
                        }) {
                            Icon(
                                if (speaks) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = if (speaks) "התשובות נאמרות בקול. נגיעה להשתקה" else "התשובות מושתקות. נגיעה להפעלת הקול",
                            )
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "עוד פעולות") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("שיחה חדשה") },
                                    onClick = {
                                        menu = false
                                        mouth.stop()
                                        session = vm.newVoiceSession()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("מצב מדויק: שואל סוג, חברה וכמות") },
                                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.alpha(if (precise) 1f else 0f)) },
                                    onClick = {
                                        vm.voiceAssistantPrecise = !precise
                                        menu = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("סגנון שיחתי: תשובות מלאות") },
                                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.alpha(if (chatty) 1f else 0f)) },
                                    onClick = {
                                        vm.voiceAssistantChatty = !chatty
                                        menu = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("הסתרת השיחה: רק העגלה") },
                                    onClick = {
                                        menu = false
                                        vm.setVoiceAssistantChat(false)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("מחיקת השיחה") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        confirmClear = true
                                    },
                                )
                            }
                        }
                        IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "סגירת העוזר") }
                    }
                    if (speaks && mute) {
                        Text(
                            "אין במכשיר קול בעברית, ולכן התשובות מוצגות בכתב. אפשר להוסיף קול בהגדרות הטלפון: המרת טקסט לדיבור.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 300.dp).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(bubbles) { i, b ->
                            // the chat by day: "היום", "אתמול", "יום שלישי", "3.12"
                            if (VoiceChatLog.newDay(bubbles.getOrNull(i - 1)?.at, b.at, zone)) {
                                Column {
                                    Text(
                                        VoiceChatLog.dayLabel(b.at, System.currentTimeMillis(), zone),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    )
                                    VoiceBubble(b.text, b.mine, faded = false)
                                }
                            } else {
                                VoiceBubble(b.text, b.mine, faded = false)
                            }
                        }
                        if (partial.isNotBlank()) item { VoiceBubble(partial, mine = true, faded = true) }
                    }

                    Text(
                        phaseTitle(phase),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        when (phase) {
                            Phase.LISTENING -> "אפשר לומר מוצר אחרי מוצר. בסוף המשפט עונה לבד"
                            Phase.THINKING -> "עוד רגע תשובה"
                            Phase.SPEAKING -> "נגיעה במיקרופון עוצרת את התשובה"
                            Phase.PAUSED -> "נגיעה במיקרופון כדי להמשיך. \"זהו\" מסיים"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                        FilledIconButton(
                            onClick = tap,
                            modifier = Modifier.size(64.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            Icon(
                                if (phase == Phase.SPEAKING) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = tapLabel,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    if (canUndo) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val reply = vm.voiceRespond(conversation, "תבטל")
                                    canUndo = reply.canUndo
                                    bubbles += Bubble(mine = false, text = reply.text)
                                }
                            },
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) { Text("ביטול הפעולה האחרונה") }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceBubble(text: String, mine: Boolean, faded: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        // in RTL, Start is the right side: what I said on the right, as in a chat
        horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End,
    ) {
        Text(
            text,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(NqShapes.Panel)
                .background(if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = (if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                .copy(alpha = if (faded) 0.6f else 1f),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
