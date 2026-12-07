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
import androidx.compose.material3.ColorScheme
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import app.necessityq.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The frames of the cart, one loop: rendered in Blender by tools/blender/voice_cart.py and packed by
 * tools/blender/cart_frames.py. Each frame holds grey shading, not colour: red is the cart, green the warm
 * groceries, blue the light ones; [cartColors] colours them from the theme. Listed by name so the build keeps them.
 */
private val cartFrames = intArrayOf(
    R.drawable.voice_cart_00, R.drawable.voice_cart_01, R.drawable.voice_cart_02, R.drawable.voice_cart_03,
    R.drawable.voice_cart_04, R.drawable.voice_cart_05, R.drawable.voice_cart_06, R.drawable.voice_cart_07,
    R.drawable.voice_cart_08, R.drawable.voice_cart_09, R.drawable.voice_cart_10, R.drawable.voice_cart_11,
    R.drawable.voice_cart_12, R.drawable.voice_cart_13, R.drawable.voice_cart_14, R.drawable.voice_cart_15,
    R.drawable.voice_cart_16, R.drawable.voice_cart_17, R.drawable.voice_cart_18, R.drawable.voice_cart_19,
    R.drawable.voice_cart_20, R.drawable.voice_cart_21, R.drawable.voice_cart_22, R.drawable.voice_cart_23,
    R.drawable.voice_cart_24, R.drawable.voice_cart_25, R.drawable.voice_cart_26, R.drawable.voice_cart_27,
    R.drawable.voice_cart_28, R.drawable.voice_cart_29, R.drawable.voice_cart_30, R.drawable.voice_cart_31,
)

/** What the cart shows: the assistant listens, thinks, speaks, or waits for a tap. */
enum class CartMood { LISTENING, THINKING, SPEAKING, RESTING }

/** Frames a second for each mood: an easy sway while listening, a quick one while thinking, still while resting. */
private fun CartMood.fps(): Int = when (this) {
    CartMood.LISTENING -> 14
    CartMood.THINKING -> 30
    CartMood.SPEAKING -> 20
    CartMood.RESTING -> 0
}

/** Brightens the rendered grey, whose lit parts are about 0.8, so they reach the theme's full colour. */
private const val GAIN = 1.3f

/**
 * The colour matrix that paints a frame in the theme: the cart in the main colour, the loaf, baguette and apples in
 * the warm accent (or, where that is close to the main colour, as in the orange palette, the other accent), and the
 * carton, bottle and greens in a light form of the main colour. Light and dark, in every palette ([AppPalette]).
 */
internal fun cartColors(scheme: ColorScheme): ColorMatrix {
    val cart = scheme.primary
    val warm = if (closeHue(scheme.primary, scheme.secondary)) scheme.tertiary else scheme.secondary
    val light = lerp(scheme.primary, Color.White, 0.55f)
    fun row(pick: (Color) -> Float) = floatArrayOf(pick(cart) * GAIN, pick(warm) * GAIN, pick(light) * GAIN, 0f, 0f)
    return ColorMatrix(row { it.red } + row { it.green } + row { it.blue } + floatArrayOf(0f, 0f, 0f, 1f, 0f))
}

/** True when two colours would read as one (the orange palette's main colour and the amber accent). */
private fun closeHue(a: Color, b: Color): Boolean =
    abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.45f

/** True when the phone is set to remove animations (Settings, Accessibility): the cart then stands still. */
private fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The voice assistant's 3D shopping cart, in the theme's colours ([cartColors]), shown above the conversation. It
 * sways while listening and swells with the voice it hears ([level], the microphone's loudness in dB, about 0 to 10),
 * sways quickly while thinking, bounces while it speaks, and dims and stops when it waits for a tap. A soft glow in
 * the main colour sits behind it. Decorative: the button around it carries the words for screen readers.
 */
@Composable
fun VoiceCart(mood: CartMood, level: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    // decoded once, off the main thread, so opening the assistant does not stutter; drawn as they arrive
    val frames = remember { mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(Unit) {
        val res = context.resources
        for (id in cartFrames) frames += withContext(Dispatchers.Default) { ImageBitmap.imageResource(res, id) }
    }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(mood, still) {
        val fps = if (still) 0 else mood.fps()
        if (fps == 0) return@LaunchedEffect
        while (isActive) {
            delay(1000L / fps)
            frame = (frame + 1) % cartFrames.size
        }
    }

    val pulse = rememberInfiniteTransition(label = "cart-pulse")
    val beat by pulse.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart),
        label = "cart-beat",
    )
    val wave = if (still) 0f else sin(beat * 2 * PI).toFloat()
    val heard = level.coerceIn(0f, 10f) / 10f
    val swell by animateFloatAsState(
        when (mood) {
            CartMood.LISTENING -> 1f + heard * 0.12f
            CartMood.SPEAKING -> 1f + 0.03f * wave
            CartMood.THINKING -> 0.97f
            CartMood.RESTING -> 0.92f
        },
        label = "cart-swell",
    )
    val glowAlpha by animateFloatAsState(
        when (mood) {
            CartMood.LISTENING -> 0.30f + heard * 0.35f
            CartMood.SPEAKING -> 0.34f + 0.12f * wave
            CartMood.THINKING -> 0.24f
            CartMood.RESTING -> 0.08f
        },
        label = "cart-glow",
    )
    val dim by animateFloatAsState(if (mood == CartMood.RESTING) 0.6f else 1f, label = "cart-dim")
    val scheme = MaterialTheme.colorScheme
    val paint = remember(scheme) { ColorFilter.colorMatrix(cartColors(scheme)) }
    val glow = scheme.primary

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(
                Brush.radialGradient(
                    0f to glow.copy(alpha = glowAlpha),
                    0.6f to glow.copy(alpha = glowAlpha * 0.35f),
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
                colorFilter = paint,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = swell
                        scaleY = swell
                        alpha = dim
                    },
            )
        }
    }
}
