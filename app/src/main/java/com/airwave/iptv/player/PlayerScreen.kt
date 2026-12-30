package com.airwave.iptv.player

import com.airwave.iptv.data.tr
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.slideInHorizontally
import com.airwave.iptv.ui.Motion
import com.airwave.iptv.ui.surface
import androidx.compose.ui.graphics.Shape
import android.app.Activity
import android.text.format.DateFormat
import com.airwave.iptv.data.Guide
import java.util.Date
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Reminder
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.AskHomeNetwork
import com.airwave.iptv.ui.ChannelCard
import com.airwave.iptv.ui.Glyphs
import com.airwave.iptv.ui.Icon
import com.airwave.iptv.ui.KeepFocusAt
import com.airwave.iptv.ui.LocalDimens
import com.airwave.iptv.ui.LogoPlate
import com.airwave.iptv.ui.Palette
import com.airwave.iptv.ui.PillButton
import com.airwave.iptv.ui.PressState
import com.airwave.iptv.ui.RoundIconButton
import com.airwave.iptv.ui.Spinner
import com.airwave.iptv.ui.Txt
import com.airwave.iptv.ui.Type
import com.airwave.iptv.ui.cautionFor
import com.airwave.iptv.ui.describe
import com.airwave.iptv.ui.openYouTube
import com.airwave.iptv.ui.pressable
import com.airwave.iptv.ui.requestWhenReady
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val BANNER_MS = 4_500L
private const val PANEL_MS = 9_000L
private const val MENU_MS = 20_000L
private const val LEVEL_MS = 700L

/** How far across the screen a sideways swipe must travel to change channel. */
private const val SWIPE_FRACTION = 0.18f

/**
 * The picture and everything drawn over it.
 *
 * On a phone the picture itself is the control: a tap brings the buttons up, a swipe up or down
 * on the left half changes the screen's brightness, on the right half the volume, and a swipe
 * sideways changes channel. On a television the remote does all of it (see [PlayerSession.onKey]).
 *
 * @param onPip moves the picture into a small floating window, or null where the device can't
 * @param onBackground leaves the app with the sound still playing, or null where that isn't offered
 * @param finder looks for TVs to cast to, or null where the device can't cast
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    session: PlayerSession,
    onExit: () -> Unit,
    onPip: (() -> Unit)? = null,
    onBackground: (() -> Unit)? = null,
    finder: ScreenFinder? = null,
) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()
    val channel = session.channel
    val favourite = channel.id in favouriteIds
    val toggleFavourite = {
        if (session.channel.adult) {
            Toast.makeText(context, tr("Adult channels are kept out of Favourites"), Toast.LENGTH_SHORT).show()
        } else {
            val added = UserStore.toggleFavourite(session.channel.id)
            Toast.makeText(context, if (added) tr("Added to Favourites") else tr("Removed from Favourites"), Toast.LENGTH_SHORT).show()
        }
        session.touch()
    }
    val levels = remember { Levels(context) }
    var level by remember { mutableStateOf<LevelShown?>(null) }
    var levelActive by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = { view ->
                if (view.player !== session.player) view.player = session.player
                view.resizeMode = when (session.aspect) {
                    Aspect.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    Aspect.Fill -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    Aspect.Stretch -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (session.inPip) return@Box // the small floating window shows the picture and nothing else

        Box(
            Modifier.fillMaxSize().testTag("picture").pictureGestures(
                swipes = !d.isTv && !session.locked,
                levels = levels,
                onTap = { if (session.locked) session.offerUnlock() else if (session.menu != null) session.closeMenu() else session.togglePanel() },
                onLevel = { shown -> if (shown != null) level = shown; levelActive = shown != null },
                onDrag = { drag = it },
                onSwipe = { session.zap(it) },
            ),
        )

        val quiet = !session.panelVisible && session.menu == null
        val elsewhere = session.remote
        if (elsewhere != null && session.status != Status.Failed && quiet) SoundOnly(channel, Modifier.align(Alignment.Center), note = tr("Playing on {0}", elsewhere.name))
        if (elsewhere == null && session.status == Status.Playing && !session.hasPicture) SoundOnly(channel, Modifier.align(Alignment.Center))
        if (session.status == Status.Loading && !session.paused && (d.isTv || !session.panelVisible)) {
            Spinner(if (elsewhere == null) Modifier.align(Alignment.Center) else Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp), size = 44.dp)
            if (session.lookingUp) {
                Txt(tr("Looking for a newer link"), if (elsewhere == null) Modifier.align(Alignment.Center).padding(top = 104.dp) else Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp), color = Palette.Mist, maxLines = 1)
            }
        }
        if (session.paused && session.status != Status.Failed && quiet && !session.locked && elsewhere == null) Paused(d.isTv, Modifier.align(Alignment.Center))
        if (session.status == Status.Failed && quiet) {
            Failed(channel, canZap = session.queue.size > 1, checked = session.listChecked, onRetry = session::retry, onNext = { session.zap(1) }, modifier = Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(session.bannerVisible && quiet && !session.locked, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomStart)) {
            Box(Modifier.fillMaxWidth().background(scrim()).windowInsetsPadding(WindowInsets.displayCutout).padding(start = d.edge, end = d.edge, top = 70.dp, bottom = if (d.isTv) 34.dp else 22.dp)) {
                NowPlaying(session)
            }
        }

        AnimatedVisibility(session.panelVisible, enter = fadeIn(), exit = fadeOut()) {
            Panel(session, favourite, toggleFavourite, onExit, onPip)
        }
        // The options slide in from the side they sit on; leaving, they simply fade.
        AnimatedVisibility(
            session.menu != null,
            enter = fadeIn(Motion.spec(Motion.BASE)) + slideInHorizontally(Motion.spec(Motion.BASE)) { it / 10 },
            exit = fadeOut(Motion.spec(Motion.FAST)),
        ) { OptionsMenu(session, onBackground, finder) }

        // Top centre, clear of fingers and of the spinner: the way out of a lock, what a swipe is doing, short notes.
        Column(
            Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(top = if (d.isTv) 27.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(session.locked && session.unlockOffered, enter = fadeIn(), exit = fadeOut()) {
                PillButton(tr("Unlock"), onClick = session::unlock, icon = Glyphs.LockOpen)
            }
            AnimatedVisibility(level != null, enter = fadeIn(), exit = fadeOut()) { level?.let { LevelBar(it) } }
            if (level == null && !session.panelVisible) session.notice?.let { Note(it) }
        }
        if (abs(drag) > 0.04f && session.queue.size > 1) {
            val forward = drag < 0
            val target = session.queue[(session.index + if (forward) 1 else -1).mod(session.queue.size)]
            SwipeHint(if (forward) tr("Next") else tr("Previous"), target.name, armed = abs(drag) > SWIPE_FRACTION, modifier = Modifier.align(Alignment.Center))
        }
        if (session.typed.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(top = if (d.isTv) 27.dp else 18.dp, end = d.edge)) {
                Typed(session.typed, session.typedChannel?.name)
            }
        }
    }

    BackHandler(enabled = session.panelVisible || session.menu != null || session.locked) {
        when {
            session.locked -> session.offerUnlock()
            session.menu != null -> session.menuBack()
            else -> session.hidePanel()
        }
    }
    LaunchedEffect(session.index, session.bannerVisible, session.activity) {
        if (session.bannerVisible) { delay(BANNER_MS); session.hideBanner() }
    }
    LaunchedEffect(session.panelVisible, session.activity) {
        if (session.panelVisible) { delay(PANEL_MS); session.hidePanel() }
    }
    LaunchedEffect(session.menu, session.activity) {
        if (session.menu != null) { delay(MENU_MS); session.closeMenu() }
    }
    LaunchedEffect(levelActive, level) {
        if (!levelActive && level != null) { delay(LEVEL_MS); level = null }
    }
}

// ----------------------------------------------------------------- gestures

private enum class Gesture { None, Ignored, Brightness, Volume, Channel }

private class LevelShown(val volume: Boolean, val value: Float)

/** The phone's media volume and this window's brightness, both as 0..1. Brightness goes back to normal on leaving the player. */
private class Levels(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val window = context.findActivity()?.window
    private val resolver = context.contentResolver
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    var volume: Float
        get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
        set(value) { runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).roundToInt().coerceIn(0, max), 0) } }

    var brightness: Float
        get() {
            val own = window?.attributes?.screenBrightness ?: -1f
            if (own >= 0f) return own
            // Not set by us yet: start from the phone's own setting so the first swipe doesn't jump.
            val system = runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(-1)
            return if (system in 0..255) system / 255f else 0.5f
        }
        set(value) {
            val w = window ?: return
            w.attributes = w.attributes.apply { screenBrightness = value.coerceIn(0.02f, 1f) } // never fully black
        }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/**
 * Tap, and on phones the three swipes. A swipe is read once it has clearly started: mostly up or
 * down is a level (brightness on the left half, volume on the right), mostly sideways is a channel
 * change. Swipes that begin at the very edge are left alone, because those belong to Android.
 */
private fun Modifier.pictureGestures(
    swipes: Boolean,
    levels: Levels,
    onTap: () -> Unit,
    onLevel: (LevelShown?) -> Unit,
    onDrag: (Float) -> Unit,
    onSwipe: (Int) -> Unit,
): Modifier = pointerInput(swipes) {
    val slop = viewConfiguration.touchSlop
    val edge = 32.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        val start = down.position
        var mode = Gesture.None
        var from = 0f
        var dx = 0f
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            dx = change.position.x - start.x
            val dy = change.position.y - start.y
            if (mode == Gesture.None && (abs(dx) > slop || abs(dy) > slop)) {
                val atEdge = start.y < edge || start.y > size.height - edge || start.x < edge || start.x > size.width - edge
                mode = when {
                    !swipes || atEdge -> Gesture.Ignored
                    abs(dy) > abs(dx) && start.x < size.width / 2 -> Gesture.Brightness
                    abs(dy) > abs(dx) -> Gesture.Volume
                    else -> Gesture.Channel
                }
                from = when (mode) { Gesture.Brightness -> levels.brightness; Gesture.Volume -> levels.volume; else -> 0f }
            }
            when (mode) {
                Gesture.Brightness, Gesture.Volume -> {
                    // Two thirds of the screen's height is the whole range.
                    val value = (from - dy / (size.height * 0.66f)).coerceIn(0f, 1f)
                    if (mode == Gesture.Brightness) levels.brightness = value else levels.volume = value
                    onLevel(LevelShown(mode == Gesture.Volume, if (mode == Gesture.Volume) levels.volume else value.coerceAtLeast(0.02f)))
                    change.consume()
                }
                Gesture.Channel -> { onDrag(dx / size.width); change.consume() }
                else -> Unit
            }
        }
        when (mode) {
            Gesture.None -> onTap()
            Gesture.Brightness, Gesture.Volume -> onLevel(null)
            Gesture.Channel -> { onDrag(0f); if (abs(dx) > size.width * SWIPE_FRACTION) onSwipe(if (dx < 0) 1 else -1) }
            Gesture.Ignored -> Unit
        }
    }
}

@Composable
private fun LevelBar(shown: LevelShown) {
    Row(
        Modifier.chip(CircleShape).clip(CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (!shown.volume) Glyphs.Brightness else if (shown.value <= 0f) Glyphs.VolumeOff else Glyphs.VolumeUp, Palette.Cotton, size = 22.dp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(170.dp).height(6.dp).clip(CircleShape).background(Palette.ReedHi)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown.value.coerceIn(0f, 1f)).background(Palette.Kasavu))
        }
        Spacer(Modifier.width(12.dp))
        Txt("${if (shown.volume) tr("Volume") else tr("Brightness")} ${(shown.value * 100).roundToInt()}%", style = Type.label, modifier = Modifier.width(112.dp), maxLines = 1)
    }
}

@Composable
private fun SwipeHint(direction: String, name: String, armed: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.widthIn(max = 320.dp).then(if (armed) Modifier.background(Palette.Kasavu, RoundedCornerShape(18.dp)) else Modifier.chip(RoundedCornerShape(18.dp))).clip(RoundedCornerShape(18.dp)).padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(if (armed) tr("{0}: let go to switch", direction) else direction, style = Type.small, color = if (armed) Palette.Ink else Palette.Mist)
        Txt(name, style = Type.title, color = if (armed) Palette.Ink else Palette.Cotton, maxLines = 1)
    }
}

// ----------------------------------------------------------------- overlays

/** The shade the controls stand on, fading up into the picture. */
private fun scrim() = Brush.verticalGradient(listOf(Color.Transparent, Palette.Scrim))

/** A label or small panel over the picture. Dark enough to read on any programme; lit along the top in Glass. */
private fun Modifier.chip(shape: Shape): Modifier = surface(shape, Palette.Chip)

@Composable
private fun NowPlaying(session: PlayerSession, modifier: Modifier = Modifier) {
    val channel = session.channel
    // Half a split screen: the name matters more than the logo, which the strip below shows anyway.
    val narrow = LocalConfiguration.current.screenWidthDp < 480
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (!narrow) {
            LogoPlate(channel, Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f, fill = false)) {
            Txt(channel.name, style = Type.heading, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (part in describe(channel)) Txt(part, color = Palette.Mist, maxLines = 1)
                if (session.videoHeight > 0) Txt("${session.videoHeight}p", color = Palette.Mist, maxLines = 1)
                if (session.queue.size > 1) Txt(tr("{0} of {1}", session.index + 1, session.queue.size), color = Palette.Dusk, maxLines = 1)
                if (session.muted) Txt(tr("Sound off"), color = Palette.Kasavu, maxLines = 1)
                session.sleepMinutesLeft()?.let { Txt(tr("Sleep in {0} min", it), color = Palette.Kasavu, maxLines = 1) }
            }
            session.guideTick // (read so the lines below follow the clock)
            session.onNow()?.let { OnNowLines(it, Modifier.padding(top = 6.dp)) }
        }
    }
}

/** "9:30 pm" or "21:30", as this device is set to write times. */
@Composable
private fun rememberClock(): (Long) -> String {
    val context = LocalContext.current
    val format = remember { DateFormat.getTimeFormat(context) }
    return { ms -> format.format(Date(ms)).replace('\u202f', ' ') }
}

/** What is on now, how far through it is, and what follows. */
@Composable
private fun OnNowLines(on: Guide.OnNow, modifier: Modifier = Modifier) {
    val time = rememberClock()
    Column(modifier.widthIn(max = 520.dp).testTag("on-now")) {
        on.now?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(tr("Now"), style = Type.label, color = Palette.Kasavu, maxLines = 1)
                Txt(p.title, Modifier.weight(1f, fill = false), style = Type.button, maxLines = 1)
                Txt("${time(p.start)} – ${time(p.stop)}", color = Palette.Mist, maxLines = 1)
            }
            val done = ((Guide.clock() - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)
            Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Palette.Hairline)) {
                Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(Palette.Kasavu))
            }
        }
        on.next?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(tr("Next"), style = Type.label, color = Palette.Dusk, maxLines = 1)
                Txt(p.title, Modifier.weight(1f, fill = false), color = Palette.Mist, maxLines = 1)
                Txt(time(p.start), color = Palette.Dusk, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Paused(tv: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).chip(CircleShape).clip(CircleShape), contentAlignment = Alignment.Center) { Icon(Glyphs.Pause, Palette.Cotton, size = 36.dp) }
        Spacer(Modifier.height(12.dp))
        Txt(tr("Paused"), style = Type.title)
        Txt(if (tv) tr("Play picks up live. OK shows the controls.") else tr("Tap for the controls. Play picks up live."), color = Palette.Mist)
    }
}

/** The number being typed on the remote, and the channel it points at. */
@Composable
private fun Typed(number: String, name: String?) {
    Column(Modifier.chip(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.End) {
        Txt(number, style = Type.display, color = Palette.Kasavu)
        Txt(name ?: tr("No channel with this number"), color = if (name != null) Palette.Cotton else Palette.Mist, maxLines = 1)
    }
}

@Composable
private fun Note(text: String) {
    Txt(text, style = Type.button, modifier = Modifier.chip(CircleShape).clip(CircleShape).padding(horizontal = 18.dp, vertical = 9.dp), maxLines = 1)
}

/** Channel details, the buttons, and the list being zapped through. */
@Composable
private fun Panel(session: PlayerSession, favourite: Boolean, onFavourite: () -> Unit, onExit: () -> Unit, onPip: (() -> Unit)?) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val current = remember { FocusRequester() }
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = (session.index - 1).coerceAtLeast(0))
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()
    val several = session.queue.size > 1
    val playLabel = if (session.paused) tr("Play") else tr("Pause")
    val playIcon = if (session.paused) Icons.Filled.PlayArrow else Glyphs.Pause

    Column(Modifier.fillMaxSize()) {
        if (!d.isTv) {
            // Phone: the way out and the less-used switches along the top, play and channel change in the space between.
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), onExit)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onPip != null) RoundIconButton(Glyphs.PictureInPicture, tr("Small window"), onPip)
                    RoundIconButton(Icons.Filled.Lock, tr("Lock the screen"), session::lock)
                    RoundIconButton(Glyphs.Tune, tr("Options"), { session.openMenu() })
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                if (several) RoundIconButton(Icons.Filled.KeyboardArrowUp, tr("Previous channel"), { session.zap(-1) }, size = 48.dp)
                RoundIconButton(playIcon, playLabel, session::togglePlay, size = 60.dp)
                if (several) RoundIconButton(Icons.Filled.KeyboardArrowDown, tr("Next channel"), { session.zap(1) }, size = 48.dp)
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Column(
            Modifier.fillMaxWidth().background(scrim()).windowInsetsPadding(WindowInsets.displayCutout)
                .padding(top = if (d.isTv) 90.dp else 26.dp, bottom = if (d.isTv) 27.dp else 12.dp),
        ) {
            Row(Modifier.padding(horizontal = d.edge).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                NowPlaying(session, Modifier.weight(1f))
                Spacer(Modifier.width(16.dp))
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (d.isTv) key("play") { RoundIconButton(playIcon, playLabel, session::togglePlay) }
                    session.channel.youtube?.let { url ->
                        key("youtube") { PillButton(if (d.isTv) tr("Watch on YouTube") else "YouTube", onClick = { openYouTube(context, url) }, icon = Icons.Filled.PlayArrow) }
                    }
                    if (d.isTv) {
                        key("favourite") {
                            PillButton(
                                if (favourite) tr("In Favourites") else tr("Add to Favourites"),
                                onClick = onFavourite,
                                icon = if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                iconTint = if (favourite) Palette.Chethi else null,
                            )
                        }
                        if (session.guide != null) key("guide") { PillButton(tr("Guide"), onClick = { session.openMenu(Menu.Guide) }) }
                        session.previous?.let { key("last") { PillButton(tr("Last channel"), onClick = { session.recall(); session.hidePanel() }) } }
                        key("options") { PillButton(tr("Options"), onClick = { session.openMenu() }, icon = Glyphs.Tune) }
                    } else {
                        RoundIconButton(
                            if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            if (favourite) tr("Remove from Favourites") else tr("Add to Favourites"),
                            onFavourite,
                            tint = if (favourite) Palette.Chethi else Palette.Cotton,
                        )
                        RoundIconButton(if (session.muted) Glyphs.VolumeOff else Glyphs.VolumeUp, if (session.muted) tr("Turn sound on") else tr("Turn sound off"), session::toggleMute)
                        RoundIconButton(Glyphs.AspectRatio, tr("Picture size"), session::cycleAspect)
                    }
                }
            }
            cautionFor(session.channel)?.let {
                Txt(it, color = Palette.Kasavu, modifier = Modifier.padding(start = d.edge, top = 6.dp))
            }
            Spacer(Modifier.height(if (d.isTv) 20.dp else 12.dp))
            KeepFocusAt(lead = d.edge) {
                LazyRow(
                    state = strip,
                    modifier = Modifier.fillMaxWidth().focusGroup(),
                    contentPadding = PaddingValues(horizontal = d.edge, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(d.cardGap),
                ) {
                    itemsIndexed(session.queue, key = { i, c -> "$i:${c.id}" }, contentType = { _, _ -> "card" }) { i, channel ->
                        ChannelCard(
                            channel = channel,
                            favourite = channel.id in favouriteIds,
                            nowPlaying = i == session.index,
                            onClick = { session.select(i); session.hidePanel() },
                            onLongClick = { if (!channel.adult) UserStore.toggleFavourite(channel.id); session.touch() },
                            onFocus = session::touch,
                            modifier = Modifier.width(if (d.isTv) 132.dp else 116.dp).then(if (i == session.index) Modifier.focusRequester(current) else Modifier),
                        )
                    }
                }
            }
            if (d.isTv) {
                Txt(
                    if (several) tr("Up and Down change channel without opening this list. Number keys jump straight to a channel.") else tr("Up and Down change channel without opening this list"),
                    style = Type.small, color = Palette.Dusk, modifier = Modifier.padding(start = d.edge, top = 6.dp),
                )
            }
        }
    }
    if (d.isTv) LaunchedEffect(Unit) { current.requestWhenReady() }
}

// --------------------------------------------------------------------- menu

private class Item(val title: String, val value: String? = null, val selected: Boolean = false, val page: Menu? = null, val lines: Int = 2, val onClick: () -> Unit)

/** Picture size, quality, languages and the sleep timer, in a sheet down the right-hand side. */
@Composable
private fun OptionsMenu(session: PlayerSession, onBackground: (() -> Unit)?, finder: ScreenFinder?) {
    val d = LocalDimens.current
    val page = session.menu ?: return
    val start = remember { FocusRequester() }
    val context = LocalContext.current
    val reminders by Reminders.all.collectAsStateWithLifecycle()
    if (page == Menu.Cast) AskHomeNetwork() // Android 17 wants to be asked before an app looks around the home network
    val choose: (() -> Unit) -> (() -> Unit) = { action -> { action(); session.openMenu(Menu.Main) } }

    val title: String
    val items: List<Item>
    var note: String? = null
    val time = rememberClock()
    session.guideTick // (read so the guide lines follow the clock)
    val on = session.onNow()
    when (page) {
        Menu.Main -> {
            title = tr("Options")
            items = buildList {
                if (on != null) add(Item(tr("Programme guide"), on.now?.let { tr("Now: {0}", it.title) } ?: on.next?.let { "${time(it.start)}: ${it.title}" }, page = Menu.Guide) { session.openMenu(Menu.Guide) })
                session.previous?.let { add(Item(tr("Last channel"), session.queue[it].name) { session.recall(); session.closeMenu() }) }
                add(Item(tr("Picture size"), tr(session.aspect.title), page = Menu.Picture) { session.openMenu(Menu.Picture) })
                if (session.qualities.isNotEmpty()) {
                    val now = if (session.videoHeight > 0) tr(" ({0}p now)", session.videoHeight) else ""
                    add(Item(tr("Quality"), session.quality?.let { "${it}p" } ?: tr("Automatic") + now, page = Menu.Quality) { session.openMenu(Menu.Quality) })
                }
                if (session.audioTracks.isNotEmpty()) add(Item(tr("Sound language"), session.audioTracks.getOrNull(session.audio)?.label, page = Menu.Audio) { session.openMenu(Menu.Audio) })
                if (session.subtitleTracks.isNotEmpty()) {
                    add(Item(tr("Subtitles"), session.subtitle?.let { session.subtitleTracks.getOrNull(it)?.label } ?: tr("Off"), page = Menu.Subtitles) { session.openMenu(Menu.Subtitles) })
                }
                add(Item(tr("Sleep timer"), session.sleepMinutesLeft()?.let { tr("{0} min left", it) } ?: tr("Off"), page = Menu.Sleep) { session.openMenu(Menu.Sleep) })
                val elsewhere = session.remote
                if (finder != null) add(Item(tr("Cast to a TV"), elsewhere?.let { tr("Playing on {0}", it.name) } ?: tr("Chromecast, or a TV with it built in"), page = Menu.Cast) { session.openMenu(Menu.Cast) })
                if (onBackground != null && elsewhere == null && session.status != Status.Failed) {
                    add(Item(tr("Listen in the background"), tr("Sound only. Carries on with the screen off or in other apps.")) { onBackground() })
                }
                add(Item(tr("Hide this channel"), tr("Takes it out of every list. Settings can bring it back.")) { session.hideChannel() })
            }
        }
        Menu.Guide -> {
            title = tr("On {0}", session.channel.name)
            fun about(p: Guide.Programme, lead: String) = listOf(lead, p.sub, p.category, p.desc).filter { it.isNotEmpty() }.joinToString("  ·  ")
            items = buildList {
                on?.now?.let { add(Item(it.title, about(it, tr("Now, {0} to {1}", time(it.start), time(it.stop))), selected = true, lines = 9) { session.touch() }) }
                // One that comes later can be pressed for a reminder; the tick says it is set.
                fun later(p: Guide.Programme, lead: String, lines: Int) = Item(p.title, about(p, lead), selected = reminders.any { it.channelId == session.channel.id && it.start == p.start }, lines = lines) {
                    val set = Reminders.toggle(context, Reminder(session.channel.id, session.channel.name, p.title, p.start, p.stop))
                    session.say(if (set) tr("You'll be reminded at {0}", time(p.start)) else tr("Reminder removed"))
                    session.touch()
                }
                on?.next?.let { add(later(it, tr("Next, at {0}", time(it.start)), 4)) }
                for (p in on?.later.orEmpty()) add(later(p, time(p.start), 2))
            }
            note = if (on == null) tr("No programme guide covers this channel at the moment.")
            else tr("Press a later programme to be reminded of it.") + " " + tr("From {0}. Guides are kept by volunteers and can be wrong or late. Times are in this device's time zone.", tr(session.guide?.credit.orEmpty()))
        }
        Menu.Picture -> {
            title = tr("Picture size")
            items = Aspect.entries.map { Item(tr(it.title), tr(it.detail), session.aspect == it, onClick = choose { session.choose(it) }) }
        }
        Menu.Quality -> {
            title = tr("Quality")
            items = listOf(Item(tr("Automatic"), tr("Follows your connection"), session.quality == null, onClick = choose { session.chooseQuality(null) })) +
                session.qualities.map { h -> Item("${h}p", null, session.quality == h, onClick = choose { session.chooseQuality(h) }) }
        }
        Menu.Audio -> {
            title = tr("Sound language")
            items = session.audioTracks.mapIndexed { i, t -> Item(t.label, null, session.audio == i, onClick = choose { session.chooseAudio(i) }) }
        }
        Menu.Subtitles -> {
            title = tr("Subtitles")
            items = listOf(Item(tr("Off"), null, session.subtitle == null, onClick = choose { session.chooseSubtitle(null) })) +
                session.subtitleTracks.mapIndexed { i, t -> Item(t.label, null, session.subtitle == i, onClick = choose { session.chooseSubtitle(i) }) }
        }
        Menu.Sleep -> {
            title = tr("Sleep timer")
            val on = session.sleepAt != null
            items = listOf(Item(tr("Off"), null, !on, onClick = choose { session.sleepIn(null) })) +
                listOf(15, 30, 60, 90).map { m -> Item(tr("{0} minutes", m), null, false, onClick = choose { session.sleepIn(m) }) }
        }
        Menu.Cast -> {
            title = tr("Cast to a TV")
            val now = session.remote
            val found = finder?.screens.orEmpty()
            items = buildList {
                add(Item(tr("This device"), if (now == null) null else tr("Stop casting and watch here"), now == null, onClick = choose { session.playOn(null) }))
                for (screen in found) add(Item(screen.name, if (now === screen) tr("Playing there now") else null, now === screen, onClick = choose { session.playOn(screen) }))
            }
            note = if (found.isEmpty()) tr("Looking for a Chromecast, or a TV with Chromecast built in, on this Wi-Fi.")
            else tr("The TV fetches the channel itself. Channels that only play with this app's own headers, or that refuse web players, won't start there.")
        }
    }
    if (finder != null) DisposableEffect(page == Menu.Cast) {
        if (page == Menu.Cast) finder.look(true)
        onDispose { if (page == Menu.Cast) finder.look(false) }
    }
    val startAt = items.indexOfFirst { it.selected || (it.page != null && it.page == session.menuFrom) }.coerceAtLeast(0)

    val hair = Palette.Hairline
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(if (d.isTv) 400.dp else 330.dp).background(Palette.Sheet)
                .drawBehind { drawLine(hair, Offset(0.5f, 0f), Offset(0.5f, size.height)) }
                .pointerInput(Unit) { detectTapGestures { } } // taps on the sheet's own background are not taps on the picture
                .windowInsetsPadding(WindowInsets.displayCutout).padding(vertical = if (d.isTv) 27.dp else 10.dp)
                .verticalScroll(rememberScrollState()).focusGroup(),
        ) {
            Row(Modifier.heightIn(min = 52.dp).padding(start = if (d.isTv) 28.dp else 10.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!d.isTv) {
                    RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, if (page == Menu.Main) tr("Close options") else tr("Back to options"), session::menuBack)
                    Spacer(Modifier.width(12.dp))
                }
                Txt(title, style = Type.title)
            }
            Spacer(Modifier.height(6.dp))
            items.forEachIndexed { i, item ->
                key(page, item.title) { MenuRow(item, tv = d.isTv, onFocus = session::touch, modifier = if (i == startAt) Modifier.focusRequester(start) else Modifier) }
            }
            note?.let { Txt(it, color = Palette.Mist, style = Type.label, modifier = Modifier.padding(horizontal = if (d.isTv) 28.dp else 22.dp, vertical = 12.dp)) }
        }
    }
    if (d.isTv) LaunchedEffect(page) { start.requestWhenReady() }
}

@Composable
private fun MenuRow(item: Item, tv: Boolean, onFocus: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { PressState() }
    val ink = press.focused
    Row(
        modifier
            .padding(horizontal = if (tv) 14.dp else 8.dp, vertical = 2.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (ink) Palette.Kasavu else if (press.pressed) Palette.Reed else Color.Transparent)
            .pressable(press, label = item.title, onFocus = onFocus, onClick = item.onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(item.title, style = Type.button, color = if (ink) Palette.Ink else Palette.Cotton, maxLines = 1)
            item.value?.let { Txt(it, style = Type.small, color = if (ink) Palette.Ink else Palette.Mist, maxLines = item.lines) }
        }
        if (item.selected) Icon(Icons.Filled.Check, if (ink) Palette.Ink else Palette.Kasavu, modifier = Modifier.padding(start = 10.dp), size = 20.dp)
    }
}

// ------------------------------------------------------------------- states

@Composable
private fun Failed(channel: Channel, canZap: Boolean, checked: Boolean, onRetry: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val next = remember { FocusRequester() }
    Column(
        modifier.widthIn(max = 500.dp).surface(RoundedCornerShape(16.dp), Palette.Sheet).padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(tr("{0} isn't answering", channel.name), style = Type.title, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Txt(
            (if (channel.geoBlocked) tr("This stream is limited to viewers in its home country, or its broadcaster has taken it offline for now.")
            else tr("The broadcaster's stream is offline or busy right now. It often comes back later.")) +
                (if (checked) " " + tr("The channel list was checked just now and has no newer link for it.") else "") +
                (if (channel.youtube != null) " " + tr("Its official stream is also on YouTube.") else ""),
            color = Palette.Mist,
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            key("retry") { PillButton(tr("Try again"), onClick = onRetry, icon = Icons.Filled.Refresh, modifier = if (canZap) Modifier else Modifier.focusRequester(next)) }
            if (canZap) key("next") { PillButton(tr("Next channel"), onClick = onNext, modifier = Modifier.focusRequester(next)) }
            channel.youtube?.let { url -> key("youtube") { PillButton("YouTube", onClick = { openYouTube(context, url) }, icon = Icons.Filled.PlayArrow) } }
        }
    }
    if (d.isTv) LaunchedEffect(channel.id) { next.requestWhenReady() }
}

/** Radio-style streams have no picture; show what is playing instead of a black screen. */
@Composable
private fun SoundOnly(channel: Channel, modifier: Modifier = Modifier, note: String = tr("Sound only")) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LogoPlate(channel, Modifier.size(width = 240.dp, height = 135.dp).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(14.dp))
        Txt(channel.name, style = Type.heading, maxLines = 1)
        Txt(note, color = Palette.Mist)
    }
}
