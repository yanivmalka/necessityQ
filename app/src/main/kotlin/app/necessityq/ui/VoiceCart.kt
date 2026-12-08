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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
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
import kotlin.math.cos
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
 * One electron's orbit around the cart, as around an atom (the orb that came before the cart had two rings with a
 * bead riding each): a circle tipped back by [tilt] (radians; seen from the front it is an ellipse) and turned in the
 * screen's plane by [turn]; [speed] is how many times its electrons go round for one turn of the first; [electrons]
 * ride it evenly spaced, starting at [phase].
 */
private class Orbit(val tilt: Float, val turn: Float, val speed: Float, val electrons: Int, val phase: Float)

private val orbits = listOf(
    Orbit(tilt = 1.22f, turn = 0f, speed = 1f, electrons = 1, phase = 0f),
    Orbit(tilt = 1.22f, turn = (PI / 3).toFloat(), speed = -1.35f, electrons = 1, phase = 2.1f),
    Orbit(tilt = 1.22f, turn = (-PI / 3).toFloat(), speed = 0.8f, electrons = 2, phase = 4.2f),
)

/** The orbits' size, of half the cart's square: they ring the cart and stay inside its circle when it swells. */
private const val ORBIT = 0.84f

/** Turns a second of the first orbit, by mood: easy while listening (and faster with the voice), quick while thinking. */
private fun CartMood.turnsPerSecond(heard: Float): Float = when (this) {
    CartMood.LISTENING -> 0.32f + heard * 0.45f
    CartMood.THINKING -> 0.9f
    CartMood.SPEAKING -> 0.55f
    CartMood.RESTING -> 0.08f
}

/**
 * Draws the orbits and their electrons at [angle] (radians of the first orbit): only the half behind the cart
 * ([front] false, drawn before it) or the half before it ([front] true, drawn over it), so they go round it. Nearer
 * is larger and brighter. [glow]: the theme's main colour; [alpha]: dimmer while the assistant waits.
 */
private fun DrawScope.drawOrbits(angle: Float, front: Boolean, glow: Color, alpha: Float) {
    val cx = size.width / 2
    val cy = size.height / 2
    val r = size.minDimension / 2 * ORBIT
    val steps = 72
    for (o in orbits) {
        val ct = cos(o.tilt)
        val st = sin(o.tilt)
        val cz = cos(o.turn)
        val sz = sin(o.turn)
        // a point of the circle at [a]: on screen, and how near (+1) or far (-1) it is
        fun at(a: Float): Triple<Float, Float, Float> {
            val x = cos(a)
            val y = sin(a) * ct
            val z = sin(a) * st
            return Triple(cx + r * (x * cz - y * sz), cy + r * (x * sz + y * cz), z)
        }
        // the ring: thin, fading toward the back
        var prev = at(0f)
        for (i in 1..steps) {
            val next = at((2 * PI * i / steps).toFloat())
            val depth = (prev.third + next.third) / 2
            if ((depth >= 0) == front) {
                drawLine(
                    glow.copy(alpha = alpha * (0.22f + 0.18f * depth)),
                    Offset(prev.first, prev.second), Offset(next.first, next.second),
                    strokeWidth = size.minDimension * 0.006f * (1f + 0.3f * depth),
                    cap = StrokeCap.Round,
                )
            }
            prev = next
        }
        // the electrons, each with a short fading tail behind it
        for (e in 0 until o.electrons) {
            val a = angle * o.speed + o.phase + (2 * PI * e / o.electrons).toFloat()
            val dir = if (o.speed >= 0) 1f else -1f
            for (t in 5 downTo 0) {
                val p = at(a - dir * t * 0.07f)
                if ((p.third >= 0) != front) continue
                val near = 1f + 0.35f * p.third
                val dot = size.minDimension * 0.016f * near * (1f - t * 0.13f)
                val fade = alpha * (0.55f + 0.45f * (p.third + 1) / 2) * (1f - t * 0.16f)
                val center = Offset(p.first, p.second)
                if (t == 0) {
                    // a faint halo, then a solid core with a clear edge and a bright centre: sharp at any size
                    drawCircle(
                        Brush.radialGradient(
                            0f to glow.copy(alpha = fade * 0.35f),
                            1f to Color.Transparent,
                            center = center,
                            radius = dot * 2.2f,
                        ),
                        radius = dot * 2.2f,
                        center = center,
                    )
                    drawCircle(glow.copy(alpha = fade), radius = dot, center = center)
                    drawCircle(Color.White.copy(alpha = fade * 0.9f), radius = dot * 0.45f, center = center)
                } else {
                    drawCircle(glow.copy(alpha = fade * 0.5f), radius = dot * 0.7f, center = center)
                }
            }
        }
    }
}

/** The sign of [mood] around the cart (see [VoiceCart]); [beat] goes 0 to 1 again and again, [heard] is 0 to 1. */
private fun DrawScope.drawMood(mood: CartMood, beat: Float, heard: Float, glow: Color) {
    val r = size.minDimension / 2
    val center = Offset(size.width / 2, size.height / 2)
    when (mood) {
        CartMood.LISTENING -> {
            val ring = r * 0.94f
            drawCircle(
                glow.copy(alpha = 0.35f + 0.6f * heard),
                radius = ring,
                center = center,
                style = Stroke(width = size.minDimension * (0.012f + 0.03f * heard)),
            )
        }
        CartMood.THINKING -> {
            val ring = r * 0.94f
            val stroke = size.minDimension * 0.018f
            drawArc(
                glow.copy(alpha = 0.85f),
                startAngle = beat * 360f - 90f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(center.x - ring, center.y - ring),
                size = Size(ring * 2, ring * 2),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        CartMood.SPEAKING -> for (i in 0 until 3) {
            val p = (beat + i / 3f) % 1f
            drawCircle(
                glow.copy(alpha = 0.55f * (1f - p)),
                radius = r * (0.62f + 0.36f * p),
                center = center,
                style = Stroke(width = size.minDimension * 0.012f),
            )
        }
        CartMood.RESTING -> Unit
    }
}

/**
 * The voice assistant's 3D shopping cart, shown above the conversation: the cart in the theme's main colour
 * ([cartColors]) and the groceries in their own colours. It sways while listening and swells with the voice it hears
 * ([level], the microphone's loudness in dB, about 0 to 10), sways quickly while thinking, bounces while it speaks,
 * and dims and stops when it waits for a tap. A soft glow in the main colour sits behind it, and electrons circle it
 * on tilted orbits ([drawOrbits]), as round an atom: slowly while it listens and faster with the voice, quickly while
 * it thinks, and barely while it waits. Decorative: the button around it carries the words for screen readers.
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

    // the electrons' angle, by the frame: each mood sets the pace, and the voice heard quickens it
    var spin by remember { mutableFloatStateOf(0f) }
    val pace by rememberUpdatedState(mood.turnsPerSecond(level.coerceIn(0f, 10f) / 10f))
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        var last = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (last != 0L) spin = (spin + (now - last) / 1e9f * pace * 2 * PI.toFloat()) % (2 * PI.toFloat() * 100)
                last = now
            }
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
    val dim by animateFloatAsState(if (mood == CartMood.RESTING) 0.45f else 1f, label = "cart-dim")
    val orbitAlpha by animateFloatAsState(if (mood == CartMood.RESTING) 0.2f else 1f, label = "cart-orbits")
    val scheme = MaterialTheme.colorScheme
    // waiting for a tap: the cart is grey, so it is plain that it does not listen now
    val paint = remember(scheme, mood == CartMood.RESTING) {
        ColorFilter.colorMatrix(if (mood == CartMood.RESTING) ColorMatrix().apply { setToSaturation(0f) } else cartColors(scheme))
    }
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
        val layer = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = swell
                scaleY = swell
                alpha = dim
            }
        Box(layer) {
            // the far half of the orbits behind the cart, the near half over it
            Canvas(Modifier.fillMaxSize()) { drawOrbits(spin, front = false, glow = glow, alpha = orbitAlpha) }
            shown?.let { f ->
                Image(bitmap = f.cart, contentDescription = null, colorFilter = paint, modifier = Modifier.fillMaxSize())
                Image(bitmap = f.food, contentDescription = null, modifier = Modifier.fillMaxSize())
            }
            Canvas(Modifier.fillMaxSize()) { drawOrbits(spin, front = true, glow = glow, alpha = orbitAlpha) }
        }
        // each mood its own sign, plain at a glance: a ring that follows the voice while it listens, a turning arc
        // while it thinks, waves going out while it speaks, nothing while it waits
        Canvas(Modifier.fillMaxSize()) { drawMood(mood, beat = if (still) 0f else beat, heard = heard, glow = glow) }
    }
}
