package com.airwave.iptv.ui

import android.os.Build
import android.app.Activity
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.State
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import com.airwave.iptv.data.Look
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.MutableState
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airwave.iptv.R

/**
 * The colours of one look. Three exist:
 *
 *  - Glass: soft light behind see-through panels. The light takes its colour from the channel
 *    the highlight is on, so the room changes a little as you move through the list.
 *  - Black: true black and flat. The easiest on an OLED screen and the least work for an old TV.
 *  - Backwater: the original. A Kerala evening: backwater at night for the page.
 *
 * In every look, whatever is selected wears the gold border of a kasavu mundu, and text its cotton.
 *
 * Nothing here is blurred while you watch it. Blurring whatever lies behind a panel, the usual way
 * to draw glass, costs a slow TV dearly. The panels here are see-through over light that is
 * already soft, which looks the same and costs nothing.
 */
@Immutable
class Tones(
    val night: Color,
    /** Bars and the side menu. */
    val deep: Color,
    /** Tiles, buttons, fields. */
    val reed: Color,
    val reedHi: Color,
    val mist: Color,
    val dusk: Color,
    val hairline: Color,
    /** A panel over the picture while a channel plays: the options, a message. */
    val sheet: Color,
    /** The shade under the player's controls. */
    val scrim: Color,
    val round: Color,
    /** A label or small panel over the picture: the channel banner, the volume bar. */
    val chip: Color,
    /** What a pale logo with no background of its own sits on. */
    val plate: Color,
    /** Glass only: the lit upper edge of a panel. */
    val edge: Brush?,
    /** Glass only: the colour of the light before any channel has lent it one. */
    val glow: Color?,
)

private val GlassTones = Tones(
    night = Color(0xFF06090D), deep = Color(0x0AFFFFFF), reed = Color(0x14FFFFFF), reedHi = Color(0x26FFFFFF),
    mist = Color(0xFFAEB9C2), dusk = Color(0xFF75828D), hairline = Color(0x1AFFFFFF),
    sheet = Color(0xEB0B1017), scrim = Color(0xE605080C), plate = Color(0x1CFFFFFF), round = Color(0x2EFFFFFF), chip = Color(0xCC0B1017),
    edge = Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color(0x0AFFFFFF))), glow = Color(0xFF1F7C82),
)
private val BlackTones = Tones(
    night = Color(0xFF000000), deep = Color(0xFF0B0B0C), reed = Color(0xFF18191B), reedHi = Color(0xFF26282B),
    mist = Color(0xFFA9ADB2), dusk = Color(0xFF74787D), hairline = Color(0x1FFFFFFF),
    sheet = Color(0xF50B0B0C), scrim = Color(0xE6000000), plate = Color(0xFF18191B), round = Color(0xD918191B), chip = Color(0xD9101112), edge = null, glow = null,
)
private val BackwaterTones = Tones(
    night = Color(0xFF0A1C1F), deep = Color(0xFF0E2528), reed = Color(0xFF17373A), reedHi = Color(0xFF22494C),
    mist = Color(0xFFA6BBB7), dusk = Color(0xFF6F8A87), hairline = Color(0x14FFFFFF),
    sheet = Color(0xF50E2528), scrim = Color(0xE6061214), plate = Color(0xFF17373A), round = Color(0xD917373A), chip = Color(0xD90E2528), edge = null, glow = null,
)

fun tonesFor(look: Look): Tones = when (look) {
    Look.Glass -> GlassTones
    Look.Black -> BlackTones
    Look.Backwater -> BackwaterTones
}

val Look.title: String get() = when (this) {
    Look.Glass -> "Glass"
    Look.Black -> "Pure black"
    Look.Backwater -> "Backwater"
}

val Look.detail: String get() = when (this) {
    Look.Glass -> "Soft light behind see-through panels. The light takes its colour from the channel you are on."
    Look.Black -> "True black and flat. Easiest on an OLED screen, and the least work for an older TV."
    Look.Backwater -> "The original: a teal evening."
}

/**
 * The colours in use. The names are the original look's; every screen asks for them here, so
 * changing [tones] redresses the whole app at once.
 */
object Palette {
    var tones by mutableStateOf(BlackTones)
        internal set

    val Night: Color get() = tones.night
    val Deep: Color get() = tones.deep
    val Reed: Color get() = tones.reed
    val ReedHi: Color get() = tones.reedHi
    val Mist: Color get() = tones.mist
    val Dusk: Color get() = tones.dusk
    val Hairline: Color get() = tones.hairline
    val Sheet: Color get() = tones.sheet
    /** A round button, which may sit over the picture. */
    val Round: Color get() = tones.round
    val Scrim: Color get() = tones.scrim
    val Chip: Color get() = tones.chip

    val Kasavu = Color(0xFFE8BC5E)
    val Cotton = Color(0xFFF4EFE2)
    val Chethi = Color(0xFFE2553F)
    /** Text on gold. */
    val Ink = Color(0xFF0A1C1F)
}

/** A panel, tile or bar: see-through with a lit upper edge in Glass, solid in the other looks. */
fun Modifier.surface(shape: Shape, color: Color = Palette.Reed): Modifier {
    val edge = Palette.tones.edge
    return if (edge == null) background(color, shape) else background(color, shape).border(1.dp, edge, shape)
}

// ------------------------------------------------------------------ light

/** The light behind the page, in Glass. A screen with a channel under the highlight lends it that channel's colour. */
@Stable
class Ambient {
    var tint by mutableStateOf(Color.Unspecified)
}

val LocalAmbient = staticCompositionLocalOf { Ambient() }

/**
 * The page itself. In Glass: near-black with a wide, soft light from the upper left and a trace of
 * gold from the lower right. Drawn as two gradients, and redrawn only while the light changes colour.
 */
@Composable
fun Modifier.backdrop(): Modifier {
    val tones = Palette.tones
    val rest = tones.glow ?: return background(tones.night)
    val ambient = LocalAmbient.current
    val tint = animateColorAsState(if (ambient.tint.isSpecified) ambient.tint else rest, Motion.spec(Motion.SLOW), label = "light")
    return drawBehind {
        drawRect(tones.night)
        val reach = maxOf(size.width, size.height)
        drawRect(
            Brush.radialGradient(
                listOf(tint.value.copy(alpha = 0.50f), tint.value.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.18f, -size.height * 0.12f), radius = reach * 0.86f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(Palette.Kasavu.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(size.width * 1.02f, size.height * 1.05f), radius = reach * 0.55f,
            ),
        )
    }
}

/**
 * How this screen arrives and leaves: a short fade, with [open] for the way in. Called from the
 * screen's onCreate; [leaving] goes in its finish() for Android versions before 14.
 */
fun Activity.arriveWith(open: Int) {
    val moving = UserStore.motion.value
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, if (moving) open else 0, if (moving) R.anim.stay else 0)
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, if (moving) R.anim.stay else 0, if (moving) R.anim.fade_out else 0)
    } else {
        @Suppress("DEPRECATION") overridePendingTransition(if (moving) open else 0, if (moving) R.anim.stay else 0)
    }
}

fun Activity.leaving() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return // arranged already, in arriveWith
    val moving = UserStore.motion.value
    @Suppress("DEPRECATION") overridePendingTransition(if (moving) R.anim.stay else 0, if (moving) R.anim.fade_out else 0)
}

// ----------------------------------------------------------------- motion

/**
 * How things move. Everything that moves here is a scale, a slide or a fade of something already
 * drawn, which the graphics chip does by itself; nothing is laid out again for the sake of motion.
 * With "Animations" set to fewer, or animations switched off in Android's own settings, changes
 * simply happen.
 */
object Motion {
    const val FAST = 120
    const val BASE = 220
    const val SLOW = 520
    /** Starts briskly and settles gently, like something coming to rest. */
    val Settle = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    var full by mutableStateOf(true)
        internal set

    fun <T> spec(millis: Int): FiniteAnimationSpec<T> = if (full) tween(millis, easing = Settle) else snap()
}

/**
 * Brings a screen in when [key] changes: a short fade with a small rise. Only the arriving screen
 * exists, so nothing is drawn twice. The screen the app opens on does not animate; with [always],
 * for a page opened by a press, even the first one does.
 */
@Composable
fun Arriving(key: Any?, modifier: Modifier = Modifier, always: Boolean = false, content: @Composable () -> Unit) {
    val first = remember { key }
    val shown = remember(key) { Animatable(if ((key == first && !always) || !Motion.full) 1f else 0f) }
    LaunchedEffect(key) { if (shown.value < 1f) shown.animateTo(1f, tween(Motion.BASE, easing = Motion.Settle)) }
    Box(
        modifier.graphicsLayer {
            alpha = shown.value
            translationY = (1f - shown.value) * 14.dp.toPx()
        },
    ) { content() }
}

private val Anek = FontFamily(
    Font(R.font.anek_regular, FontWeight.Normal),
    Font(R.font.anek_medium, FontWeight.Medium),
    Font(R.font.anek_semibold, FontWeight.SemiBold),
)
private val AnekWide = FontFamily(Font(R.font.anek_display, FontWeight.SemiBold))

// The same typeface with Malayalam letters, drawn by the same hands. Its Latin letters are identical.
private val AnekMalayalam = FontFamily(
    Font(R.font.anek_ml_regular, FontWeight.Normal),
    Font(R.font.anek_ml_medium, FontWeight.Medium),
    Font(R.font.anek_ml_semibold, FontWeight.SemiBold),
)
private val AnekMalayalamWide = FontFamily(Font(R.font.anek_ml_display, FontWeight.SemiBold))

private class Styles(plain: FontFamily, wide: FontFamily, /** Malayalam letters reach higher and lower: a little smaller, they sit in the same lines. */ by: Float) {
    val display = TextStyle(fontFamily = wide, fontWeight = FontWeight.SemiBold, fontSize = 32.sp * by, lineHeight = 38.sp)
    val heading = TextStyle(fontFamily = wide, fontWeight = FontWeight.SemiBold, fontSize = 24.sp * by, lineHeight = 30.sp)
    val title = TextStyle(fontFamily = plain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp * by, lineHeight = 24.sp)
    val body = TextStyle(fontFamily = plain, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val label = TextStyle(fontFamily = plain, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val button = TextStyle(fontFamily = plain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp * by, lineHeight = 20.sp)
    val small = TextStyle(fontFamily = plain, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
}
private val latin = Styles(Anek, AnekWide, 1f)
private val malayalam by lazy { Styles(AnekMalayalam, AnekMalayalamWide, 0.92f) }

/** The app's text styles, in the letters of the language in use. */
object Type {
    private val now get() = if (Words.code == "ml") malayalam else latin
    val display get() = now.display
    val heading get() = now.heading
    val title get() = now.title
    val body get() = now.body
    val label get() = now.label
    val button get() = now.button
    val small get() = now.small
}

/** Sizes that differ between a sofa and a hand. */
@Immutable
class Dimens(
    val isTv: Boolean,
    /** Space kept clear at the screen edges. TVs can crop the outer few percent of the picture. */
    val edge: Dp,
    val top: Dp,
    val cardWidth: Dp,
    val cardGap: Dp,
    val rowGap: Dp,
    val tileWidth: Dp,
)

private val TvDimens = Dimens(isTv = true, edge = 48.dp, top = 27.dp, cardWidth = 156.dp, cardGap = 14.dp, rowGap = 22.dp, tileWidth = 168.dp)
private val PhoneDimens = Dimens(isTv = false, edge = 16.dp, top = 12.dp, cardWidth = 132.dp, cardGap = 10.dp, rowGap = 20.dp, tileWidth = 148.dp)

val LocalDimens = staticCompositionLocalOf { PhoneDimens }

/** Left inset of screen content. Smaller next to the TV side menu, which already keeps it off the edge. */
val LocalContentStart = staticCompositionLocalOf<Dp?> { null }

@Composable
fun contentStart(): Dp = LocalContentStart.current ?: LocalDimens.current.edge

/** What is on, for the cards: channel id to programme title, and which channels a title is expected for. */
class OnAir(val titles: State<Map<String, String>>, val expects: (String) -> Boolean)
val LocalOnAir = staticCompositionLocalOf { OnAir(mutableStateOf(emptyMap<String, String>())) { false } }

/** Channels that did not play on this device lately; their cards are drawn dimmed. */
val LocalBroken = compositionLocalOf<Set<String>> { emptySet() }

/**
 * A screen that has something of its own to step back out of (a list of choices, arranging
 * favourites) puts the way out here; the main screen's Back uses it before its own.
 */
val LocalScreenBack = compositionLocalOf<MutableState<(() -> Unit)?>> { mutableStateOf(null) }

fun isTelevision(context: Context, configuration: Configuration): Boolean {
    val mode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    return mode == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

@Composable
fun AirwaveTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dimens = remember(configuration) { if (isTelevision(context, configuration)) TvDimens else PhoneDimens }
    val broken by UserStore.broken.collectAsState()
    val look by UserStore.look.collectAsState()
    val motion by UserStore.motion.collectAsState()
    // Set before anything below reads them, so one pass draws the whole screen in the new look.
    tonesFor(look).let { if (Palette.tones !== it) Palette.tones = it }
    if (Motion.full != motion) Motion.full = motion
    val ambient = remember { Ambient() }
    val titles = Guide.titles.collectAsState()
    val guide by UserStore.guide.collectAsState()
    val onAir = remember(guide) { if (guide) OnAir(titles) { it in Guide.expected } else OnAir(mutableStateOf(emptyMap<String, String>())) { false } }
    CompositionLocalProvider(LocalDimens provides dimens, LocalBroken provides broken, LocalAmbient provides ambient, LocalOnAir provides onAir) {
        Box(Modifier.fillMaxSize()) {
            content()
            DueStrip()
        }
    }
}
