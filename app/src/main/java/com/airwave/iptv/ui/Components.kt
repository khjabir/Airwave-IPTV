package com.airwave.iptv.ui

import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.snap
import androidx.compose.runtime.State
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
import androidx.compose.runtime.derivedStateOf
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.tr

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

/**
 * How large an element is drawn: a little bigger under the highlight, a little smaller while pressed.
 * Read it inside graphicsLayer { }, where a change only redraws; read anywhere else, every frame
 * of the movement would rebuild the element.
 */
@Composable
fun focusScale(state: PressState, focused: Float = 1.08f): State<Float> {
    val target = if (state.pressed) 0.97f else if (state.focused) focused else 1f
    return animateFloatAsState(target, if (Motion.full) spring(dampingRatio = 0.75f, stiffness = 700f) else snap(), label = "focus")
}

/** 0 at rest, 1 under the highlight, moving quickly between the two. For drawing, like [focusScale]. */
@Composable
fun focusGlow(state: PressState): State<Float> =
    animateFloatAsState(if (state.focused) 1f else 0f, Motion.spec(Motion.FAST), label = "ring")

/**
 * The highlight: a gold ring hugging the outside of the element and, in the Glass look, a soft halo
 * around it. It is only drawn, around an element that stays the size it was: nothing is laid out
 * again when the highlight arrives or leaves.
 */
fun Modifier.focusRing(lit: State<Float>, corner: Dp = 10.dp, rest: Color = Color.Transparent, restWidth: Dp = 1.dp): Modifier {
    val halo = Palette.tones.edge != null
    return drawWithContent {
        drawContent()
        val f = lit.value
        val r = corner.toPx()
        if (f < 1f && rest.alpha > 0f) {
            val w = restWidth.toPx()
            drawRoundRect(rest.copy(alpha = rest.alpha * (1f - f)), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r - w / 2), Stroke(w))
        }
        if (f <= 0f) return@drawWithContent
        val w = 3.dp.toPx()
        val out = w / 2
        if (halo) {
            val step = 2.dp.toPx()
            for (i in 1..5) {
                val o = w + i * step - step / 2
                drawRoundRect(
                    Palette.Kasavu.copy(alpha = f * 0.20f * (1f - i / 6f)),
                    Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o), CornerRadius(r + o), Stroke(step + 1f),
                )
            }
        }
        drawRoundRect(Palette.Kasavu.copy(alpha = f), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(r + out), Stroke(w))
    }
}

val PlateShape = RoundedCornerShape(10.dp)
val RowShape = RoundedCornerShape(12.dp)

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
    val lit = focusGlow(press)
    val ambient = LocalAmbient.current
    // A channel that didn't play here lately stays in its place, drawn faint, until it works again.
    val faint = channel.id in LocalBroken.current && !nowPlaying
    Column(
        modifier
            .zIndex(if (press.focused) 1f else 0f) // its halo lies over the neighbours, not under one of them
            .pressable(press, label = channel.name, onFocus = { ambient.tint = lightOf(channel); onFocus?.invoke() }, onLongClick = onLongClick, onClick = onClick)
            .alpha(if (faint) 0.42f else 1f),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                .focusRing(lit, rest = if (nowPlaying) Palette.Cotton else Palette.Hairline, restWidth = if (nowPlaying) 2.dp else 1.dp)
                .clip(PlateShape)
        ) {
            LogoPlate(channel, Modifier.fillMaxSize())
            // The heart pops in when a channel is made a favourite, and shrinks away when it stops being one.
            val heart by animateFloatAsState(if (favourite) 1f else 0f, if (Motion.full) spring(dampingRatio = 0.55f, stiffness = 500f) else snap(), label = "heart")
            if (favourite || heart > 0.01f) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                        .graphicsLayer { scaleX = heart; scaleY = heart; alpha = heart.coerceIn(0f, 1f) }
                        .background(Color(0xC7000000), CircleShape),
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
        // What is on, where a guide knows. Each card follows its own line only, so a new programme redraws one card.
        val onAir = LocalOnAir.current
        val id = channel.id
        val programme by remember(onAir, id) { derivedStateOf { onAir.titles.value[id] } }
        val keepsRoom = remember(onAir, id) { onAir.expects(id) }
        val title = programme
        if (title != null || keepsRoom) {
            Txt(title ?: " ", style = Type.small, color = if (press.focused) Palette.Kasavu else Palette.Dusk, maxLines = 1, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/** The last card of a home row: opens the whole list. */
@Composable
fun SeeAllCard(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val press = remember { PressState() }
    val scale = focusScale(press)
    val lit = focusGlow(press)
    Column(modifier.zIndex(if (press.focused) 1f else 0f).pressable(press, label = tr("See all {0}", count), onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                .focusRing(lit, rest = Palette.Hairline)
                .surface(PlateShape, Palette.Deep),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Txt(tr("See all"), style = Type.button, color = if (press.focused) Palette.Kasavu else Palette.Cotton)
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
    val lit = focusGlow(press)
    Row(
        modifier
            .zIndex(if (press.focused) 1f else 0f)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = "$title, ${formatCount(count)}", onClick = onClick)
            .focusRing(lit, rest = if (Palette.tones.edge == null) Palette.Hairline else Color.Transparent)
            .surface(PlateShape, if (press.focused) Palette.ReedHi else Palette.Reed)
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
    val solid = press.focused || selected
    val content = if (solid) Palette.Ink else Palette.Cotton
    Row(
        modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = text, onClick = onClick)
            .then(if (solid) Modifier.background(if (press.focused) Palette.Kasavu else Palette.Cotton, CircleShape) else Modifier.surface(CircleShape))
            .clip(CircleShape)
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
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = label, onClick = onClick)
            .size(size)
            .then(if (press.focused) Modifier.background(Palette.Kasavu, CircleShape) else Modifier.surface(CircleShape, Palette.Round))
            .clip(CircleShape),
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
            .then(if (ink) Modifier.background(Palette.Kasavu, RowShape) else Modifier.surface(RowShape, if (press.pressed) Palette.ReedHi else Palette.Reed))
            .clip(RowShape)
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

