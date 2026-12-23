package com.airwave.iptv.ui

import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.alpha
import android.view.KeyEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airwave.iptv.data.Channel

@Composable
fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.body,
    color: Color = Palette.Cotton,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color, textAlign = align),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Icon(image: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Image(imageVector = image, contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier.size(size))
}

// ------------------------------------------------------------------ press

/** What a pressable thing currently looks like. One per element. */
@Stable
class PressState {
    var focused by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    internal var keyDown = false
    internal var longFired = false
}

private const val LONG_PRESS_MS = 550L

private fun isSelectKey(code: Int) =
    code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

/**
 * Makes an element work the same from a remote and from a finger:
 * OK or tap runs [onClick]; holding OK or touch-and-hold runs [onLongClick].
 * A remote's click fires on release, so the screen that opens never sees a stray key-up.
 */
@Composable
fun Modifier.pressable(
    state: PressState,
    label: String? = null,
    onFocus: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongClick)
    val focus by rememberUpdatedState(onFocus)
    val hasLong = onLongClick != null
    val inputMode = LocalInputModeManager.current
    return this.then(
        remember(state, hasLong, label, inputMode) {
            Modifier
                // A remote or keyboard moves a highlight around; a finger should never leave one behind.
                .focusProperties { canFocus = inputMode.inputMode != InputMode.Touch }
                .onFocusChanged {
                    val now = it.isFocused
                    if (now && !state.focused) focus?.invoke()
                    state.focused = now
                    if (!now) { state.keyDown = false; state.pressed = false }
                }
                .onKeyEvent { event ->
                    val e = event.nativeKeyEvent
                    if (!isSelectKey(e.keyCode)) return@onKeyEvent false
                    if (e.action == KeyEvent.ACTION_DOWN) {
                        if (e.repeatCount == 0) {
                            state.keyDown = true; state.longFired = false; state.pressed = true
                        } else if (state.keyDown && !state.longFired && hasLong) {
                            state.longFired = true
                            long?.invoke()
                        }
                    } else if (e.action == KeyEvent.ACTION_UP) {
                        val wasDown = state.keyDown
                        state.keyDown = false; state.pressed = false
                        if (wasDown && !state.longFired) {
                            if (hasLong && e.eventTime - e.downTime >= LONG_PRESS_MS) long?.invoke() else click()
                        }
                    }
                    true
                }
                .focusable()
                .pointerInput(hasLong) {
                    detectTapGestures(
                        onPress = { state.pressed = true; tryAwaitRelease(); state.pressed = false },
                        onLongPress = if (hasLong) { _ -> long?.invoke() } else null,
                        onTap = { click() },
                    )
                }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    if (label != null) contentDescription = label
                    onClick { click(); true }
                    if (hasLong) onLongClick { long?.invoke(); true }
                }
        }
    )
}

@Composable
fun focusScale(state: PressState, focused: Float = 1.08f): Float {
    val target = if (state.pressed) 0.97f else if (state.focused) focused else 1f
    val scale by animateFloatAsState(target, spring(dampingRatio = 0.75f, stiffness = 700f), label = "focus")
    return scale
}

val PlateShape = RoundedCornerShape(10.dp)

// ------------------------------------------------------------------ cards

@Composable
fun ChannelCard(
    channel: Channel,
    favourite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: (() -> Unit)? = null,
    nowPlaying: Boolean = false,
) {
    val press = remember { PressState() }
    val scale = focusScale(press)
    // A channel that didn't play here lately stays in its place, drawn faint, until it works again.
    val faint = channel.id in LocalBroken.current && !nowPlaying
    Column(modifier.pressable(press, label = channel.name, onFocus = onFocus, onLongClick = onLongClick, onClick = onClick).alpha(if (faint) 0.42f else 1f)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .border(
                    width = if (press.focused) 3.dp else if (nowPlaying) 2.dp else 1.dp,
                    color = if (press.focused) Palette.Kasavu else if (nowPlaying) Palette.Cotton else Palette.Hairline,
                    shape = PlateShape,
                )
                .padding(if (press.focused) 3.dp else 0.dp)
                .clip(if (press.focused) RoundedCornerShape(7.dp) else PlateShape)
        ) {
            LogoPlate(channel, Modifier.fillMaxSize())
            if (favourite) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(Palette.Night.copy(alpha = 0.78f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Favorite, Palette.Chethi, size = 12.dp) }
            }
        }
        Spacer(Modifier.height(9.dp))
        Txt(
            channel.name,
            style = Type.label,
            color = if (press.focused || nowPlaying) Palette.Cotton else Palette.Mist,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/** The last card of a home row: opens the whole list. */
@Composable
fun SeeAllCard(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { PressState() }
    val scale = focusScale(press)
    Column(modifier.pressable(press, label = "See all $count", onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .border(if (press.focused) 3.dp else 1.dp, if (press.focused) Palette.Kasavu else Palette.Hairline, PlateShape)
                .clip(PlateShape)
                .background(Palette.Deep),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("See all", style = Type.button, color = if (press.focused) Palette.Kasavu else Palette.Cotton)
                Txt(formatCount(count), style = Type.small, color = Palette.Mist)
            }
        }
        Spacer(Modifier.height(9.dp))
        Txt(" ", style = Type.label, maxLines = 1)
    }
}

/** A category, language or country in Browse. */
@Composable
fun GroupTile(title: String, count: Int, badge: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { PressState() }
    val scale = focusScale(press, focused = 1.05f)
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .pressable(press, label = "$title, $count channels", onClick = onClick)
            .border(if (press.focused) 3.dp else 1.dp, if (press.focused) Palette.Kasavu else Palette.Hairline, PlateShape)
            .clip(PlateShape)
            .background(if (press.focused) Palette.ReedHi else Palette.Reed)
            .height(64.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge != null) {
            Txt(badge, style = Type.title)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, style = Type.label.copy(fontSize = Type.body.fontSize), maxLines = 1)
            Txt(formatCount(count), style = Type.small, color = Palette.Mist, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- buttons

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    iconTint: Color? = null,
) {
    val press = remember { PressState() }
    val scale = focusScale(press, focused = 1.05f)
    val background = when {
        press.focused -> Palette.Kasavu
        selected -> Palette.Cotton
        else -> Palette.Reed
    }
    val content = if (press.focused || selected) Palette.Ink else Palette.Cotton
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .pressable(press, label = text, onClick = onClick)
            .clip(CircleShape)
            .background(background)
            .height(40.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, if (press.focused || selected) Palette.Ink else iconTint ?: Palette.Cotton, size = 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        Txt(text, style = Type.button, color = content, maxLines = 1)
    }
}

@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Palette.Cotton, size: Dp = 44.dp) {
    val press = remember { PressState() }
    val scale = focusScale(press)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .pressable(press, label = label, onClick = onClick)
            .size(size)
            .clip(CircleShape)
            .background(if (press.focused) Palette.Kasavu else Palette.Reed.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, if (press.focused) Palette.Ink else tint, size = size / 2) }
}

/** One line of a settings page or a list of choices: a title, what it is set to, and a tick when chosen. */
@Composable
fun ListRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, value: String? = null, selected: Boolean = false, onFocus: (() -> Unit)? = null) {
    val press = remember { PressState() }
    val ink = press.focused
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (ink) Palette.Kasavu else if (press.pressed) Palette.Reed else Palette.Deep)
            .pressable(press, label = title, onFocus = onFocus, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(title, style = Type.button, color = if (ink) Palette.Ink else Palette.Cotton, maxLines = 1)
            if (value != null) Txt(value, style = Type.small, color = if (ink) Palette.Ink else Palette.Mist, maxLines = 2)
        }
        if (selected) Icon(Icons.Filled.Check, if (ink) Palette.Ink else Palette.Kasavu, modifier = Modifier.padding(start = 10.dp), size = 20.dp)
    }
}

// ------------------------------------------------------------------ misc

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 36.dp, color: Color = Palette.Kasavu) {
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "turn",
    )
    Canvas(modifier.size(size)) {
        val stroke = this.size.minDimension * 0.1f
        val inset = stroke / 2
        drawArc(
            color = color, startAngle = turn, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - stroke, this.size.height - stroke),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}

/** A message with something to do about it, used for empty and failed states. */
@Composable
fun Notice(title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Txt(title, style = Type.heading, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(body, color = Palette.Mist, align = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

fun formatCount(n: Int): String = if (n == 1) "1 channel" else "%,d channels".format(n)
