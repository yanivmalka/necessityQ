package app.necessityq.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.necessityq.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * The cart's frames, one loop, rendered in Blender by tools/blender/voice_cart.py and made into images by
 * tools/blender/cart_frames.py: the cart in grey ([cartColors] colours it from the theme), and the groceries in their
 * own colours, drawn over it. Listed by name so the build keeps them.
 */
private val cartFrames = intArrayOf(
    R.drawable.voice_cart_00, R.drawable.voice_cart_01, R.drawable.voice_cart_02, R.drawable.voice_cart_03,
    R.drawable.voice_cart_04, R.drawable.voice_cart_05, R.drawable.voice_cart_06, R.drawable.voice_cart_07,
    R.drawable.voice_cart_08, R.drawable.voice_cart_09, R.drawable.voice_cart_10, R.drawable.voice_cart_11,
    R.drawable.voice_cart_12, R.drawable.voice_cart_13, R.drawable.voice_cart_14, R.drawable.voice_cart_15,
    R.drawable.voice_cart_16, R.drawable.voice_cart_17, R.drawable.voice_cart_18, R.drawable.voice_cart_19,
    R.drawable.voice_cart_20, R.drawable.voice_cart_21, R.drawable.voice_cart_22, R.drawable.voice_cart_23,
    R.drawable.voice_cart_24, R.drawable.voice_cart_25, R.drawable.voice_cart_26, R.drawable.voice_cart_27,
)
private val foodFrames = intArrayOf(
    R.drawable.voice_food_00, R.drawable.voice_food_01, R.drawable.voice_food_02, R.drawable.voice_food_03,
    R.drawable.voice_food_04, R.drawable.voice_food_05, R.drawable.voice_food_06, R.drawable.voice_food_07,
    R.drawable.voice_food_08, R.drawable.voice_food_09, R.drawable.voice_food_10, R.drawable.voice_food_11,
    R.drawable.voice_food_12, R.drawable.voice_food_13, R.drawable.voice_food_14, R.drawable.voice_food_15,
    R.drawable.voice_food_16, R.drawable.voice_food_17, R.drawable.voice_food_18, R.drawable.voice_food_19,
    R.drawable.voice_food_20, R.drawable.voice_food_21, R.drawable.voice_food_22, R.drawable.voice_food_23,
    R.drawable.voice_food_24, R.drawable.voice_food_25, R.drawable.voice_food_26, R.drawable.voice_food_27,
)

/** What the cart shows: the assistant listens, thinks, speaks, or waits for a tap. */
enum class CartMood { LISTENING, THINKING, SPEAKING, RESTING }

/** Frames a second for each mood: an easy sway while listening, a quick one while thinking, still while resting. */
private fun CartMood.fps(): Int = when (this) {
    CartMood.LISTENING -> 14
    CartMood.THINKING -> 24
    CartMood.SPEAKING -> 18
    CartMood.RESTING -> 0
}

/** Brightens the rendered grey, whose lit parts are about 0.8, so they reach the theme's full colour. */
private const val GAIN = 1.3f

/** The colour matrix that paints the grey cart in the theme's main colour: every palette, light and dark. */
internal fun cartColors(scheme: ColorScheme): ColorMatrix {
    val c = scheme.primary
    fun row(v: Float) = floatArrayOf(v * GAIN, 0f, 0f, 0f, 0f)
    return ColorMatrix(row(c.red) + row(c.green) + row(c.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f))
}

/** True when the phone is set to remove animations (Settings, Accessibility): the cart then stands still. */
private fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Decodes the frames one at a time into two bitmaps per layer, taking turns, so a loop of large frames costs the
 * memory of two and not of all of them. The pair on screen ([CartFrame.slot]) is never written while it is shown.
 */
private class FrameReader(private val res: Resources) {
    private val cart = arrayOfNulls<Bitmap>(2)
    private val food = arrayOfNulls<Bitmap>(2)

    private fun decode(id: Int, reuse: Bitmap?): Bitmap {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inMutable = true
            inBitmap = reuse
        }
        return try {
            BitmapFactory.decodeResource(res, id, options)
        } catch (_: IllegalArgumentException) {
            // the spare could not be reused: a new one
            BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false; inMutable = true })
        }
    }

    /** Frame [index], into the slot that is not [showing]. One call at a time ([lock]). */
    fun read(index: Int, showing: Int?): CartFrame {
        val slot = if (showing == 0) 1 else 0
        cart[slot] = decode(cartFrames[index], cart[slot])
        food[slot] = decode(foodFrames[index], food[slot])
        return CartFrame(index, slot, cart[slot]!!.asImageBitmap(), food[slot]!!.asImageBitmap())
    }

    val lock = Mutex()
}

/** Frame [index]: the grey cart and the groceries over it, read into [slot]. */
private class CartFrame(val index: Int, val slot: Int, val cart: ImageBitmap, val food: ImageBitmap)

/**
 * The voice assistant's 3D shopping cart, shown above the conversation: the cart in the theme's main colour
 * ([cartColors]) and the groceries in their own colours. It sways while listening and swells with the voice it hears
 * ([level], the microphone's loudness in dB, about 0 to 10), sways quickly while thinking, bounces while it speaks,
 * and dims and stops when it waits for a tap. A soft glow in the main colour sits behind it. Decorative: the button
 * around it carries the words for screen readers.
 */
@Composable
fun VoiceCart(mood: CartMood, level: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    val reader = remember { FrameReader(context.resources) }
    // the frame to show, and the one on screen (read off the main thread; the one before stays meanwhile)
    var index by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf<CartFrame?>(null) }
    LaunchedEffect(mood, still) {
        val fps = if (still) 0 else mood.fps()
        while (isActive) {
            if (shown?.index != index) {
                val want = index
                val showing = shown?.slot
                shown = withContext(Dispatchers.Default) { reader.lock.withLock { reader.read(want, showing) } }
            }
            if (fps == 0) break
            delay(1000L / fps)
            index = (index + 1) % cartFrames.size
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
        shown?.let { f ->
            val layer = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = swell
                    scaleY = swell
                    alpha = dim
                }
            Box(layer) {
                Image(bitmap = f.cart, contentDescription = null, colorFilter = paint, modifier = Modifier.fillMaxSize())
                Image(bitmap = f.food, contentDescription = null, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
