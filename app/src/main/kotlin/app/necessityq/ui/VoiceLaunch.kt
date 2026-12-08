package app.necessityq.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The voice assistant, over every screen: opened by the list's microphone or by a double tap with two fingers
 * anywhere ([AppViewModel.requestVoice]). Listens in the app with the microphone permission, or through the system's
 * dialog without it.
 */
@Composable
fun VoiceHost(vm: AppViewModel) {
    var open by remember { mutableStateOf<Boolean?>(null) } // null = closed; true = by the system dialog
    val context = LocalContext.current
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> open = !granted }
    LaunchedEffect(Unit) {
        vm.voiceRequests.collect {
            if (open != null) return@collect
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) open = false else mic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    // turned off in the settings while open: it closes
    val on by vm.voiceAssistantOn.collectAsStateWithLifecycle()
    LaunchedEffect(on) { if (!on) open = null }
    if (on) open?.let { systemDialog -> VoiceAssistantSheet(vm, systemDialog = systemDialog, onClose = { open = null }) }
}

/**
 * Two quick taps with two fingers together, anywhere under this: [onDoubleTap]. Seen before the screen's own touch
 * handling. Only two fingers that land together (within [TOGETHER_MS]) are the assistant's, and only such a touch is
 * kept from the screen (so it does not tap an item). Quick taps one after another, whose fingers overlap for a moment
 * (fast tapping on the tabs), are not: they pass through untouched, as do one finger, scrolling and pinching (#140).
 * A touch with a finger in the bottom [ignoreBottomPx] (the tabs) is never the assistant's.
 */
fun Modifier.twoFingerDoubleTap(enabled: Boolean, ignoreBottomPx: () -> Int = { 0 }, onDoubleTap: () -> Unit): Modifier =
    if (!enabled) this else this.then(Modifier.pointerInput(Unit) { twoFingerTaps(ignoreBottomPx, onDoubleTap) })

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.twoFingerTaps(ignoreBottomPx: () -> Int, onDoubleTap: () -> Unit) {
    var lastTap = 0L
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val start = first.uptimeMillis
        val origin = mutableMapOf<PointerId, Offset>(first.id to first.position)
        var most = 1
        var moved = false
        /** The second finger landed together with the first: this touch is a two-finger tap, not two taps. */
        var together = false
        /** A finger touched the tabs at the bottom: this touch is theirs, whatever else happens in it. */
        var onTabs = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            for (c in event.changes) {
                if (!c.pressed) continue
                if (c.position.y >= size.height - ignoreBottomPx()) onTabs = true
                if (c.id !in origin && origin.size == 1) together = c.uptimeMillis - start <= TOGETHER_MS
                val o = origin.getOrPut(c.id) { c.position }
                if ((c.position - o).getDistance() > viewConfiguration.touchSlop) moved = true
            }
            most = maxOf(most, event.changes.count { it.pressed })
            // two still fingers that landed together are ours: the screen below does not see them as a tap
            if (together && !onTabs && most == 2 && !moved) event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) {
                val end = event.changes.maxOf { it.uptimeMillis }
                val tap = together && !onTabs && most == 2 && !moved && end - start < TAP_MS
                lastTap = when {
                    !tap -> 0L
                    lastTap != 0L && start - lastTap < BETWEEN_MS -> { onDoubleTap(); 0L }
                    else -> end
                }
                break
            }
        }
    }
}

/** Two fingers of one tap land at almost the same moment; a quick tap after another comes later. */
private const val TOGETHER_MS = 60L
private const val TAP_MS = 350L
private const val BETWEEN_MS = 450L
