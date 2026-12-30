package com.airwave.iptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Checker
import com.airwave.iptv.data.Leave
import com.airwave.iptv.data.Look
import com.airwave.iptv.data.Pin
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.Taste
import com.airwave.iptv.data.Updates
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr

/** The pages behind Settings. */
private enum class Page(val title: String) {
    Appearance("Look"),
    Tongue("Menu language"),
    Language("Language on top of Home"),
    Country("Country on Home"),
    AddList("Add a playlist"),
    OneList("Your playlists"),
    Reminders("Reminders"),
    Categories("Categories"),
    HiddenChannels("Hidden channels"),
    NewPin("Choose a PIN"),
    DropPin("Remove the PIN"),
    ShowAdult("Adult (18+)"),
    Send("Copy to another device"),
    Receive("Copy from another device"),
    Leaving("When you leave the player"),
}

private class Choice(val key: String, val title: String, val value: String? = null, val selected: Boolean = false, val onClick: () -> Unit)

@Composable
fun SettingsScreen(state: RepoState, actions: Actions) {
    val d = LocalDimens.current
    val catalog = state.catalog ?: return
    val context = LocalContext.current
    val taste by UserStore.taste.collectAsStateWithLifecycle()
    val hiddenChannels by UserStore.hiddenChannels.collectAsStateWithLifecycle()
    val hiddenCategories by UserStore.hiddenCategories.collectAsStateWithLifecycle()
    val lists by UserStore.lists.collectAsStateWithLifecycle()
    val leave by UserStore.leave.collectAsStateWithLifecycle()
    val look by UserStore.look.collectAsStateWithLifecycle()
    val tongue by UserStore.tongue.collectAsStateWithLifecycle()
    val reminders by Reminders.all.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var listShown by rememberSaveable { mutableStateOf("") }
    // Coming back from a page, the highlight returns to the line that opened it.
    var cameFrom by remember { mutableStateOf<Page?>(null) }
    val lines = remember { Page.entries.associateWith { FocusRequester() } }
    fun open(target: Page) { cameFrom = target; page = target }
    fun line(target: Page) = Modifier.focusRequester(lines.getValue(target))
    val close = { page = null }

    // Back from a page returns to Settings, on a remote as on a phone.
    val screenBack = LocalScreenBack.current
    DisposableEffect(page) {
        screenBack.value = if (page != null) close else null
        onDispose { screenBack.value = null }
    }
    BackHandler(enabled = page != null) { page = null }

    val current = page
    when (current) {
        null -> {}
        Page.AddList -> { AddListPage(onDone = close, onReceive = { page = Page.Receive }); return }
        Page.Send -> { SendPage(close); return }
        Page.Receive -> { ReceivePage(close); return }
        Page.NewPin -> { PinChoose(onChosen = { Pin.set(it); page = null }, onBack = close); return }
        Page.DropPin -> { PinAsk(tr("Remove the PIN"), tr("Type the PIN to remove it."), onRight = { Pin.remove(); page = null }, onBack = close); return }
        Page.ShowAdult -> { PinAsk(tr("Adults only"), tr("Type the PIN to show this category again."), onRight = { UserStore.setCategoryHidden(Channel.ADULT, false); page = Page.Categories }, onBack = { page = Page.Categories }); return }
        else -> {
            val choices: List<Choice> = when (current) {
                Page.Language -> listOf(Choice("none", tr("None"), tr("Home starts with the country's rows"), taste.language == null) { UserStore.setHome(null, UserStore.homeCountry); page = null }) +
                    catalog.languages.map { g -> Choice(g.key, titleOf(g), formatCount(g.channels.size), taste.language == g.title) { UserStore.setHome(g.title, UserStore.homeCountry); page = null } }
                Page.Country -> listOf(Choice("none", tr("None"), tr("Home goes straight to the world's categories"), taste.country == null) { UserStore.setHome(UserStore.homeLanguage, null); page = null }) +
                    catalog.countries.filter { it.key != "country:" }.map { g ->
                        val code = g.key.substringAfter("country:")
                        Choice(g.key, listOfNotNull(g.badge, titleOf(g)).joinToString(" "), formatCount(g.channels.size), taste.country == code) { UserStore.setHome(UserStore.homeLanguage, code); page = null }
                    }
                Page.Categories -> (state.categories + Taste.NO_CATEGORY + Channel.ADULT).map { c ->
                    val hidden = c in hiddenCategories
                    Choice(c, categoryLabel(c), if (hidden) tr("Hidden") else null, !hidden) {
                        // With a PIN set, bringing the adult category back asks for it.
                        if (hidden && c == Channel.ADULT && Pin.isSet.value) page = Page.ShowAdult else UserStore.setCategoryHidden(c, !hidden)
                    }
                }
                Page.HiddenChannels -> hiddenChannels.map { id -> id to (catalog.channel(id)?.name ?: id.substringAfterLast(':')) }.sortedBy { it.second.lowercase() }.map { (id, name) ->
                    Choice(id, name, tr("Press to show it again")) { UserStore.setChannelHidden(id, false) }
                }
                Page.Reminders -> reminders.map { r -> Choice(r.key, r.title, tr("{0} on {1}", Reminders.dayAndTime(r.start), r.channel) + ". " + tr("Press to remove it")) { Reminders.toggle(context, r) } }
                Page.OneList -> {
                    val list = lists.firstOrNull { it.id == listShown }
                    if (list == null) emptyList() else listOf(
                        Choice("open", tr("Show its channels")) { page = null; actions.openGroup("own:${list.id}") },
                        Choice("again", tr("Read it again now"), listState(state, list.id)) { actions.refresh() },
                        Choice("remove", tr("Remove this playlist"), list.url.take(80)) { UserStore.removeList(list.id); page = null },
                    )
                }
                Page.Leaving -> Leave.entries.map { Choice(it.name, tr(it.title), tr(it.detail), leave == it) { UserStore.setLeave(it); page = null } }
                // Stays on the page: each look is tried on as it is chosen.
                Page.Appearance -> Look.entries.map { Choice(it.name, tr(it.title), tr(it.detail), look == it) { UserStore.setLook(it) } }
                Page.Tongue -> (listOf(Words.Tongue("", tr("Same as this device"))) + Words.TONGUES).map { t ->
                    Choice(t.code.ifEmpty { "device" }, t.name, null, tongue == t.code) { UserStore.setTongue(t.code); Words.use(context, t.code) }
                }
                else -> emptyList()
            }
            Arriving(current, Modifier.fillMaxSize(), always = true) {
                ChoicePage(
                    if (current == Page.OneList) lists.firstOrNull { it.id == listShown }?.name ?: tr(current.title) else tr(current.title), choices, onBack = close,
                    empty = if (current == Page.Reminders) tr("No reminders set. In the guide, pick a programme that comes later.") else tr("Nothing is hidden. To hide a channel, open Options while watching it."),
                )
            }
            return
        }
    }

    val first = remember { FocusRequester() }
    if (d.isTv) LaunchedEffect(Unit) { cameFrom?.let { lines.getValue(it).requestWhenReady() } }
    Column(
        // Coming in from the side menu lands where you last were, or on the first line.
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).focusRestorer(cameFrom?.let(lines::getValue) ?: first).focusGroup().padding(bottom = 40.dp),
    ) {
        ScreenTitle(tr("Settings"), null)
        Column(Modifier.padding(start = contentStart(), end = d.edge)) {
            Section(tr("Look"), tr("How the app is dressed and how it moves, on this device."), top = 6) {
                val motion by UserStore.motion.collectAsStateWithLifecycle()
                ListRow(tr("Look"), { open(Page.Appearance) }, line(Page.Appearance).focusRequester(first), value = tr(look.title))
                ListRow(tr("Animations"), { UserStore.setMotion(!motion) }, value = if (motion) tr("On") else tr("Fewer. Screens and the highlight change at once."))
                ListRow(tr("Menu language"), { open(Page.Tongue) }, line(Page.Tongue), value = if (tongue.isEmpty()) tr("Same as this device") else Words.TONGUES.first { it.code == Words.code }.name)
            }
            Section(tr("Your Home"), tr("Home opens on one language, then one country, then the rest of the world.")) {
                val resumes by UserStore.resumes.collectAsStateWithLifecycle()
                ListRow(tr("Language on top"), { open(Page.Language) }, line(Page.Language), value = taste.language?.let(Words::language) ?: tr("None"))
                ListRow(tr("Country"), { open(Page.Country) }, line(Page.Country), value = taste.country?.let { listOfNotNull(CatalogBuilder.flag(it), Words.country(it)).joinToString(" ") } ?: tr("None"))
                ListRow(tr("Open on the last channel"), { UserStore.setResumes(!resumes) }, value = if (resumes) tr("On. The app starts playing what you watched last.") else tr("Off. The app opens on Home."), selected = resumes)
            }
            Section(tr("Your playlists"), tr("Have a playlist of your own? Add its link and its channels join the app, in their own row and in Search.")) {
                for (l in lists) key(l.id) {
                    ListRow(l.name, { listShown = l.id; open(Page.OneList) }, if (l.id == listShown) line(Page.OneList) else Modifier, value = listState(state, l.id))
                }
                ListRow(tr("Add a playlist"), { open(Page.AddList) }, line(Page.AddList), value = tr("A link to an M3U file"))
            }
            Section(tr("Copy your setup"), tr("Favourites, playlists, hidden channels and your look, from one device to another over your home Wi-Fi.")) {
                if (!d.isTv) ListRow(tr("Copy to another device"), { open(Page.Send) }, line(Page.Send), value = tr("From this phone to your TV"))
                ListRow(tr("Copy from another device"), { open(Page.Receive) }, line(Page.Receive), value = if (d.isTv) tr("From your phone to this TV") else tr("Shows the digits the other device asks for"))
                if (d.isTv) ListRow(tr("Copy to another device"), { open(Page.Send) }, line(Page.Send))
            }
            Section(
                tr("Programme guide"),
                tr("What is on now stands under each channel, and the Guide page has the hours ahead. The listings come from public guides kept by volunteers (Broadcast Atlas, and TechieSneh's guide for India), so they cover the better-known channels only."),
            ) {
                val guide by UserStore.guide.collectAsStateWithLifecycle()
                ListRow(tr("Show what's on"), { UserStore.setGuide(!guide) }, value = if (guide) tr("On") else tr("Off"), selected = guide)
                ListRow(tr("Reminders"), { open(Page.Reminders) }, line(Page.Reminders), value = if (reminders.isEmpty()) tr("None") else reminders.first().let { tr("{0} set. Next: {1}", reminders.size, it.title) })
            }
            Section(tr("Channels that don't play"), tr("On Wi-Fi, the channels you are likely to pick are tried in the background, and any that don't answer here are drawn faint. So is one that fails while you watch, for three days or until it plays again.")) {
                val broken by UserStore.broken.collectAsStateWithLifecycle()
                val hideBroken by UserStore.hideBroken.collectAsStateWithLifecycle()
                val early by UserStore.checksEarly.collectAsStateWithLifecycle()
                val check by Checker.progress.collectAsStateWithLifecycle()
                ListRow(tr("Try channels in the background"), { UserStore.setChecksEarly(!early); if (!early) Checker.menusInFront(context) else Checker.rest() }, value = if (early) tr("On") else tr("Off"), selected = early)
                val c = check
                ListRow(
                    tr("Try them now"), { if (c?.running != true || !c.byHand) Checker.checkNow() },
                    value = when {
                        c == null -> tr("Your favourites and the first channels of each Home row")
                        c.offline -> tr("The internet connection doesn't answer. Try again later.")
                        c.running -> tr("{0} of {1} tried", c.done, c.of)
                        else -> tr("{0} tried, {1} don't answer", c.of, c.dead)
                    },
                )
                ListRow(tr("Hide them instead"), { UserStore.setHideBroken(!hideBroken) }, value = if (hideBroken) tr("On. Favourites stay, faint.") else tr("Off"), selected = hideBroken)
                if (broken.isNotEmpty()) ListRow(tr("Forget them"), { UserStore.forgetBroken() }, value = tr("{0} marked now", formatCount(broken.size)))
            }
            Section(tr("Hidden"), tr("Hide whole categories here. To hide one channel, open Options while watching it.")) {
                val pin by Pin.isSet.collectAsStateWithLifecycle()
                ListRow(tr("Categories"), { open(Page.Categories) }, line(Page.Categories), value = if (hiddenCategories.isEmpty()) tr("All shown") else tr("{0} hidden: {1}", hiddenCategories.size, hiddenCategories.map(::categoryLabel).sorted().joinToString(", ")))
                ListRow(tr("Hidden channels"), { open(Page.HiddenChannels) }, line(Page.HiddenChannels), value = if (hiddenChannels.isEmpty()) tr("None") else formatCount(hiddenChannels.size))
                ListRow(
                    tr("PIN for the adult category"), { open(if (pin) Page.DropPin else Page.NewPin) }, line(if (pin) Page.DropPin else Page.NewPin),
                    value = if (pin) tr("On. Press to remove it.") else tr("Off. Press to choose four digits."), selected = pin,
                )
            }
            val recents by UserStore.recents.collectAsStateWithLifecycle()
            if (recents.isNotEmpty()) {
                Section(tr("Watch again"), null) {
                    ListRow(tr("Clear the list"), { UserStore.clearRecents() }, value = tr("{0} watched lately", formatCount(recents.size)))
                }
            }
            if (!d.isTv) {
                Section(tr("Leaving the player"), tr("What happens when you press Home or switch to another app while a channel is playing.")) {
                    ListRow(tr("When you leave"), { open(Page.Leaving) }, line(Page.Leaving), value = tr(leave.title))
                }
            }
            Section(
                tr("Channel list"),
                tr("Channels and their links come from the public iptv-org list. The app checks it every few hours while it is open, so anything added, repaired or removed there changes here too."),
            ) {
                ListRow(
                    if (state.refreshing) tr("Checking") else tr("Check for changes now"), { if (!state.refreshing) actions.refresh() },
                    value = if (state.error != null) tr(state.error) else tr("{0}, last checked {1}", formatCount(catalog.channels.size), formatWhen(catalog.updatedAt)),
                )
            }
            Section(tr("This app"), tr("Installed from a file, so no store keeps it up to date: Airwave looks for its own new versions once a day.")) {
                val installed = remember { Updates.installed(context) }
                val newer by Updates.available.collectAsStateWithLifecycle()
                val checking by Updates.checking.collectAsStateWithLifecycle()
                val checkedAt by Updates.checkedAt.collectAsStateWithLifecycle()
                ListRow(
                    tr("Version"), { Updates.check(context, byHand = true) },
                    value = "$installed. " + when {
                        checking -> tr("Looking for a newer one")
                        newer != null -> tr("{0} is ready: press to get it", newer?.version.orEmpty())
                        checkedAt > 0 -> tr("Nothing newer, checked {0}", formatWhen(checkedAt))
                        else -> tr("Press to look for a newer one")
                    },
                )
            }
            Column(Modifier.widthIn(max = 560.dp).padding(top = 28.dp)) {
                Txt(tr("Good to know"), style = Type.title)
                Spacer(Modifier.height(6.dp))
                Txt(
                    if (d.isTv) tr("Hold OK on a channel to add it to Favourites. While watching, press Up or Down to change channel and OK for the channel list. Streams are run by the broadcasters, so some will be offline or limited to their own country at times.")
                    else tr("Touch and hold a channel to add it to Favourites. While watching, tap the picture for the channel list. Streams are run by the broadcasters, so some will be offline or limited to their own country at times."),
                    color = Palette.Mist,
                )
            }
        }
    }
}

/** How one of the viewer's playlists stands. */
private fun listState(state: RepoState, id: String): String {
    val r = state.lists[id] ?: return tr("Reading it")
    return when {
        r.problem != null && r.count > 0 -> tr("{0} from before. {1}", formatCount(r.count), tr(r.problem))
        r.problem != null -> tr(r.problem)
        else -> tr("{0}, read {1}", formatCount(r.count), formatWhen(r.at))
    }
}

@Composable
private fun Section(title: String, about: String?, top: Int = 28, rows: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 560.dp).padding(top = top.dp)) {
        Txt(title, style = Type.title)
        if (about != null) {
            Spacer(Modifier.height(4.dp))
            Txt(about, color = Palette.Mist)
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { rows() }
    }
}

/** A titled list of choices that takes over the Settings area until one is picked or Back is pressed. */
@Composable
private fun ChoicePage(title: String, choices: List<Choice>, onBack: () -> Unit, empty: String) {
    val d = LocalDimens.current
    val start = remember { FocusRequester() }
    val startAt = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (startAt - 2).coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(title, if (d.isTv) tr("Back returns to Settings") else null)
        }
        if (choices.isEmpty()) {
            Txt(empty, color = Palette.Mist, modifier = Modifier.padding(start = contentStart(), end = d.edge).widthIn(max = 560.dp))
            return@Column
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().focusRestorer(start),
            contentPadding = PaddingValues(start = contentStart(), end = d.edge, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(choices.size, key = { choices[it].key }) { i ->
                val c = choices[i]
                key(c.key) {
                    ListRow(c.title, c.onClick, Modifier.widthIn(max = 560.dp).then(if (i == startAt) Modifier.focusRequester(start) else Modifier), value = c.value, selected = c.selected)
                }
            }
        }
    }
    if (d.isTv) LaunchedEffect(title) { start.requestWhenReady() }
}
