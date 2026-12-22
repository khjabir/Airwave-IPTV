package com.airwave.iptv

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
        val key = intent.getStringExtra(GROUP).orEmpty()
        setContent { AirwaveTheme { GridScreen(key, onBack = ::finish) } }
    }

    /** Back always closes the list; without this the first press would only un-highlight the grid. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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

    Box(Modifier.fillMaxSize().background(Palette.Night).windowInsetsPadding(WindowInsets.safeDrawing)) {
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
            Notice("Nothing here now", "This list is empty after the latest update.", Modifier.fillMaxSize())
            return@Box
        }
        GridContent(group, remember(favouriteIds) { favouriteIds.toHashSet() }, actions, onBack)
    }
}

@Composable
fun GridContent(group: ChannelGroup, favouriteSet: Set<String>, actions: Actions, onBack: () -> Unit) {
    val d = LocalDimens.current
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(listOfNotNull(group.badge, group.title, group.section).joinToString(" "), formatCount(group.channels.size))
        }
        ChannelGrid(favouriteIds = favouriteSet, actions = actions, firstFocus = first, sections = listOf(null to group.channels))
    }
    if (d.isTv) LaunchedEffect(Unit) { first.requestWhenReady() }
}
