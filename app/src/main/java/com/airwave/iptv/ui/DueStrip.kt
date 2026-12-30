package com.airwave.iptv.ui

import android.app.Activity
import android.content.Context
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.tr
import kotlinx.coroutines.delay

private const val STAYS_MS = 45_000L

/** A reminder whose moment has come, across the top of whatever the app is showing. */
@Composable
fun BoxScope.DueStrip() {
    val d = LocalDimens.current
    val context = LocalContext.current
    val due by Reminders.due.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf(due) }
    if (due != null) last = due
    LaunchedEffect(due) { if (due != null) { delay(STAYS_MS); Reminders.answered() } }
    AnimatedVisibility(
        due != null && (context as? Activity)?.isInPictureInPictureMode != true, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = if (d.isTv) 27.dp else 10.dp, start = 12.dp, end = 12.dp),
        enter = slideInVertically(Motion.spec(Motion.BASE)) { -it } + fadeIn(), exit = slideOutVertically(Motion.spec(Motion.FAST)) { -it } + fadeOut(),
    ) {
        val r = last ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier.widthIn(max = 620.dp).background(Palette.Deep, shape).border(1.dp, Palette.Kasavu, shape).clip(shape).padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Glyphs.Bell, Palette.Kasavu, size = 22.dp)
            Column(Modifier.weight(1f, fill = false)) {
                Txt(r.title, style = Type.button, maxLines = 1)
                Txt(tr("{0} on {1}", Reminders.timeOf(r.start), r.channel), style = Type.small, color = Palette.Mist, maxLines = 1)
            }
            if (d.isTv) Txt(tr("OK to watch, Back to stay here"), style = Type.label, color = Palette.Kasavu, maxLines = 1)
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(tr("Watch"), onClick = { Reminders.watch(context, r) }, selected = true)
                PillButton(tr("Close"), onClick = Reminders::answered)
            }
        }
    }
}

/** While the strip shows, a remote's OK and Back belong to it. Asked first by every screen's dispatchKeyEvent. */
fun dueTakes(context: Context, event: KeyEvent): Boolean {
    val due = Reminders.due.value ?: return false
    val up = event.action == KeyEvent.ACTION_UP
    return when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> { if (up) Reminders.watch(context, due); true }
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (up) Reminders.answered(); true }
        else -> false
    }
}
