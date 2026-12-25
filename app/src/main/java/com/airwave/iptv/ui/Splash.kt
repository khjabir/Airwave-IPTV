package com.airwave.iptv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

private const val LEAVE_MS = 420
private const val NAME_MS = 360
/** A list saved on the device opens sooner than this. Only a wait that is longer gets explained. */
private const val NOTE_AFTER_MS = 1_600L

/**
 * The splash: on screen from launch until there are channels to show, and not a moment longer.
 * Home is built underneath the instant the channels are ready, with the remote already on its
 * first card, and the splash dissolves over it without taking a press or a touch.
 *
 * The mark is a play arrow with one wave through it. While the app loads, the wave travels: that
 * is the sign that something is happening, so there is no spinner. It starts from the very picture
 * Android's own launch window shows (res/drawable/splash_mark.xml), same size and same place, so
 * the one becomes the other without a jump.
 */
@Composable
fun Splash(waiting: Boolean) {
    val shown = remember { Animatable(if (waiting) 1f else 0f) }
    LaunchedEffect(waiting) {
        if (waiting) shown.snapTo(1f) else if (shown.value > 0f) shown.animateTo(0f, Motion.spec(LEAVE_MS))
    }
    val leaving by remember { derivedStateOf { shown.value > 0f } }
    if (!waiting && !(leaving && Motion.full)) return // (with fewer animations it is gone in the same frame Home appears)

    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) { if (waiting) { delay(NOTE_AFTER_MS); slow = true } }
    val name = remember { Animatable(if (Motion.full) 0f else 1f) }
    LaunchedEffect(Unit) { name.animateTo(1f, Motion.spec(NAME_MS)) }
    val note = animateFloatAsState(if (slow) 1f else 0f, Motion.spec(NAME_MS), label = "note")
    // On the way out the mark and the name clear first, so they never lie half-seen over the channels.
    fun front() = if (waiting) 1f else ((shown.value - 0.5f) / 0.5f).coerceIn(0f, 1f)

    Box(
        Modifier.fillMaxSize().testTag("splash")
            .clearAndSetSemantics { if (waiting) contentDescription = "Airwave IPTV is loading" }
            .graphicsLayer { alpha = if (waiting) 1f else shown.value }
            .backdrop(),
        contentAlignment = Alignment.Center,
    ) {
        TravellingMark(
            Modifier.graphicsLayer {
                val grown = if (waiting) 1f else 1f + (1f - shown.value) * 0.14f
                scaleX = grown; scaleY = grown; alpha = front()
            },
        )
        Row(
            Modifier.offset(y = 100.dp).graphicsLayer { alpha = name.value * front(); translationY = (1f - name.value) * 8.dp.toPx() },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Txt("Airwave", Modifier.alignByBaseline(), style = Type.display.copy(fontSize = 28.sp, lineHeight = 36.sp), maxLines = 1)
            Txt("IPTV", Modifier.alignByBaseline(), style = Type.label.copy(fontSize = 28.sp, lineHeight = 36.sp), color = Mark.Gold, maxLines = 1)
        }
        Txt("Fetching the channel list", Modifier.offset(y = 142.dp).graphicsLayer { alpha = note.value * front() }, color = Palette.Mist, maxLines = 1)
    }
}

/** The mark, standing with its optical middle in the middle of whatever holds it, and its wave moving. */
@Composable
internal fun TravellingMark(modifier: Modifier = Modifier, moving: Boolean = Motion.full) {
    var travelled by remember { mutableFloatStateOf(0f) } // read only while drawing: a frame costs one small redraw and nothing else
    LaunchedEffect(moving) {
        if (!moving || currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect // Android's own "remove animations"
        var began = 0L
        while (true) withInfiniteAnimationFrameNanos { now ->
            if (began == 0L) began = now
            travelled = Mark.travelAfter((now - began) / 1e9f)
        }
    }
    Canvas(modifier.size(Mark.ROOM.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) { // a layer of its own, so the wave can be cut out of the arrow, whatever is behind it
        translate(center.x, center.y) {
            scale(Mark.DP * density, Offset.Zero) {
                translate(-Mark.MIDDLE.x, -Mark.MIDDLE.y) {
                    drawPath(Mark.arrow, Mark.Fill)
                    translate(left = travelled) { drawPath(Mark.wave, Color.Black, style = Stroke(Mark.GAP), blendMode = BlendMode.DstOut) }
                }
            }
        }
    }
}

/** The mark's own geometry, on the 108-unit square of an Android icon. */
internal object Mark {
    /** The "IPTV" beside the name, and the middle of the arrow's own gold. */
    val Gold = Color(0xFFF0B445)
    val Fill = Brush.linearGradient(0f to Color(0xFFFFDD8A), 0.55f to Gold, 1f to Color(0xFFE08A2A), start = Offset(30f, 26f), end = Offset(78f, 84f))

    /** One unit on screen, in dp. splash_mark.xml is drawn to the same measure. */
    const val DP = 2f
    /** The square kept for it, in dp: the circle Android 12 shows a launch icon in is this wide. */
    const val ROOM = 192
    /** What stands in the middle of the screen: between the arrow's centre of weight and the middle of its outline. */
    val MIDDLE = Offset(54f, 54f)
    /** How wide the wave cuts. */
    const val GAP = 6.4f

    private const val LEFT = 30.5f
    private const val RIGHT = 81.5f
    private const val ROUND = 8f
    private const val SWING = 9f
    const val WAVELENGTH = 88f / 1.15f

    private const val SECONDS_PER_WAVE = 2f
    private const val GATHER = 0.25f

    /** How far the wave has come after [seconds]: from rest, up to speed in about a quarter of a second, then steadily on. */
    fun travelAfter(seconds: Float): Float {
        val run = seconds - GATHER * (1f - exp(-seconds / GATHER))
        return (run * WAVELENGTH / SECONDS_PER_WAVE) % WAVELENGTH
    }

    /** One wavelength longer than the arrow is wide, so it can travel that far and still cross all of it. */
    val wave by lazy {
        val from = LEFT - WAVELENGTH - GAP
        val steps = 200
        fun x(k: Int) = from + (RIGHT + GAP - from) * k / steps
        fun y(x: Float) = 54f - SWING * sin((x - 16f) * (2 * PI).toFloat() / WAVELENGTH + 3.4f)
        Path().apply {
            moveTo(from, y(from))
            for (k in 1..steps) lineTo(x(k), y(x(k)))
        }
    }

    val arrow by lazy {
        // The three corners before rounding, and the sides' outward directions.
        val a = Offset(LEFT, 20f)
        val b = Offset(LEFT, 88f)
        val c = Offset(89.5f, 54f)
        fun outward(p: Offset, q: Offset): Offset { val l = hypot(q.x - p.x, q.y - p.y); return Offset((q.y - p.y) / l, -(q.x - p.x) / l) }
        val up = outward(a, c)
        val down = outward(c, b)
        val back = Offset(-1f, 0f)
        /** The centre of the arc that rounds a corner between sides facing [m] and [n]. */
        fun inside(p: Offset, m: Offset, n: Offset) = p - (m + n) * (ROUND / (1f + m.x * n.x + m.y * n.y))
        fun degrees(n: Offset) = Math.toDegrees(atan2(n.y, n.x).toDouble()).toFloat()
        Path().apply {
            arcTo(Rect(inside(a, back, up), ROUND), 180f, degrees(up) + 180f, true)
            arcTo(Rect(inside(c, up, down), ROUND), degrees(up), degrees(down) - degrees(up), false)
            arcTo(Rect(inside(b, down, back), ROUND), degrees(down), 180f - degrees(down), false)
            close()
        }
    }
}
