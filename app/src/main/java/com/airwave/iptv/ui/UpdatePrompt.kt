package com.airwave.iptv.ui

import com.airwave.iptv.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.airwave.iptv.data.Install
import com.airwave.iptv.data.Update

/** The offer of a newer version, and what became of it once accepted. */
@Composable
fun UpdatePrompt(update: Update, installed: String, state: Install, onDownload: () -> Unit, onLater: () -> Unit) {
    val d = LocalDimens.current
    val first = remember { FocusRequester() }
    val size = if (update.bytes > 0) " of about %.1f MB".format(update.bytes / 1_048_576.0) else ""
    Column(
        Modifier.fillMaxSize().backdrop().padding(horizontal = d.edge), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(tr("Airwave {0} is ready", update.version), style = Type.heading)
        Spacer(Modifier.height(10.dp))
        Txt(
            when (state) {
                is Install.Downloading -> tr("Downloading: {0}%", state.percent)
                Install.Confirm -> tr("Android now asks whether to install it. The first time, it may ask you to allow Airwave to install apps: allow it, come back, and download again.")
                is Install.Failed -> tr("That didn't work. {0}.", tr(state.why))
                Install.Idle -> tr("You have {0}. This is a download{1} from the project's own page. Android asks before it installs anything, and your favourites and settings stay as they are.", installed, size)
            },
            color = if (state is Install.Failed) Palette.Chethi else Palette.Mist, modifier = Modifier.widthIn(max = 520.dp),
        )
        Spacer(Modifier.height(22.dp))
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val busy = state is Install.Downloading
            if (!busy) key("get") {
                PillButton(if (state is Install.Idle) tr("Download and install") else tr("Download again"), onClick = onDownload, modifier = Modifier.focusRequester(first))
            }
            key("later") { PillButton(if (state is Install.Idle) tr("Not now") else tr("Close"), onClick = onLater, modifier = if (busy) Modifier.focusRequester(first) else Modifier) }
        }
    }
    if (d.isTv) LaunchedEffect(state is Install.Downloading) { first.requestWhenReady() }
}
