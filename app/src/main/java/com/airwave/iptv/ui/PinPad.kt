package com.airwave.iptv.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.airwave.iptv.data.Pin
import com.airwave.iptv.data.tr
import kotlinx.coroutines.delay

/** Asks for the PIN. [onRight] runs once the digits are right. */
@Composable
fun PinAsk(title: String, about: String, onRight: () -> Unit, onBack: () -> Unit) {
    var note by remember { mutableStateOf("") }
    var wait by remember { mutableIntStateOf(Pin.secondsToWait()) }
    LaunchedEffect(wait) { if (wait > 0) { delay(1_000); wait = Pin.secondsToWait() } }
    PinPad(
        title, if (wait > 0) tr("Too many wrong tries. Try again in {0} seconds.", wait) else note.ifEmpty { about }, warn = wait > 0 || note.isNotEmpty(), enabled = wait == 0,
        onDigits = { digits ->
            if (Pin.check(digits)) onRight()
            else { note = tr("That is not the PIN."); wait = Pin.secondsToWait() }
        },
        onBack = onBack,
    )
}

/** Choosing a PIN: typed twice, so a slip of the finger does not lock anyone out. */
@Composable
fun PinChoose(onChosen: (String) -> Unit, onBack: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    PinPad(
        if (first == null) tr("Choose a PIN") else tr("The same PIN once more"),
        note.ifEmpty { tr("Four digits, asked for before the adult category opens. If you forget it, only clearing the app's data in Android's settings removes it, and your favourites with it.") },
        warn = note.isNotEmpty(), enabled = true,
        onDigits = { digits ->
            val earlier = first
            when {
                earlier == null -> { first = digits; note = "" }
                earlier == digits -> onChosen(digits)
                else -> { first = null; note = tr("Those were not the same. Start again.") }
            }
        },
        onBack = onBack,
    )
}

/** Four dots and a pad of numbers. A remote's own number keys work too. */
@Composable
private fun PinPad(title: String, text: String, warn: Boolean, enabled: Boolean, onDigits: (String) -> Unit, onBack: () -> Unit) {
    val d = LocalDimens.current
    var typed by remember { mutableStateOf("") }
    val five = remember { FocusRequester() }
    fun type(n: Int) {
        if (!enabled || typed.length >= Pin.LENGTH) return
        typed += n
        if (typed.length == Pin.LENGTH) { val whole = typed; typed = ""; onDigits(whole) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = d.edge, vertical = 24.dp)
            .onPreviewKeyEvent { event ->
                val e = event.nativeKeyEvent
                val n = when (e.keyCode) {
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> e.keyCode - KeyEvent.KEYCODE_0
                    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> e.keyCode - KeyEvent.KEYCODE_NUMPAD_0
                    KeyEvent.KEYCODE_DEL -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) if (n < 0) typed = typed.dropLast(1) else type(n)
                true
            },
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(title, style = Type.heading, align = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Txt(text, color = if (warn) Palette.Chethi else Palette.Mist, align = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp))
        Spacer(Modifier.height(20.dp))
        Row(Modifier.semantics { contentDescription = "${typed.length}/${Pin.LENGTH}" }, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (i in 0 until Pin.LENGTH) Box(
                Modifier.size(14.dp).then(if (i < typed.length) Modifier.background(Palette.Kasavu, CircleShape) else Modifier.background(Palette.ReedHi, CircleShape)),
            )
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (line in listOf("123", "456", "789")) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (c in line) key(c) { Digit(c.toString(), if (c == '5') Modifier.focusRequester(five) else Modifier) { type(c - '0') } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                key("back") { Digit(tr("Back"), onClick = onBack) }
                key("0") { Digit("0") { type(0) } }
                key("delete") { Digit(tr("Delete")) { typed = typed.dropLast(1) } }
            }
        }
    }
    if (d.isTv) LaunchedEffect(title) { five.requestWhenReady() }
}

@Composable
private fun Digit(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = remember { PressState() }
    val scale = focusScale(press)
    Box(
        modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = label, onClick = onClick)
            .size(width = 84.dp, height = if (LocalDimens.current.isTv) 48.dp else 58.dp)
            .then(if (press.focused) Modifier.background(Palette.Kasavu, RowShape) else Modifier.surface(RowShape, if (press.pressed) Palette.ReedHi else Palette.Reed))
            .clip(RowShape),
        contentAlignment = Alignment.Center,
    ) { Txt(label, style = if (label.length == 1) Type.heading else Type.label, color = if (press.focused) Palette.Ink else Palette.Cotton, maxLines = 1) }
}
