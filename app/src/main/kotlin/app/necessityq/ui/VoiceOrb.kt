package app.necessityq.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.necessityq.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * The frames of the orb, one full turn: rendered in Blender by tools/blender/voice_orb.py and made into images by
 * tools/blender/orb_frames.py. Listed by name so the build keeps them (resources are shrunk).
 */
private val orbFrames = intArrayOf(
    R.drawable.voice_orb_00, R.drawable.voice_orb_01, R.drawable.voice_orb_02, R.drawable.voice_orb_03,
    R.drawable.voice_orb_04, R.drawable.voice_orb_05, R.drawable.voice_orb_06, R.drawable.voice_orb_07,
    R.drawable.voice_orb_08, R.drawable.voice_orb_09, R.drawable.voice_orb_10, R.drawable.voice_orb_11,
    R.drawable.voice_orb_12, R.drawable.voice_orb_13, R.drawable.voice_orb_14, R.drawable.voice_orb_15,
    R.drawable.voice_orb_16, R.drawable.voice_orb_17, R.drawable.voice_orb_18, R.drawable.voice_orb_19,
    R.drawable.voice_orb_20, R.drawable.voice_orb_21, R.drawable.voice_orb_22, R.drawable.voice_orb_23,
    R.drawable.voice_orb_24, R.drawable.voice_orb_25, R.drawable.voice_orb_26, R.drawable.voice_orb_27,
    R.drawable.voice_orb_28, R.drawable.voice_orb_29, R.drawable.voice_orb_30, R.drawable.voice_orb_31,
    R.drawable.voice_orb_32, R.drawable.voice_orb_33, R.drawable.voice_orb_34, R.drawable.voice_orb_35,
    R.drawable.voice_orb_36, R.drawable.voice_orb_37, R.drawable.voice_orb_38, R.drawable.voice_orb_39,
)

/** What the orb shows: the assistant listens, thinks, speaks, or waits for a tap. */
enum class OrbMood { LISTENING, THINKING, SPEAKING, RESTING }

/** Frames a second for each mood: an easy turn while listening, a quick spin while thinking, a stop while resting. */
private fun OrbMood.fps(): Int = when (this) {
    OrbMood.LISTENING -> 16
    OrbMood.THINKING -> 36
    OrbMood.SPEAKING -> 22
    OrbMood.RESTING -> 0
}

/** True when the phone is set to remove animations (Settings, Accessibility): the orb then stands still. */
private fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The voice assistant's 3D orb: a glass sphere with a green core and two orbiting rings, turning while the assistant
 * is with you. It turns faster while thinking, swells with the voice it hears ([level], the microphone's loudness
 * in dB, about 0 to 10), pulses while it speaks, and dims and stops when it waits for a tap. A soft glow in the
 * theme's colour sits behind it. Decorative: the button around it carries the words for screen readers.
 */
@Composable
fun VoiceOrb(mood: OrbMood, level: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    // decoded once, off the main thread, so opening the assistant does not stutter; drawn as they arrive
    val frames = remember { mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(Unit) {
        val res = context.resources
        for (id in orbFrames) frames += withContext(Dispatchers.Default) { ImageBitmap.imageResource(res, id) }
    }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(mood, still) {
        val fps = if (still) 0 else mood.fps()
        if (fps == 0) return@LaunchedEffect
        while (isActive) {
            delay(1000L / fps)
            frame = (frame + 1) % orbFrames.size
        }
    }

    val pulse = rememberInfiniteTransition(label = "orb-pulse")
    val beat by pulse.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "orb-beat",
    )
    val wave = if (still) 0f else sin(beat * 2 * PI).toFloat()
    val heard = (level.coerceIn(0f, 10f) / 10f)
    val swell by animateFloatAsState(
        when (mood) {
            OrbMood.LISTENING -> 1f + heard * 0.14f
            OrbMood.SPEAKING -> 1f + 0.035f * wave
            OrbMood.THINKING -> 0.97f
            OrbMood.RESTING -> 0.92f
        },
        label = "orb-swell",
    )
    val glowAlpha by animateFloatAsState(
        when (mood) {
            OrbMood.LISTENING -> 0.28f + heard * 0.35f
            OrbMood.SPEAKING -> 0.32f + 0.12f * wave
            OrbMood.THINKING -> 0.22f
            OrbMood.RESTING -> 0.08f
        },
        label = "orb-glow",
    )
    val dim by animateFloatAsState(if (mood == OrbMood.RESTING) 0.55f else 1f, label = "orb-dim")
    val glow = MaterialTheme.colorScheme.primary

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(
                Brush.radialGradient(
                    0f to glow.copy(alpha = glowAlpha),
                    0.55f to glow.copy(alpha = glowAlpha * 0.45f),
                    1f to Color.Transparent,
                    center = Offset(size.width / 2, size.height / 2),
                    radius = r,
                ),
                radius = r,
            )
        }
        frames.getOrNull(frame.coerceAtMost(frames.size - 1).coerceAtLeast(0))?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
                    .graphicsLayer {
                        scaleX = swell
                        scaleY = swell
                        alpha = dim
                    },
            )
        }
    }
}
