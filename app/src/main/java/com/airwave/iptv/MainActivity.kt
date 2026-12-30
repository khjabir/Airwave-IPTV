package com.airwave.iptv

import com.airwave.iptv.data.tr
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import com.airwave.iptv.ui.Motion
import com.airwave.iptv.ui.RowShape
import com.airwave.iptv.ui.surface
import com.airwave.iptv.ui.Arriving
import com.airwave.iptv.ui.backdrop
import com.airwave.iptv.ui.LocalScreenBack
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Checker
import com.airwave.iptv.data.Guide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.airwave.iptv.data.Look
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.UpdatePrompt
import com.airwave.iptv.data.Updates
import com.airwave.iptv.player.PlayerActivity
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.BrowseScreen
import com.airwave.iptv.ui.FavouritesScreen
import com.airwave.iptv.ui.Glyphs
import com.airwave.iptv.ui.GuideScreen
import com.airwave.iptv.ui.dueTakes
import com.airwave.iptv.ui.HomeScreen
import com.airwave.iptv.ui.Icon
import com.airwave.iptv.ui.LocalContentStart
import com.airwave.iptv.ui.LocalDimens
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.Notice
import com.airwave.iptv.ui.Palette
import com.airwave.iptv.ui.PillButton
import com.airwave.iptv.ui.PressState
import com.airwave.iptv.ui.SearchScreen
import com.airwave.iptv.ui.SettingsScreen
import com.airwave.iptv.ui.Splash
import com.airwave.iptv.ui.Welcome
import com.airwave.iptv.ui.Txt
import com.airwave.iptv.ui.Type
import com.airwave.iptv.ui.openYouTube
import com.airwave.iptv.ui.pressable
import com.airwave.iptv.ui.requestWhenReady

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Airwave) // the launch window's picture has done its work: from here on the app draws the splash
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) takeOverFromLaunchScreen()
        enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // "Open on the last channel": only when the app is started afresh, and not when something else was asked for.
        if (savedInstanceState == null && UserStore.resumes.value && Asks.pending.value == null) {
            UserStore.recents.value.firstOrNull()?.let { Asks.pending.value = Ask.Watch(it) }
        }
        setContent { AirwaveTheme { MainScreen() } }
    }

    override fun onStart() {
        super.onStart()
        Repo.refreshIfStale() // a TV app can stay open for days; pick up list changes without a restart
        Updates.check(this) // asks the project's page at most once a day
        if (!UserStore.welcoming.value) Checker.menusInFront(this) // during the welcome it is not settled yet which channels come first
        keepGuide()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = dueTakes(this, event) || super.dispatchKeyEvent(event)

    private var guideJob: Job? = null

    /** While the menus show, the cards say what is on: read once, looked at again each minute, fetched anew when old. */
    private fun keepGuide() {
        guideJob?.cancel()
        guideJob = lifecycleScope.launch {
            UserStore.welcoming.first { !it } // the guide depends on the country chosen there
            UserStore.guide.collectLatest { on ->
                if (!on) { Guide.clear(); return@collectLatest }
                Repo.state.first { it.catalog != null }
                var round = 0
                while (true) {
                    if (round % 10 == 0) Guide.fill(mayDownload = Checker.unmetered(this@MainActivity)) else withContext(Dispatchers.Default) { Guide.tick() }
                    round++
                    delay(60_000)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        guideJob?.cancel()
        Checker.rest()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rememberLookForLaunch()
    }

    /** Android 12 and later: its launch screen gives way at once to the same mark in the app's splash, or fades when the channels are here already. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun takeOverFromLaunchScreen() {
        val splashFollows = Repo.state.value.catalog == null
        splashScreen.setOnExitAnimationListener { view ->
            if (splashFollows || !UserStore.motion.value) view.remove()
            else view.animate().alpha(0f).setDuration(Motion.BASE.toLong()).withEndAction { view.remove() }.start()
        }
    }

    /** The launch screen is drawn before the app runs, so Android has to be told beforehand which look's colour to use. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun rememberLookForLaunch() = splashScreen.setSplashScreenTheme(
        when (UserStore.look.value) {
            Look.Black -> Resources.ID_NULL // the one in the manifest
            Look.Glass -> R.style.Theme_Airwave_Launch_Glass
            Look.Backwater -> R.style.Theme_Airwave_Launch_Backwater
        },
    )
}

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Guide("Guide", Glyphs.Schedule),
    Browse("Browse", Icons.Filled.Menu),
    Favourites("Favourites", Icons.Filled.Favorite),
    Search("Search", Icons.Filled.Search),
    Settings("Settings", Icons.Filled.Settings),
}

/** The app's verbs, shared by every screen that shows channels. */
fun appActions(context: Context) = Actions(
    play = { list, index ->
        val channel = list.getOrNull(index)
        val youtube = channel?.youtube
        if (channel != null && channel.streams.isEmpty() && youtube != null) {
            openYouTube(context, youtube) // a channel that exists only on YouTube opens there
        } else {
            PlayQueue.set(list, index)
            context.startActivity(Intent(context, PlayerActivity::class.java)) // each screen says how it arrives: see arriveWith()
        }
    },
    openGroup = { key -> context.startActivity(Intent(context, GridActivity::class.java).putExtra(GridActivity.GROUP, key)) },
    toggleFavourite = { channel: Channel ->
        if (channel.adult) {
            Toast.makeText(context, tr("Adult channels are kept out of Favourites"), Toast.LENGTH_SHORT).show()
        } else {
            val added = UserStore.toggleFavourite(channel.id)
            Toast.makeText(context, if (added) tr("Added to Favourites") else tr("Removed from Favourites"), Toast.LENGTH_SHORT).show()
        }
    },
    refresh = { Repo.refresh() },
)

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val state by Repo.state.collectAsStateWithLifecycle()
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()
    val recentIds by UserStore.recents.collectAsStateWithLifecycle()
    val actions = remember(context) { appActions(context) }
    val ask by Asks.pending.collectAsStateWithLifecycle()
    val update by Updates.available.collectAsStateWithLifecycle()
    val asking by Updates.asking.collectAsStateWithLifecycle()
    val install by Updates.install.collectAsStateWithLifecycle()
    val welcoming by UserStore.welcoming.collectAsStateWithLifecycle()
    val keeper = rememberSaveableStateHolder()
    val offered = update
    if (asking && offered != null && !welcoming) {
        UpdatePrompt(offered, Updates.installed(context), install, onDownload = { Updates.download(context, offered) }, onLater = { Updates.later(context) })
        BackHandler { Updates.later(context) }
    } else {
        // Kept, so the tab that was open is still open when the offer has been answered.
        keeper.SaveableStateProvider("main") { 
            MainContent(
                state, favouriteIds, recentIds, actions, ask, onAnswered = { Asks.pending.value = null },
                welcoming = welcoming, onWelcomed = { UserStore.welcomed(); Checker.menusInFront(context) },
            )
        }
    }
}

/** The whole main screen as a function of its data, so it can be rendered and driven in tests. */
@Composable
fun MainContent(
    state: RepoState,
    favouriteIds: List<String>,
    recentIds: List<String>,
    actions: Actions,
    /** A request from outside the app, answered once there is a channel list. */
    ask: Ask? = null,
    onAnswered: () -> Unit = {},
    /** The first start after installing: what Home opens on is asked before Home is shown. */
    welcoming: Boolean = false,
    onWelcomed: () -> Unit = {},
) {
    val failed = state.error != null && !state.refreshing
    // The welcome does not wait for the channels: the splash says the name, then makes way while they load.
    var greeted by rememberSaveable { mutableStateOf(!welcoming) }
    if (!greeted) LaunchedEffect(Unit) { if (Motion.full) delay(GREETING_MS); greeted = true }
    Box(Modifier.fillMaxSize().backdrop()) {
        if (!welcoming) MainPages(state, failed, favouriteIds, recentIds, actions, ask, onAnswered)
        else if (greeted) Welcome(onStart = onWelcomed)
        Splash(waiting = if (welcoming) !greeted else state.catalog == null && !failed) // over the pages, which are built and ready beneath it as it goes
    }
}

/** How long the splash stays before the welcome: long enough to be seen, not to be waited for. */
private const val GREETING_MS = 1_100L

@Composable
private fun MainPages(
    state: RepoState,
    failed: Boolean,
    favouriteIds: List<String>,
    recentIds: List<String>,
    actions: Actions,
    ask: Ask?,
    onAnswered: () -> Unit,
) {
    val d = LocalDimens.current
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var searchFor by rememberSaveable { mutableStateOf<String?>(null) }
    val catalog = state.catalog

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (catalog == null) {
            if (failed) {
                Notice(tr("Can't load channels"), tr(state.error.orEmpty()), Modifier.fillMaxSize()) {
                    val retry = remember { FocusRequester() }
                    PillButton(tr("Try again"), onClick = actions.refresh, icon = Icons.Filled.Refresh, modifier = Modifier.focusRequester(retry))
                    if (d.isTv) LaunchedEffect(Unit) { retry.requestWhenReady() }
                }
            }
            return@Box // while the list is on its way, the splash has the screen
        }

        val favourites = remember(catalog, favouriteIds) { favouriteIds.mapNotNull(catalog::channel) }
        val recents = remember(catalog, recentIds) { recentIds.mapNotNull(catalog::channel) }
        val favouriteSet = remember(favouriteIds) { favouriteIds.toHashSet() }
        LaunchedEffect(ask) {
            when (ask) {
                is Ask.Watch -> {
                    // Adult channels open only from their own list, past its warning.
                    val channel = catalog.channel(ask.id)?.takeUnless { it.adult }
                    // With others to zap through: the favourites, what was watched lately, or the Home row it is in.
                    val list = when {
                        channel == null -> emptyList()
                        channel in favourites -> favourites
                        channel in recents -> recents
                        else -> catalog.home.firstOrNull { channel in it.channels }?.channels ?: listOf(channel)
                    }
                    if (channel != null) actions.play(list, list.indexOf(channel))
                }
                is Ask.Find -> {
                    val name = spokenName(ask.words)
                    val clear = catalog.spoken(name)
                    if (clear != null) actions.play(clear.first, clear.second)
                    else { searchFor = name; tab = Tab.Search } // several fit, or none: show what there is
                }
                null -> return@LaunchedEffect
            }
            onAnswered()
        }
        val holder = rememberSaveableStateHolder()
        val firstCard = remember { FocusRequester() }
        val railItems = remember { Tab.entries.associateWith { FocusRequester() } }
        var contentFocused by remember { mutableStateOf(false) }
        val screenBack = remember { mutableStateOf<(() -> Unit)?>(null) }

        val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalScreenBack provides screenBack) { Arriving(tab, Modifier.fillMaxSize()) { holder.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.Home -> HomeScreen(catalog, favourites, recents, favouriteSet, actions, firstCard)
                    Tab.Guide -> GuideScreen(catalog, favouriteSet, actions)
                    Tab.Browse -> BrowseScreen(catalog, actions)
                    Tab.Favourites -> FavouritesScreen(favourites, recents, favouriteSet, actions)
                    Tab.Search -> SearchScreen(catalog, favouriteSet, actions, startWith = searchFor)
                    Tab.Settings -> SettingsScreen(state, actions)
                }
            } } }
        }

        if (d.isTv) {
            // Back steps out one level at a time: channels -> menu -> Home -> leave the app.
            fun stepBack() {
                try {
                    railItems.getValue(if (contentFocused) tab else Tab.Home).requestFocus()
                } catch (_: IllegalStateException) {
                }
            }
            Row(
                // Taken before Compose's own Back handling, which would otherwise park the highlight on an invisible list container.
                Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                    val e = event.nativeKeyEvent
                    val isBack = e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_ESCAPE
                    val inner = screenBack.value // a list of choices, or arranging favourites: step out of that first
                    if (isBack && inner != null) {
                        if (e.action == KeyEvent.ACTION_UP) inner()
                        return@onPreviewKeyEvent true
                    }
                    if (!isBack || !(contentFocused || tab != Tab.Home)) return@onPreviewKeyEvent false
                    if (e.action == KeyEvent.ACTION_UP) stepBack()
                    true
                }
            ) {
                Rail(tab, railItems, onSelect = { tab = it })
                Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { contentFocused = it.hasFocus }.focusGroup()) {
                    CompositionLocalProvider(LocalContentStart provides 28.dp) { content() }
                }
            }
            // Start with the remote on the first channel, not on the menu.
            LaunchedEffect(Unit) { firstCard.requestWhenReady() }
            BackHandler(enabled = contentFocused || tab != Tab.Home) { stepBack() }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                BottomBar(tab, onSelect = { tab = it })
            }
            BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
        }
    }
}

// --------------------------------------------------------------- TV rail

@Composable
private fun Rail(selected: Tab, requesters: Map<Tab, FocusRequester>, onSelect: (Tab) -> Unit) {
    val hair = if (Palette.tones.edge != null) Palette.Hairline else Color.Transparent
    Column(
        Modifier.width(92.dp).fillMaxHeight().background(Palette.Deep)
            .drawBehind { drawLine(hair, Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height)) }
            .padding(top = 27.dp, bottom = 27.dp)
            .focusRestorer(requesters.getValue(selected)).focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(Modifier.size(34.dp))
        Spacer(Modifier.height(26.dp))
        for (tab in Tab.entries) {
            // key(): the menu remembers which entry had the highlight, and needs to tell the entries apart.
            key(tab) {
                val press = remember { PressState() }
                val active = tab == selected
                Column(
                    Modifier
                        .padding(vertical = 2.dp)
                        .focusRequester(requesters.getValue(tab))
                        .pressable(press, label = tr(tab.label), onFocus = { onSelect(tab) }, onClick = { onSelect(tab) })
                        .width(76.dp)
                        .then(
                            when {
                                press.focused -> Modifier.background(Palette.Kasavu, RowShape)
                                active -> Modifier.surface(RowShape)
                                else -> Modifier
                            },
                        )
                        .clip(RowShape)
                        .padding(vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val tint = if (press.focused) Palette.Ink else if (active) Palette.Kasavu else Palette.Mist
                    Icon(tab.icon, tint, size = 22.dp)
                    Spacer(Modifier.height(3.dp))
                    TabName(tr(tab.label), if (press.focused) Palette.Ink else if (active) Palette.Cotton else Palette.Mist)
                }
            }
        }
    }
}

/** The app's mark: a play arrow with one wave through it. Drawn once as an image so it matches the icon exactly. */
@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.brand_mark), contentDescription = null, modifier = modifier)
}

/** A menu entry's name, a little smaller where the language needs the room. */
@Composable
private fun TabName(name: String, color: Color) = BasicText(
    name, style = Type.small.copy(color = color, textAlign = TextAlign.Center), maxLines = 1, softWrap = false,
    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
)

// ------------------------------------------------------ phone bottom bar

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val hair = Palette.Hairline
    Row(
        Modifier.fillMaxWidth().background(Palette.Deep).drawBehind { drawLine(hair, Offset(0f, 0.5f), Offset(size.width, 0.5f)) }.height(62.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tab in Tab.entries) {
            val press = remember { PressState() }
            val active = tab == selected
            // The chosen tab's icon sits on a small lit pill, which fades in as the screen changes.
            val chosen = animateFloatAsState(if (active) 1f else 0f, Motion.spec(Motion.BASE), label = "tab")
            val pill = Palette.ReedHi
            Column(
                Modifier.weight(1f).fillMaxHeight().pressable(press, label = tr(tab.label), onClick = { onSelect(tab) }),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(width = 52.dp, height = 28.dp).drawBehind {
                        val f = chosen.value
                        if (f > 0f) drawRoundRect(pill.copy(alpha = pill.alpha * f), cornerRadius = CornerRadius(size.height / 2))
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(tab.icon, if (active) Palette.Kasavu else Palette.Mist, size = 22.dp) }
                Spacer(Modifier.height(1.dp))
                TabName(tr(tab.label), if (active) Palette.Cotton else Palette.Mist)
            }
        }
    }
}
