package com.airwave.iptv.ui

import android.Manifest
import android.os.Build
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Reminder
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val HALF_HOUR = 30 * 60_000L
private const val SPAN = 24 * 60 * 60_000L

/** One channel's line in the guide. */
private class Line(val channel: Channel, val list: List<Guide.Programme>)

/** What of the day is in view. [offset] is read only while placing and drawing, so sliding along the day rebuilds nothing. */
@Stable
private class Clockface(val from: Long, val perMinute: Float, val window: Float) {
    var offset by mutableFloatStateOf(0f)
    val most = (SPAN / 60_000f * perMinute - window).coerceAtLeast(0f)
    fun x(time: Long) = (time - from) / 60_000f * perMinute
    fun slide(by: Float): Float { val before = offset; offset = (offset + by).coerceIn(0f, most); return offset - before }
    /** The half hour at the left edge: programmes are composed by the half hour, not by the pixel. */
    val step by derivedStateOf { (offset / (30 * perMinute)).toInt() }
    val shown = (window / (30 * perMinute)).toInt() + 2
}

/** Which channels the guide shows. */
private class Pick(val key: String, val title: String, val fits: (Channel) -> Boolean)

/**
 * What is on, channel by channel, over the next hours. With a remote the whole grid is one thing to
 * focus and the arrows walk its programmes; with a finger it slides both ways and a tap opens a card.
 */
@Composable
fun GuideScreen(catalog: Catalog, favourites: Set<String>, actions: Actions) {
    val d = LocalDimens.current
    val on by UserStore.guide.collectAsStateWithLifecycle()
    val board by Guide.board.collectAsStateWithLifecycle()
    val filling by Guide.filling.collectAsStateWithLifecycle()
    // Opening this page is asking for the guide: it is fetched even on mobile data.
    LaunchedEffect(on) { if (on) Guide.fill(mayDownload = true) }

    if (!on) {
        Notice(tr("The guide is switched off"), tr("It shows what is on now and later, where a public guide knows."), Modifier.fillMaxSize()) {
            PillButton(tr("Switch it on"), onClick = { UserStore.setGuide(true) })
        }
        return
    }
    val schedules = board?.schedules
    if (schedules.isNullOrEmpty()) {
        if (filling || schedules == null) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Spinner()
            Spacer(Modifier.height(16.dp))
            Txt(tr("Fetching the guide"), color = Palette.Mist)
        } else Notice(tr("No guide just now"), tr("The public guides couldn't be reached, or none of them covers the channels in your list. It is tried again by itself."), Modifier.fillMaxSize())
        return
    }

    val taste = catalog.taste
    val picks = remember(board, catalog, Words.code) {
        val known = catalog.channels.filter { it.id in schedules }
        listOfNotNull(
            Pick("all", tr("All")) { true },
            Pick("fav", tr("Favourites")) { it.id in favourites },
            taste.language?.let { l -> Pick("lang", Words.language(l)) { c -> l in c.languages } },
            taste.country?.let { l -> Pick("country", Words.country(l)) { c -> l == c.country } },
        ).plus(listOf("Movies", "Entertainment", "Music", "Sports", "News", "Kids").map { c -> Pick("cat:$c", categoryLabel(c)) { c in it.categories } })
            .filter { p -> p.key == "all" || known.count(p.fits) >= 2 }
    }
    var picked by rememberSaveable { mutableStateOf("all") }
    val pick = picks.firstOrNull { it.key == picked } ?: picks.first()
    val lines = remember(board, catalog, pick.key) {
        val loved = favourites.toHashSet()
        // The order Home has them in: own playlists, the home language, the home country, then the rest by name.
        val rank = HashMap<String, Int>()
        for (row in catalog.home) if (row.key.startsWith("own:") || row.key.startsWith("home:lang") || row.key == "home:country-all") for (c in row.channels) rank.putIfAbsent(c.id, rank.size)
        catalog.channels.filter { it.id in schedules && pick.fits(it) }
            .sortedBy { c -> if (c.id in loved) -1 else rank[c.id] ?: Int.MAX_VALUE }
            .map { Line(it, schedules.getValue(it.id).list) }
    }

    Column(Modifier.fillMaxSize()) {
        if (!d.isTv) ScreenTitle(tr("Guide"), null)
        GuideGrid(lines, actions) {
            val chosen = remember { FocusRequester() } // coming up from the grid lands on the button in force
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = contentStart(), end = d.edge, bottom = 12.dp).focusRestorer(chosen).focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { for (p in picks) key(p.key) { PillButton(p.title, onClick = { picked = p.key }, selected = p.key == pick.key, modifier = if (p.key == pick.key) Modifier.focusRequester(chosen) else Modifier) } }
        }
    }
}

@Composable
private fun GuideGrid(lines: List<Line>, actions: Actions, pills: @Composable () -> Unit) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val set by Reminders.all.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(Guide.clock()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = Guide.clock() } }
    val from = remember(now / HALF_HOUR) { now / HALF_HOUR * HALF_HOUR }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun remind(line: Line, p: Guide.Programme) {
        val on = Reminders.toggle(context, Reminder(line.channel.id, line.channel.name, p.title, p.start, p.stop))
        if (on && Build.VERSION.SDK_INT >= 33 && !d.isTv) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        Toast.makeText(context, if (on) tr("You'll be reminded at {0}", Reminders.timeOf(p.start)) else tr("Reminder removed"), Toast.LENGTH_SHORT).show()
    }
    fun watch(line: Line) = actions.play(lines.map { it.channel }, lines.indexOf(line))

    // Where the remote is: a line, and a moment in time the arrows keep to while moving up and down.
    var row by remember(lines) { mutableIntStateOf(0) }
    var moment by remember(lines) { mutableLongStateOf(now) }
    var lit by remember { mutableStateOf(false) }
    val line = lines.getOrNull(row)
    val chosen = line?.let { at(it.list, maxOf(moment, now), now) }
    var card by remember { mutableStateOf<Pair<Line, Guide.Programme>?>(null) } // a finger's choice

    if (d.isTv) Chosen(line, chosen, now, set.any { r -> r.channelId == line?.channel?.id && r.start == chosen?.start }, Modifier.padding(start = contentStart(), end = d.edge, top = d.top))
    pills()

    if (lines.isEmpty()) return
    val nameWidth = if (d.isTv) 176.dp else 84.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val start = if (d.isTv) contentStart() else 12.dp
        val window = with(density) { (maxWidth - start - nameWidth).toPx() }
        val face = remember(from, window, density) { Clockface(from, with(density) { (if (d.isTv) 5.4.dp else 3.8.dp).toPx() }, window) }

        // Keep the chosen line third from the top, and the chosen programme in view.
        LaunchedEffect(row, lit) { if (lit) list.glide((row - 2).coerceAtLeast(0), Motion.full) }
        LaunchedEffect(chosen?.start, row, face) {
            val p = chosen ?: return@LaunchedEffect
            if (!lit) return@LaunchedEffect
            val left = face.x(maxOf(p.start, from))
            val right = face.x(p.stop)
            val to = when {
                left < face.offset -> left
                right > face.offset + window -> minOf(left, right - window * 0.75f)
                else -> return@LaunchedEffect
            }.coerceIn(0f, face.most)
            if (Motion.full) Animatable(face.offset).animateTo(to, Motion.spec(Motion.FAST)) { face.offset = value } else face.offset = to
        }

        val slide = rememberScrollableState { by -> -face.slide(-by) }
        val held = remember { booleanArrayOf(false) }
        val gold = Palette.Kasavu
        Column(
            Modifier.fillMaxSize().testTag("guide")
                .scrollable(slide, Orientation.Horizontal)
                .onFocusChanged { lit = it.isFocused }
                .onKeyEvent { event ->
                    val e = event.nativeKeyEvent
                    val down = e.action == KeyEvent.ACTION_DOWN
                    val l = line ?: return@onKeyEvent false
                    when (e.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> { if (row == 0) return@onKeyEvent false; if (down) row--; true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (down && row < lines.lastIndex) row++; true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (down && chosen != null) l.list.firstOrNull { it.start > chosen.start && it.start < from + SPAN }?.let { moment = it.start }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            val before = l.list.lastOrNull { chosen != null && it.start < chosen.start && it.stop > now }
                            if (before == null) { moment = now; return@onKeyEvent false } // on to the menu
                            if (down) moment = maxOf(before.start, now)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                            if (down && e.repeatCount == 0) held[0] = true
                            if (!down && held[0]) { held[0] = false; if (chosen == null || chosen.start <= now) watch(l) else remind(l, chosen) }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(d.isTv),
        ) {
            Hours(face, start + nameWidth, Modifier.fillMaxWidth().height(26.dp))
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (d.isTv) 27.dp else 40.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(lines.size, key = { lines[it].channel.id }, contentType = { "line" }) { i ->
                        val l = lines[i]
                        val here = lit && i == row
                        Row(Modifier.fillMaxWidth().height(if (d.isTv) 54.dp else 58.dp).padding(start = start)) {
                            Station(l.channel, here, nameWidth, onTap = { watch(l) })
                            Strip(
                                l, face, now, chosen = if (here) chosen else null,
                                reminded = { p -> set.any { it.channelId == l.channel.id && it.start == p.start } },
                                onTap = { p -> if (d.isTv) { row = i; moment = maxOf(p.start, now); if (p.start <= now) watch(l) else remind(l, p) } else card = l to p },
                            )
                        }
                    }
                }
                // The present: one line down through every channel.
                val left = with(density) { (start + nameWidth).toPx() }
                Box(Modifier.fillMaxSize().drawBehind {
                    val x = left + face.x(now) - face.offset
                    if (x >= left) drawLine(gold.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                })
            }
        }
        val away by remember(face) { derivedStateOf { face.offset > window * 0.6f } }
        if (!d.isTv) AnimatedVisibility(away && card == null, Modifier.align(Alignment.BottomEnd).padding(16.dp), enter = fadeIn(), exit = fadeOut()) {
            PillButton(tr("Now"), onClick = { scope.launch { Animatable(face.offset).animateTo(0f, Motion.spec(Motion.BASE)) { face.offset = value } } }, selected = true)
        }
        // A finger's choice opens as a card from below, with what can be done about it.
        val open = card
        if (open != null) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { card = null } })
        var last by remember { mutableStateOf(open) }
        if (open != null) last = open
        AnimatedVisibility(open != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(Motion.spec(Motion.BASE)) { it } + fadeIn(), exit = slideOutVertically(Motion.spec(Motion.FAST)) { it } + fadeOut()) {
            last?.let { (l, p) ->
                Card(l.channel, p, now, set.any { it.channelId == l.channel.id && it.start == p.start }, onWatch = { card = null; watch(l) }, onRemind = { remind(l, p) }, onClose = { card = null })
            }
        }
        BackHandler(card != null) { card = null }
        val screenBack = LocalScreenBack.current
        DisposableEffect(card != null) { if (card != null) screenBack.value = { card = null }; onDispose { screenBack.value = null } }
    }
}

/** The programme that covers [moment], or the nearest one that has not ended. */
private fun at(list: List<Guide.Programme>, moment: Long, now: Long): Guide.Programme? =
    list.firstOrNull { it.start <= moment && it.stop > moment } ?: list.firstOrNull { it.start > moment } ?: list.lastOrNull { it.stop > now }

private suspend fun androidx.compose.foundation.lazy.LazyListState.glide(to: Int, smooth: Boolean) {
    // Holding the key down moves faster than an animation can follow: then it jumps.
    if (smooth && kotlin.math.abs(firstVisibleItemIndex - to) < 4) animateScrollToItem(to) else scrollToItem(to)
}

/** TV: what the remote is on, in full. */
@Composable
private fun Chosen(line: Line?, p: Guide.Programme?, now: Long, reminded: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxWidth().height(118.dp)) {
        if (line == null) return@Column
        Txt(p?.title ?: line.channel.name, style = Type.heading, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        if (p != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(span(p), color = Palette.Kasavu, maxLines = 1)
                Txt(line.channel.name, color = Palette.Mist, maxLines = 1)
                Txt(
                    if (p.start <= now) tr("Press OK to watch") else if (reminded) tr("Reminder set. Press OK to remove it") else tr("Press OK to be reminded"),
                    color = Palette.Dusk, maxLines = 1,
                )
            }
            Spacer(Modifier.height(4.dp))
            Txt(p.desc.ifEmpty { p.sub }, color = Palette.Mist, maxLines = 2, modifier = Modifier.widthIn(max = 720.dp))
        }
    }
}

fun span(p: Guide.Programme) = "${Reminders.timeOf(p.start)} – ${Reminders.timeOf(p.stop)}"

/** The half hours along the top. */
@Composable
private fun Hours(face: Clockface, lead: Dp, modifier: Modifier) {
    val half = 30 * face.perMinute
    val first = face.step
    Box(modifier.padding(start = lead).clipToBounds()) {
        for (i in first..(first + face.shown)) key(i) {
            Txt(
                Reminders.timeOf(face.from + i * HALF_HOUR), style = Type.small, color = Palette.Mist, maxLines = 1,
                modifier = Modifier.offset { IntOffset((i * half - face.offset).roundToInt() + 4.dp.roundToPx(), 3.dp.roundToPx()) },
            )
        }
    }
}

/** The channel at the start of its line. A tap plays it. */
@Composable
private fun Station(channel: Channel, here: Boolean, width: Dp, onTap: () -> Unit) {
    val d = LocalDimens.current
    Row(
        Modifier.width(width).fillMaxHeight().padding(end = 8.dp).pointerInput(channel.id) { detectTapGestures { onTap() } }
            .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = channel.name; onClick { onTap(); true } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(if (d.isTv) 68.dp else 76.dp).height(if (d.isTv) 40.dp else 44.dp).clip(CellShape).border(1.dp, if (here) Palette.Cotton else Palette.Hairline, CellShape)) {
            LogoPlate(channel, Modifier.fillMaxSize())
        }
        if (d.isTv) {
            Spacer(Modifier.width(10.dp))
            Txt(channel.name, style = Type.label, color = if (here) Palette.Cotton else Palette.Mist, maxLines = 2)
        }
    }
}

private val CellShape = RoundedCornerShape(8.dp)

/** A channel's programmes, each as wide as it is long. Only those near the window are built. */
@Composable
private fun Strip(line: Line, face: Clockface, now: Long, chosen: Guide.Programme?, reminded: (Guide.Programme) -> Boolean, onTap: (Guide.Programme) -> Unit) {
    val step = face.step
    val shown = remember(line, face, step) {
        val a = face.from + (step - 1) * HALF_HOUR
        val b = face.from + (step + face.shown) * HALF_HOUR
        line.list.filter { it.stop > a && it.start < b && it.stop > face.from }
    }
    Layout(
        content = { for (p in shown) key(p.start) { Cell(p, face, now, p === chosen, reminded(p), onTap) } },
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) { cells, room ->
        val gap = 3.dp.roundToPx()
        val height = room.maxHeight
        val spots = shown.map { p -> val x = face.x(maxOf(p.start, face.from)); x to (face.x(p.stop) - x - gap).roundToInt().coerceAtLeast(2) }
        val placed = cells.mapIndexed { i, cell -> cell.measure(Constraints.fixed(spots[i].second, height)) }
        layout(room.maxWidth, height) {
            val slid = face.offset // read here and nowhere earlier: sliding only places again
            placed.forEachIndexed { i, cell -> cell.place((spots[i].first - slid).roundToInt(), 0) }
        }
    }
}

@Composable
private fun Cell(p: Guide.Programme, face: Clockface, now: Long, chosen: Boolean, reminded: Boolean, onTap: (Guide.Programme) -> Unit) {
    val live = p.start <= now && p.stop > now
    val left = face.x(maxOf(p.start, face.from))
    val wide = face.x(p.stop) - left
    val gone = if (live) ((now - maxOf(p.start, face.from)).toFloat() / (p.stop - maxOf(p.start, face.from))) else 0f
    val pad = with(LocalDensity.current) { 10.dp.toPx() }
    val passed = Palette.Kasavu.copy(alpha = 0.13f)
    Box(
        Modifier.fillMaxSize()
            .then(if (chosen) Modifier.background(Palette.Kasavu, CellShape) else Modifier.surface(CellShape, if (live) Palette.ReedHi else Palette.Reed))
            .clip(CellShape)
            .drawWithContent { if (!chosen && gone > 0f) drawRect(passed, size = size.copy(width = size.width * gone)); drawContent() }
            .pointerInput(p) { detectTapGestures { onTap(p) } }
            .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = "${p.title}, ${span(p)}"; onClick { onTap(p); true } },
        contentAlignment = Alignment.CenterStart,
    ) {
        // A programme that began before the window's edge keeps its title in view.
        Row(
            Modifier.graphicsLayer { translationX = (face.offset - left).coerceIn(0f, (wide - 3 * pad).coerceAtLeast(0f)) }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                Txt(p.title, style = Type.label, color = if (chosen) Palette.Ink else Palette.Cotton, maxLines = 1)
                Txt(Reminders.timeOf(p.start), style = Type.small, color = if (chosen) Palette.Ink else Palette.Dusk, maxLines = 1)
            }
            if (reminded) { Spacer(Modifier.width(6.dp)); Icon(Glyphs.Bell, if (chosen) Palette.Ink else Palette.Kasavu, size = 16.dp) }
        }
    }
}

/** Phone: a tapped programme and what to do about it. */
@Composable
private fun Card(channel: Channel, p: Guide.Programme, now: Long, reminded: Boolean, onWatch: () -> Unit, onRemind: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Column(
        Modifier.fillMaxWidth().background(Palette.Deep, shape).border(1.dp, Palette.Hairline, shape).clip(shape).pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 64.dp, height = 36.dp).clip(CellShape).border(1.dp, Palette.Hairline, CellShape)) { LogoPlate(channel, Modifier.fillMaxSize()) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(channel.name, style = Type.label, color = Palette.Mist, maxLines = 1)
                Txt(span(p), style = Type.label, color = Palette.Kasavu, maxLines = 1)
            }
            RoundIconButton(Icons.Filled.Close, tr("Close"), onClose, size = 36.dp)
        }
        Spacer(Modifier.height(12.dp))
        Txt(p.title, style = Type.title, maxLines = 2)
        if (p.sub.isNotEmpty()) Txt(p.sub, color = Palette.Mist, maxLines = 1)
        if (p.desc.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Txt(p.desc, color = Palette.Mist, maxLines = 5) }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (p.start <= now) PillButton(tr("Watch"), onClick = onWatch, selected = true)
            else {
                PillButton(if (reminded) tr("Remove the reminder") else tr("Remind me"), onClick = onRemind, icon = Glyphs.Bell, selected = !reminded)
                PillButton(tr("Watch the channel"), onClick = onWatch)
            }
        }
    }
}
