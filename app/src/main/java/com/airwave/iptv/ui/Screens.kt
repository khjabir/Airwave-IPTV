package com.airwave.iptv.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.Crossfade
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.airwave.iptv.spoken
import com.airwave.iptv.spokenName
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.speech.RecognizerIntent
import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airwave.iptv.R
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.ChannelGroup
import com.airwave.iptv.data.RepoState
import java.text.DateFormat
import java.util.Date

/** What a screen can ask the app to do. */
class Actions(
    val play: (list: List<Channel>, index: Int) -> Unit,
    val openGroup: (key: String) -> Unit,
    val toggleFavourite: (Channel) -> Unit,
    val refresh: () -> Unit,
)

// ------------------------------------------------------- remote scrolling

/**
 * With a remote, the highlighted item should stay put while the list moves under it.
 * [lead] is where the highlighted item's leading edge rests, measured from the list's own edge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KeepFocusAt(lead: Dp, content: @Composable () -> Unit) {
    val leadPx = with(LocalDensity.current) { lead.toPx() }
    val spec = remember(leadPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val target = if (size <= containerSize && containerSize - leadPx < size) containerSize - size else leadPx
                return offset - target
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/*
 * A note on Modifier.focusRestorer() below. It makes a list hand the highlight back to the item it was
 * last on. It only looks one level down, so it goes straight on the lazy list (which is itself the focus
 * group) and each item is wrapped in key(...) so the list can tell its items apart.
 */

/** Asks for focus once the element exists; a freshly opened screen needs a frame or two to lay out. */
suspend fun FocusRequester.requestWhenReady() {
    repeat(30) {
        withFrameNanos { }
        if (runCatching { requestFocus() }.getOrDefault(false)) return
    }
}

// ------------------------------------------------------------------ home

@Composable
fun HomeScreen(
    catalog: Catalog,
    favourites: List<Channel>,
    recents: List<Channel>,
    favouriteIds: Set<String>,
    actions: Actions,
    firstFocus: FocusRequester?,
) {
    val d = LocalDimens.current
    val rows = remember(catalog, favourites, recents) {
        buildList {
            if (favourites.isNotEmpty()) add(ChannelGroup("fav", "Favourites", favourites, preview = 40))
            if (recents.isNotEmpty()) add(ChannelGroup("recent", "Recently watched", recents))
            addAll(catalog.home)
        }
    }
    var highlighted by remember { mutableStateOf<Channel?>(null) }
    Column(Modifier.fillMaxSize()) {
        if (d.isTv) {
            NowHighlighted(highlighted ?: rows.firstOrNull()?.channels?.firstOrNull(), Modifier.padding(start = contentStart(), end = d.edge, top = d.top))
        } else {
            PhoneTitle("Airwave IPTV", formatCount(catalog.channels.size))
        }
        KeepFocusAt(lead = 38.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().focusRestorer(),
                contentPadding = PaddingValues(top = if (d.isTv) 6.dp else 4.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(d.rowGap),
            ) {
                itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, _ -> "row" }) { index, row ->
                    key(row.key) {
                        ChannelRow(
                            row = row,
                            section = sectionOf(row, catalog),
                            favouriteIds = favouriteIds,
                            actions = actions,
                            onHighlight = { highlighted = it },
                            firstFocus = if (index == 0) firstFocus else null,
                        )
                    }
                }
            }
        }
    }
}

/** TV only: the full name and details of whichever channel the remote is on. */
@Composable
private fun NowHighlighted(channel: Channel?, modifier: Modifier = Modifier) {
    // As the highlight moves, one channel's name gives way to the next in a quick fade.
    Crossfade(channel, modifier.fillMaxWidth().height(92.dp), Motion.spec(Motion.FAST), label = "highlighted") { shown ->
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            if (shown != null) {
                Txt(shown.name, style = Type.display, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                val titles by Guide.titles.collectAsState()
                val on = remember(shown, titles) { Guide.board.value?.schedules?.get(shown.id)?.let { Guide.onNow(it.list, Guide.clock()) } }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    val now = on?.now
                    val next = on?.next
                    if (now != null) {
                        Txt(tr("{0}, until {1}", now.title, Reminders.timeOf(now.stop)), color = Palette.Kasavu, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        if (next != null) Txt(tr("Then {0}", next.title), color = Palette.Mist, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    } else {
                        for (part in describe(shown)) Txt(part, color = Palette.Mist, maxLines = 1)
                        cautionFor(shown)?.let { Txt(it, color = Palette.Kasavu, maxLines = 1) }
                    }
                }
            }
        }
    }
}

fun describe(channel: Channel): List<String> = buildList {
    if (channel.categories.isNotEmpty()) add(channel.categories.take(2).joinToString(", ") { categoryLabel(it) })
    if (channel.languages.isNotEmpty()) add(channel.languages.take(2).joinToString(", ") { Words.language(it) })
    if (channel.country.isNotEmpty()) add(listOfNotNull(CatalogBuilder.flag(channel.country), Words.country(channel.country)).joinToString(" "))
}

fun cautionFor(channel: Channel): String? = when {
    channel.geoBlocked -> tr("May only play in its home country")
    channel.partTime -> tr("Not on air all day")
    else -> null
}

@Composable
private fun PhoneTitle(title: String, detail: String?) {
    val d = LocalDimens.current
    Row(Modifier.fillMaxWidth().padding(horizontal = d.edge, vertical = d.top), verticalAlignment = Alignment.Bottom) {
        Image(painterResource(R.drawable.brand_mark), contentDescription = null, modifier = Modifier.padding(end = 10.dp, bottom = 2.dp).size(26.dp))
        Txt(title, style = Type.heading, modifier = Modifier.weight(1f), maxLines = 1)
        if (detail != null) Txt(detail, style = Type.small, color = Palette.Dusk, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun ChannelRow(
    row: ChannelGroup,
    section: String?,
    favouriteIds: Set<String>,
    actions: Actions,
    onHighlight: (Channel) -> Unit,
    firstFocus: FocusRequester?,
) {
    val d = LocalDimens.current
    val start = contentStart()
    val shown = remember(row) { row.channels.take(row.preview) }
    Column {
        Row(Modifier.padding(start = start, end = d.edge).height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(titleOf(row), style = Type.title, maxLines = 1)
            if (section != null) {
                Spacer(Modifier.width(10.dp))
                Txt(section, color = Palette.Dusk, maxLines = 1)
            }
        }
        Spacer(Modifier.height(10.dp))
        KeepFocusAt(lead = start) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().focusRestorer(),
                contentPadding = PaddingValues(start = start, end = d.edge),
                horizontalArrangement = Arrangement.spacedBy(d.cardGap),
            ) {
                itemsIndexed(shown, key = { _, c -> c.id }, contentType = { _, _ -> "card" }) { index, channel ->
                    // key(): lets the row tell its cards apart when it puts the highlight back where you left it.
                    key(channel.id) {
                        ChannelCard(
                            channel = channel,
                            favourite = channel.id in favouriteIds,
                            onClick = { actions.play(row.channels, index) },
                            onLongClick = { actions.toggleFavourite(channel) },
                            onFocus = { onHighlight(channel) },
                            modifier = Modifier.width(d.cardWidth).then(if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
                        )
                    }
                }
                if (row.channels.size > shown.size) {
                    item(key = "see-all", contentType = "more") {
                        SeeAllCard(row.channels.size, onClick = { actions.openGroup(row.key) }, modifier = Modifier.width(d.cardWidth))
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------- channel grid

/** A scrolling wall of channels with optional header items; used by lists, favourites and search. */
@Composable
fun ChannelGrid(
    favouriteIds: Set<String>,
    actions: Actions,
    modifier: Modifier = Modifier,
    firstFocus: FocusRequester? = null,
    header: (LazyGridScope.() -> Unit)? = null,
    sections: List<Pair<String?, List<Channel>>>,
) {
    val d = LocalDimens.current
    KeepFocusAt(lead = if (d.isTv) 150.dp else 0.dp) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (d.isTv) d.cardWidth - 8.dp else 104.dp),
            modifier = modifier.fillMaxSize().focusRestorer(),
            contentPadding = PaddingValues(start = contentStart(), end = d.edge, top = 8.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(d.cardGap),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            header?.invoke(this)
            sections.forEachIndexed { s, (title, list) ->
                if (title != null) {
                    item(key = "title:$s", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                        Txt(title, style = Type.title, modifier = Modifier.padding(top = if (s == 0) 0.dp else 14.dp))
                    }
                }
                items(list.size, key = { i -> "$s:${list[i].id}" }, contentType = { "card" }) { i ->
                    val channel = list[i]
                    key(channel.id) {
                        ChannelCard(
                            channel = channel,
                            favourite = channel.id in favouriteIds,
                            onClick = { actions.play(list, i) },
                            onLongClick = { actions.toggleFavourite(channel) },
                            // When the list changes order (arranging favourites, a search narrowing) cards glide to their new places.
                            modifier = Modifier
                                .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = if (Motion.full) spring(dampingRatio = 0.9f, stiffness = 380f) else null)
                                .then(if (s == 0 && i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenTitle(title: String, detail: String?, modifier: Modifier = Modifier) {
    val d = LocalDimens.current
    Column(modifier.padding(start = contentStart(), end = d.edge, top = d.top, bottom = 10.dp)) {
        Txt(title, style = if (d.isTv) Type.display else Type.heading, maxLines = 1)
        if (detail != null) Txt(detail, color = Palette.Mist, maxLines = 1)
    }
}

// ---------------------------------------------------------------- browse

@Composable
fun BrowseScreen(catalog: Catalog, actions: Actions) {
    val d = LocalDimens.current
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val tabs = if (catalog.own.isEmpty()) listOf("Categories", "Languages", "Countries") else listOf("Categories", "Languages", "Countries", "Your playlists")
    if (mode >= tabs.size) mode = 0
    val groups = when (mode) { 0 -> catalog.categories; 1 -> catalog.languages; 2 -> catalog.countries; else -> catalog.own }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(tr("Browse"), null)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(start = contentStart(), end = d.edge, bottom = 14.dp).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tabs.forEachIndexed { i, label ->
                key(label) { PillButton(tr(label), onClick = { mode = i }, selected = mode == i) }
            }
        }
        KeepFocusAt(lead = if (d.isTv) 120.dp else 0.dp) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(d.tileWidth),
                modifier = Modifier.fillMaxSize().focusRestorer(),
                contentPadding = PaddingValues(start = contentStart(), end = d.edge, top = 6.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (mode == 0) {
                    item(key = Catalog.ALL) {
                        GroupTile(tr("All channels"), catalog.channels.size, null, onClick = { actions.openGroup(Catalog.ALL) })
                    }
                }
                items(groups, key = { it.key }) { group ->
                    key(group.key) { GroupTile(titleOf(group), group.channels.size, group.badge, onClick = { actions.openGroup(group.key) }) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ favourites

@Composable
fun FavouritesScreen(favourites: List<Channel>, recents: List<Channel>, favouriteIds: Set<String>, actions: Actions) {
    val d = LocalDimens.current
    var arranging by rememberSaveable { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    if (favourites.size < 2 && arranging) { arranging = false; moving = null }

    // Back steps out of arranging before it leaves the screen.
    val screenBack = LocalScreenBack.current
    DisposableEffect(arranging, moving) {
        screenBack.value = if (!arranging) null else ({ if (moving != null) moving = null else arranging = false })
        onDispose { screenBack.value = null }
    }
    BackHandler(enabled = arranging) { if (moving != null) moving = null else arranging = false }
    // Leaving the arranging grid would leave the highlight nowhere; it goes to the button that started it.
    val orderButton = remember { FocusRequester() }
    var wasArranging by remember { mutableStateOf(false) }
    LaunchedEffect(arranging) {
        if (wasArranging && !arranging && d.isTv) orderButton.requestWhenReady()
        wasArranging = arranging
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle(tr("Favourites"), null)
        if (favourites.isEmpty() && recents.isEmpty()) {
            Notice(
                tr("No favourites yet"),
                if (d.isTv) tr("Hold OK on any channel to keep it here.") else tr("Touch and hold any channel to keep it here."),
                Modifier.fillMaxSize(),
            )
            return@Column
        }
        if (favourites.size > 1) {
            Row(
                Modifier.padding(start = contentStart(), end = d.edge, bottom = 12.dp).focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(if (arranging) tr("Done") else tr("Change the order"), onClick = { arranging = !arranging; moving = null }, selected = arranging, modifier = Modifier.focusRequester(orderButton))
                if (arranging) {
                    val name = favourites.firstOrNull { it.id == moving }?.name
                    Txt(
                        when {
                            name == null -> if (d.isTv) tr("Press OK on a channel to pick it up.") else tr("Tap the channel to move.")
                            d.isTv -> tr("Moving {0}: Left and Right move it, OK puts it down.", name)
                            else -> tr("Moving {0}: tap where it should go.", name)
                        },
                        color = Palette.Mist, maxLines = 2,
                    )
                }
            }
        }
        if (arranging) {
            // Only favourites, and a press picks up or drops instead of playing.
            val pick = remember(favourites) {
                Actions(
                    play = { list, i ->
                        val id = list[i].id
                        val held = moving
                        moving = when {
                            held == null -> id
                            held == id || d.isTv -> null
                            else -> { UserStore.moveFavourite(held, i - list.indexOfFirst { it.id == held }); null }
                        }
                    },
                    openGroup = {}, toggleFavourite = {}, refresh = {},
                )
            }
            ChannelGrid(
                favouriteIds = setOfNotNull(moving), // the heart marks the one in hand
                actions = pick,
                sections = listOf(null to favourites),
                modifier = Modifier.onPreviewKeyEvent { event ->
                    val held = moving ?: return@onPreviewKeyEvent false
                    val step = when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> -1
                        KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> 0
                        else -> return@onPreviewKeyEvent false
                    }
                    if (step != 0 && event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) UserStore.moveFavourite(held, step)
                    true // while a channel is in hand the arrows move it, not the highlight
                },
            )
        } else {
            ChannelGrid(
                favouriteIds = favouriteIds,
                actions = actions,
                sections = buildList {
                    if (favourites.isNotEmpty()) add(null to favourites)
                    if (recents.isNotEmpty()) add(tr("Recently watched") to recents)
                },
            )
        }
    }
}

@Composable
fun SearchScreen(catalog: Catalog, favouriteIds: Set<String>, actions: Actions, startWith: String? = null) {
    val d = LocalDimens.current
    val context = LocalContext.current
    var typed by rememberSaveable { mutableStateOf("") }
    val field = rememberTextFieldState()
    fun put(words: String) { typed = words.take(40); field.setTextAndPlaceCursorAtEnd(words.take(40)) }
    LaunchedEffect(startWith) { if (startWith != null) put(startWith) }

    // Speaking a name: the device's own recogniser does the listening, where it has one.
    val listen = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, tr("Say a channel name")) }
    val canSpeak = remember { listen.resolveActivity(context.packageManager) != null }
    val heard = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@rememberLauncherForActivityResult
        val name = spokenName(said)
        put(name)
        catalog.spoken(name)?.let { (list, index) -> actions.play(list, index) } // one clear answer plays straight away
    }
    val speak = { runCatching { heard.launch(listen) }; Unit }
    val query = if (d.isTv) typed else field.text.toString()
    val results = remember(query, catalog) { catalog.search(query) }
    val body: @Composable (Modifier) -> Unit = { modifier ->
        when {
            query.isBlank() -> Notice(tr("Find a channel"), tr("Type part of its name: Asianet, Surya, Kairali, Sony."), modifier)
            results.isEmpty() -> Notice(tr("Nothing called \u201C{0}\u201D", query), tr("Try fewer letters. Names are matched as they are spelt in the list."), modifier)
            // key(query): every new search starts at the top instead of following an old result down the list.
            else -> key(query) { ChannelGrid(favouriteIds = favouriteIds, actions = actions, modifier = modifier, sections = listOf(null to results)) }
        }
    }
    if (d.isTv) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(286.dp).padding(start = contentStart(), top = d.top)) {
                Txt(tr("Search"), style = Type.display)
                Spacer(Modifier.height(10.dp))
                QueryLine(query)
                Spacer(Modifier.height(14.dp))
                RemoteKeyboard(onType = { if (typed.length < 40) typed += it }, onDelete = { typed = typed.dropLast(1) }, onClear = { typed = "" })
                if (canSpeak) {
                    Spacer(Modifier.height(14.dp))
                    PillButton(tr("Say the name"), onClick = speak, icon = Glyphs.Mic)
                }
            }
            Box(Modifier.weight(1f).padding(top = d.top + 8.dp)) { body(Modifier.fillMaxSize()) }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle(tr("Search"), null)
            Row(
                Modifier.padding(horizontal = d.edge).fillMaxWidth().height(48.dp).surface(CircleShape).clip(CircleShape).padding(start = 16.dp, end = if (canSpeak) 4.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, Palette.Mist, size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Txt(tr("Channel name"), color = Palette.Dusk)
                    BasicTextField(
                        state = field,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        inputTransformation = InputTransformation.maxLengthReject(40),
                        textStyle = Type.body.copy(color = Palette.Cotton),
                        cursorBrush = SolidColor(Palette.Kasavu),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (canSpeak) RoundIconButton(Glyphs.Mic, tr("Say a channel name"), speak, size = 40.dp)
            }
            Spacer(Modifier.height(10.dp))
            body(Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun QueryLine(query: String, hint: String = tr("Channel name")) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).surface(RoundedCornerShape(10.dp), Palette.Deep).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Of a text too long for the line the end shows: that is where the typing happens.
        if (query.isEmpty()) Txt(hint, color = Palette.Dusk) else Txt(if (query.length > 44) "\u2026" + query.takeLast(43) else query, style = Type.title, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
        Box(Modifier.padding(start = 2.dp).size(width = 2.dp, height = 20.dp).background(Palette.Kasavu))
    }
}

/** A letter grid driven by the remote. Quicker than the system keyboard and never covers the results. */
@Composable
private fun RemoteKeyboard(onType: (String) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    val keys = "abcdefghijklmnopqrstuvwxyz0123456789"
    val firstKey = remember { FocusRequester() }
    Column(Modifier.focusRestorer(firstKey).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in keys.chunked(6)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (letter in line) {
                    key(letter) {
                        KeyCap(letter.toString(), Modifier.size(38.dp).then(if (letter == 'a') Modifier.focusRequester(firstKey) else Modifier)) { onType(letter.toString()) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            key("space") { KeyCap(tr("space"), Modifier.size(width = 82.dp, height = 38.dp)) { onType(" ") } }
            key("delete") { KeyCap(tr("delete"), Modifier.size(width = 82.dp, height = 38.dp), onClick = onDelete) }
            key("clear") { KeyCap(tr("clear"), Modifier.size(width = 82.dp, height = 38.dp), onClick = onClear) }
        }
    }
}

/** The same for a web address: digits and signs at hand, and the pieces every address has as whole keys. */
@Composable
internal fun LinkKeyboard(onType: (String) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) {
    val firstKey = remember { FocusRequester() }
    var capitals by remember { mutableStateOf(false) }
    Column(Modifier.focusRestorer(firstKey).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in listOf("1234567890-_", "qwertyuiop.=", "asdfghjkl:/?", "zxcvbnm&%+@~")) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (sign in line) key(sign) {
                val shown = (if (capitals) sign.uppercaseChar() else sign).toString()
                KeyCap(shown, Modifier.size(36.dp).then(if (sign == '1') Modifier.focusRequester(firstKey) else Modifier)) { onType(shown) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (piece in listOf("https://", ".com", ".m3u", ".m3u8")) key(piece) { KeyCap(piece, Modifier.size(width = 72.dp, height = 36.dp)) { onType(piece) } }
            key("caps") { KeyCap(if (capitals) "abc" else "ABC", Modifier.size(width = 56.dp, height = 36.dp)) { capitals = !capitals } }
            key("delete") { KeyCap(tr("delete"), Modifier.size(width = 62.dp, height = 36.dp), onClick = onDelete) }
            key("clear") { KeyCap(tr("clear"), Modifier.size(width = 56.dp, height = 36.dp), onClick = onClear) }
        }
    }
}

private val KeyShape = RoundedCornerShape(8.dp)

@Composable
internal fun KeyCap(label: String, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { PressState() }
    Box(
        modifier.pressable(press, label = label, onClick = onClick)
            .then(if (press.focused) Modifier.background(Palette.Kasavu, KeyShape) else Modifier.surface(KeyShape))
            .clip(KeyShape),
        contentAlignment = Alignment.Center,
    ) { Txt(label, style = if (label.length == 1) Type.title else Type.label, color = if (press.focused) Palette.Ink else Palette.Cotton) }
}

// -------------------------------------------------------------- settings

fun formatWhen(time: Long): String {
    val minutes = (System.currentTimeMillis() - time) / 60_000
    return when {
        minutes < 2 -> tr("just now")
        minutes < 60 -> tr("{0} minutes ago", minutes)
        minutes < 120 -> tr("an hour ago")
        minutes < 24 * 60 -> tr("{0} hours ago", minutes / 60)
        else -> tr("on {0}", DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time)))
    }
}

// --------------------------------------------------------- one-off focus

@Composable
fun FocusOnce(requester: FocusRequester?, key: Any?) {
    if (requester == null) return
    LaunchedEffect(key) { requester.requestWhenReady() }
}
