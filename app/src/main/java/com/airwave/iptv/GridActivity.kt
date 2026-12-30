package com.airwave.iptv

import com.airwave.iptv.data.tr
import com.airwave.iptv.ui.leaving
import com.airwave.iptv.ui.PinAsk
import com.airwave.iptv.ui.dueTakes
import com.airwave.iptv.ui.sectionOf
import com.airwave.iptv.ui.titleOf
import com.airwave.iptv.data.Pin
import com.airwave.iptv.ui.arriveWith
import com.airwave.iptv.ui.backdrop
import androidx.compose.ui.focus.focusRequester
import com.airwave.iptv.ui.Type
import com.airwave.iptv.ui.Txt
import com.airwave.iptv.ui.PillButton
import androidx.compose.runtime.key
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.ChannelGroup
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.ChannelGrid
import com.airwave.iptv.ui.LocalDimens
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.Notice
import com.airwave.iptv.ui.Palette
import com.airwave.iptv.ui.RoundIconButton
import com.airwave.iptv.ui.ScreenTitle
import com.airwave.iptv.ui.Spinner
import com.airwave.iptv.ui.formatCount
import com.airwave.iptv.ui.requestWhenReady

/** Every channel of one row, category, language or country. */
class GridActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        super.onCreate(savedInstanceState)
        arriveWith(R.anim.rise_in)
        val key = intent.getStringExtra(GROUP).orEmpty()
        setContent { AirwaveTheme { GridScreen(key, onBack = ::finish) } }
    }

    override fun finish() {
        super.finish()
        leaving()
    }

    /** Back always closes the list; without this the first press would only un-highlight the grid. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (dueTakes(this, event)) return true
        // Choosing a list, the PIN pad or the warning: Back always leaves.
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val GROUP = "group"
    }
}

@Composable
fun GridScreen(key: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by Repo.state.collectAsStateWithLifecycle()
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()
    val recentIds by UserStore.recents.collectAsStateWithLifecycle()
    val actions = remember(context) { appActions(context) }
    val catalog = state.catalog

    Box(Modifier.fillMaxSize().backdrop().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (catalog == null) {
            Spinner(Modifier.align(Alignment.Center))
            return@Box
        }
        val group = remember(catalog, key, favouriteIds, recentIds) {
            when (key) {
                "fav" -> ChannelGroup(key, "Favourites", favouriteIds.mapNotNull(catalog::channel))
                "recent" -> ChannelGroup(key, "Recently watched", recentIds.mapNotNull(catalog::channel))
                else -> catalog.group(key)
            }
        }
        if (group == null || group.channels.isEmpty()) {
            Notice(tr("Nothing here now"), tr("This list is empty after the latest update."), Modifier.fillMaxSize())
            return@Box
        }
        if (group.adult && !AdultGate.open) {
            val locked by Pin.isSet.collectAsStateWithLifecycle()
            if (locked) PinAsk(tr("Adults only"), tr("This list opens with your PIN."), onRight = { AdultGate.open = true }, onBack = onBack)
            else AdultWarning(onAccept = { AdultGate.open = true }, onBack = onBack)
            return@Box
        }
        // Behind a PIN the list closes again as soon as it is left.
        if (group.adult) DisposableEffect(Unit) { onDispose { if (Pin.isSet.value) AdultGate.open = false } }
        GridContent(group, sectionOf(group, catalog), remember(favouriteIds) { favouriteIds.toHashSet() }, actions, onBack)
    }
}

/** Whether the adult list has been opened since the app started. Asked again every time the app starts. */
object AdultGate {
    var open by mutableStateOf(false)
}

/** Shown before the adult list. The highlight starts on the way out. */
@Composable
fun AdultWarning(onAccept: () -> Unit, onBack: () -> Unit) {
    val d = LocalDimens.current
    val back = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = d.edge), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt(tr("Adults only"), style = Type.heading)
        Spacer(Modifier.height(10.dp))
        Txt(
            tr("These channels are meant for viewers aged 18 or over and can show nudity and sex. Don't open the list if you are under 18, if that is not legal where you are, or if children can see this screen. The app asks again each time it is started. In Settings the category can be put behind a PIN, or hidden for good."),
            color = Palette.Mist, modifier = Modifier.widthIn(max = 520.dp),
        )
        Spacer(Modifier.height(22.dp))
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            key("back") { PillButton(tr("Go back"), onClick = onBack, modifier = Modifier.focusRequester(back)) }
            key("open") { PillButton(tr("I am 18 or over: show the list"), onClick = onAccept) }
        }
    }
    if (d.isTv) LaunchedEffect(Unit) { back.requestWhenReady() }
}

@Composable
fun GridContent(group: ChannelGroup, section: String?, favouriteSet: Set<String>, actions: Actions, onBack: () -> Unit) {
    val d = LocalDimens.current
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(listOfNotNull(group.badge, titleOf(group), section).joinToString(" "), formatCount(group.channels.size))
        }
        ChannelGrid(favouriteIds = favouriteSet, actions = actions, firstFocus = first, sections = listOf(null to group.channels))
    }
    if (d.isTv) LaunchedEffect(Unit) { first.requestWhenReady() }
}
