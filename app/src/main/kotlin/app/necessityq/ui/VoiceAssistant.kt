package app.necessityq.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.necessityq.domain.VoiceHearing
import app.necessityq.ui.icons.Icons
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** What the ear brought back from one turn of listening. */
private sealed interface Heard {
    /** The recognition's guesses of the sentence, its best first. */
    data class Said(val guesses: List<String>) : Heard
    /** Nothing was said, or nothing understood. */
    data object Silence : Heard
    data class Failed(val message: String) : Heard
}

/**
 * The assistant's ear: the phone's speech recognition (Hebrew) inside the app, so a conversation goes on without the
 * system's dialog each turn. Needs the microphone permission; without it, [VoiceAssistantSheet] uses the system dialog.
 */
private class VoiceEar(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Listens for one sentence; [onPartial] gets the words as they are heard, [onLevel] the loudness. Main thread. */
    suspend fun listen(hints: List<String>, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): Heard = suspendCancellableCoroutine { cont ->
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        fun finish(heard: Heard) { if (cont.isActive) cont.resume(heard) }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = onLevel(rmsdB)
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let(onPartial)
            }
            override fun onResults(results: Bundle?) {
                finish(heardOf(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)))
            }
            override fun onError(error: Int) = finish(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Heard.Silence
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Heard.Failed("כדי לדבר עם העוזר צריך הרשאת מיקרופון.")
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                        Heard.Failed("זיהוי הדיבור צריך חיבור לאינטרנט.")
                    else -> Heard.Failed("זיהוי הדיבור נעצר. נגיעה במיקרופון כדי לנסות שוב.")
                },
            )
        })
        r.startListening(recognizeIntent(prompt = null, hints).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        cont.invokeOnCancellation { main.post { recognizer?.cancel() } }
    }

    /** Ends the sentence now: what was heard so far is the answer. */
    fun stop() { recognizer?.stopListening() }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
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
        withTimeoutOrNull(30_000) { done.await() }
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

private enum class Phase { LISTENING, THINKING, SPEAKING, PAUSED }

/** One message of the voice conversation: what I said ([mine]) or what the assistant answered. */
data class Bubble(val mine: Boolean, val text: String)

/**
 * A conversation with the voice assistant: it listens, does what was asked on the list, answers aloud, and listens
 * again, until "זהו" or two silences in a row (then a tap on the microphone goes on). What the phone did not follow
 * is understood by the model ([AppViewModel.voiceRespond]). [systemDialog]: no microphone permission, so each turn
 * uses the system's speech dialog instead of listening in the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val inApp = !systemDialog && ear.available

    val bubbles = current.bubbles
    var phase by remember { mutableStateOf(Phase.LISTENING) }
    var partial by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    var speaks by remember { mutableStateOf(vm.voiceAssistantSpeaks) }
    var canUndo by remember(conversation) { mutableStateOf(conversation.canUndo) }
    var mute by remember { mutableStateOf(false) }
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }
    val dialogResult = remember { Channel<Heard>(Channel.CONFLATED) }
    val scope = rememberCoroutineScope()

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
        bubbles += Bubble(mine = false, text = reply.text)
        if (speaks) {
            phase = Phase.SPEAKING
            if (!mouth.canSpeak()) mute = true else mouth.say(reply.text)
        }
        if (reply.end) {
            delay(400)
            onClose()
            reply.open?.let(vm::openVoiceScreen)
        }
        return reply.end
    }

    LaunchedEffect(conversation) {
        var quiet = 0
        while (true) {
            phase = Phase.LISTENING
            partial = ""
            val heard = listenOnce()
            level = 0f
            when (heard) {
                is Heard.Said -> {
                    quiet = 0
                    // of the guesses, the one naming products of the list or the house ("שעועית", not "שעות")
                    if (answer(conversation.choose(heard.guesses) ?: heard.guesses.first())) return@LaunchedEffect
                }
                Heard.Silence -> {
                    quiet++
                    // the system dialog closed without a word: the person stopped; in the app, after two silences
                    if (!inApp || quiet >= 2) {
                        phase = Phase.PAUSED
                        wake.receive()
                        quiet = 0
                    }
                }
                is Heard.Failed -> {
                    bubbles += Bubble(mine = false, text = heard.message)
                    phase = Phase.PAUSED
                    wake.receive()
                }
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(bubbles.size, partial) {
        val last = bubbles.size - 1 + if (partial.isNotBlank()) 1 else 0
        if (last >= 0) listState.animateScrollToItem(last)
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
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
                if (bubbles.size > 1) {
                    TextButton(onClick = {
                        mouth.stop()
                        session = vm.newVoiceSession()
                    }) { Text("שיחה חדשה") }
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
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(bubbles) { _, b -> VoiceBubble(b.text, b.mine, faded = false) }
                if (partial.isNotBlank()) item { VoiceBubble(partial, mine = true, faded = true) }
            }

            Text(
                when (phase) {
                    Phase.LISTENING -> "אפשר לדבר"
                    Phase.THINKING -> "רק רגע…"
                    Phase.SPEAKING -> "נגיעה במיקרופון עוצרת את התשובה"
                    Phase.PAUSED -> "נגיעה במיקרופון כדי לדבר. \"זהו\" מסיים"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                // the microphone swells with the voice it hears
                val swell by animateFloatAsState(
                    if (phase == Phase.LISTENING) 1f + (level.coerceIn(0f, 10f) / 10f) * 0.25f else 1f,
                    label = "voice-level",
                )
                FilledIconButton(
                    onClick = {
                        when (phase) {
                            Phase.PAUSED -> wake.trySend(Unit)
                            Phase.LISTENING -> if (inApp) ear.stop()
                            Phase.SPEAKING -> mouth.stop()
                            Phase.THINKING -> Unit
                        }
                        Unit
                    },
                    modifier = Modifier.size(72.dp).scale(swell),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (phase == Phase.LISTENING) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        if (phase == Phase.SPEAKING) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = when (phase) {
                            Phase.LISTENING -> "סיום המשפט"
                            Phase.SPEAKING -> "עצירת התשובה"
                            else -> "דיבור עם העוזר"
                        },
                        modifier = Modifier.size(32.dp),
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
