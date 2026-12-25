package com.airwave.iptv.ui

import com.airwave.iptv.data.Look
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import com.airwave.iptv.data.Updates
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Leave
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.Taste
import com.airwave.iptv.data.UserStore

/** The pages behind Settings: each is one list of choices. */
private enum class Page(val title: String) {
    Language("Language on top of Home"),
    Country("Country on Home"),
    Categories("Categories"),
    HiddenChannels("Hidden channels"),
    Leaving("When you leave the player"),
    Appearance("Look"),
}

private class Choice(val key: String, val title: String, val value: String? = null, val selected: Boolean = false, val onClick: () -> Unit)

fun categoryLabel(category: String) = when (category) {
    Taste.NO_CATEGORY -> CatalogBuilder.UNCATEGORISED
    Channel.ADULT -> CatalogBuilder.ADULT_TITLE
    else -> CatalogBuilder.categoryTitle(category)
}

@Composable
fun SettingsScreen(state: RepoState, actions: Actions) {
    val d = LocalDimens.current
    val catalog = state.catalog ?: return
    val taste by UserStore.taste.collectAsStateWithLifecycle()
    val hiddenChannels by UserStore.hiddenChannels.collectAsStateWithLifecycle()
    val hiddenCategories by UserStore.hiddenCategories.collectAsStateWithLifecycle()
    val broken by UserStore.broken.collectAsStateWithLifecycle()
    val hideBroken by UserStore.hideBroken.collectAsStateWithLifecycle()
    val recents by UserStore.recents.collectAsStateWithLifecycle()
    val leave by UserStore.leave.collectAsStateWithLifecycle()
    val look by UserStore.look.collectAsStateWithLifecycle()
    val motion by UserStore.motion.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val installed = remember { Updates.installed(context) }
    val newer by Updates.available.collectAsStateWithLifecycle()
    val checking by Updates.checking.collectAsStateWithLifecycle()
    val checkedAt by Updates.checkedAt.collectAsStateWithLifecycle()
    val guide by UserStore.guide.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    // Coming back from a list of choices, the highlight returns to the line that opened it.
    var cameFrom by remember { mutableStateOf<Page?>(null) }
    val lines = remember { Page.entries.associateWith { FocusRequester() } }
    fun open(target: Page) { cameFrom = target; page = target }
    fun line(target: Page) = Modifier.focusRequester(lines.getValue(target))

    // Back from a list of choices returns to Settings, on a remote as on a phone.
    val screenBack = LocalScreenBack.current
    DisposableEffect(page) {
        screenBack.value = if (page != null) ({ page = null }) else null
        onDispose { screenBack.value = null }
    }
    BackHandler(enabled = page != null) { page = null }

    val current = page
    if (current != null) {
        val choices: List<Choice> = when (current) {
            Page.Language -> listOf(Choice("none", "None", "Home starts with the country's rows", taste.language == null) { UserStore.setHome(null, UserStore.homeCountry); page = null }) +
                catalog.languages.map { g -> Choice(g.key, g.title, formatCount(g.channels.size), taste.language == g.title) { UserStore.setHome(g.title, UserStore.homeCountry); page = null } }
            Page.Country -> listOf(Choice("none", "None", "Home goes straight to the world's categories", taste.country == null) { UserStore.setHome(UserStore.homeLanguage, null); page = null }) +
                catalog.countries.filter { it.key != "country:" }.map { g ->
                    val code = g.key.substringAfter("country:")
                    Choice(g.key, listOfNotNull(g.badge, g.title).joinToString(" "), formatCount(g.channels.size), taste.country == code) { UserStore.setHome(UserStore.homeLanguage, code); page = null }
                }
            Page.Categories -> (state.categories + Taste.NO_CATEGORY + Channel.ADULT).map { c ->
                val hidden = c in hiddenCategories
                Choice(c, categoryLabel(c), if (hidden) "Hidden" else null, !hidden) { UserStore.setCategoryHidden(c, !hidden) }
            }
            Page.HiddenChannels -> hiddenChannels.map { id -> id to (catalog.channel(id)?.name ?: id) }.sortedBy { it.second.lowercase() }.map { (id, name) ->
                Choice(id, name, "Press to show it again") { UserStore.setChannelHidden(id, false) }
            }
            Page.Leaving -> Leave.entries.map { Choice(it.name, it.title, it.detail, leave == it) { UserStore.setLeave(it); page = null } }
            // Stays on the page: each look is tried on as it is chosen.
            Page.Appearance -> Look.entries.map { Choice(it.name, it.title, it.detail, look == it) { UserStore.setLook(it) } }
        }
        Arriving(current, Modifier.fillMaxSize(), always = true) {
            ChoicePage(current.title, choices, onBack = { page = null }, empty = "Nothing is hidden. To hide a channel, open Options while watching it.")
        }
        return
    }

    val first = remember { FocusRequester() }
    if (d.isTv) LaunchedEffect(Unit) { cameFrom?.let { lines.getValue(it).requestWhenReady() } }
    Column(
        // Coming in from the side menu lands where you last were, or on the first button.
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).focusRestorer(cameFrom?.let(lines::getValue) ?: first).focusGroup().padding(bottom = 40.dp),
    ) {
        ScreenTitle("Settings", null)
        Column(Modifier.padding(start = contentStart(), end = d.edge)) {
        Column(Modifier.widthIn(max = 560.dp)) {
            Txt("Channel list", style = Type.title)
            Spacer(Modifier.height(6.dp))
            Txt(
                "Channels and their links come from the public iptv-org list. The app checks it every few hours while it is open, " +
                    "so anything added, repaired or removed there changes here too.",
                color = Palette.Mist,
            )
            Spacer(Modifier.height(14.dp))
            Txt("${formatCount(catalog.channels.size)}, last checked ${formatWhen(catalog.updatedAt)}")
            if (state.error != null) {
                Spacer(Modifier.height(6.dp))
                Txt(state.error, color = Palette.Chethi)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (state.refreshing) "Checking" else "Check for changes now", onClick = { if (!state.refreshing) actions.refresh() }, icon = Icons.Filled.Refresh, modifier = Modifier.focusRequester(first))
                if (state.refreshing) {
                    Spacer(Modifier.width(14.dp))
                    Spinner(size = 22.dp)
                }
            }
        }
        Section("Look", "How the app is dressed and how it moves, on this device.") {
            ListRow("Look", { open(Page.Appearance) }, line(Page.Appearance), value = look.title)
            ListRow("Animations", { UserStore.setMotion(!motion) }, value = if (motion) "On" else "Fewer. Screens and the highlight change at once.")
        }
        Section("Programme guide", "While a channel plays, its name comes with what is on now and next, and Options has the hours ahead. " +
            "The listings come from public guides kept by volunteers (Broadcast Atlas, and TechieSneh's guide for India), so they cover the " +
            "better-known channels only, and a channel no guide knows shows nothing.") {
            ListRow("Show what's on", { UserStore.setGuide(!guide) }, value = if (guide) "On" else "Off", selected = guide)
        }
        Section("Your Home", "Home opens on one language, then one country, then the rest of the world.") {
            ListRow("Language on top", { open(Page.Language) }, line(Page.Language), value = taste.language ?: "None")
            ListRow("Country", { open(Page.Country) }, line(Page.Country), value = taste.country?.let { listOfNotNull(CatalogBuilder.flag(it), CatalogBuilder.countryName(it)).joinToString(" ") } ?: "None")
        }
        Section("Hidden", "Hide whole categories here. To hide one channel, open Options while watching it.") {
            ListRow("Categories", { open(Page.Categories) }, line(Page.Categories), value = if (hiddenCategories.isEmpty()) "All shown" else "${hiddenCategories.size} hidden: " + hiddenCategories.map(::categoryLabel).sorted().joinToString(", "))
            ListRow("Hidden channels", { open(Page.HiddenChannels) }, line(Page.HiddenChannels), value = if (hiddenChannels.isEmpty()) "None" else formatCount(hiddenChannels.size))
        }
        Section("Channels that didn't play", "A channel that fails to start here is drawn faint for three days, or until it plays again.") {
            ListRow("Hide them instead", { UserStore.setHideBroken(!hideBroken) }, value = if (hideBroken) "On. Favourites stay, faint." else "Off", selected = hideBroken)
            if (broken.isNotEmpty()) ListRow("Forget them", { UserStore.forgetBroken() }, value = "${formatCount(broken.size)} marked now")
        }
        if (recents.isNotEmpty()) {
            Section("Watch again", null) {
                ListRow("Clear the list", { UserStore.clearRecents() }, value = "${formatCount(recents.size)} watched lately")
            }
        }
        if (!d.isTv) {
            Section("Leaving the player", "What happens when you press Home or switch to another app while a channel is playing.") {
                ListRow("When you leave", { open(Page.Leaving) }, line(Page.Leaving), value = leave.title)
            }
        }
        Section("This app", "Installed from a file, so no store keeps it up to date: Airwave looks for its own new versions once a day.") {
            ListRow(
                "Version", { Updates.check(context, byHand = true) },
                value = when {
                    checking -> "$installed. Looking for a newer one"
                    newer != null -> "$installed. ${newer?.version} is ready: press to get it"
                    checkedAt > 0 -> "$installed. Nothing newer, checked ${formatWhen(checkedAt)}"
                    else -> "$installed. Press to look for a newer one"
                },
            )
        }
        Column(Modifier.widthIn(max = 560.dp).padding(top = 28.dp)) {
            Txt("Good to know", style = Type.title)
            Spacer(Modifier.height(6.dp))
            Txt(
                (if (d.isTv) "Hold OK on a channel to add it to Favourites. While watching, press Up or Down to change channel and OK for the channel list. "
                else "Touch and hold a channel to add it to Favourites. While watching, tap the picture for the channel list. ") +
                    "Streams are run by the broadcasters, so some will be offline or limited to their own country at times.",
                color = Palette.Mist,
            )
        }
        }
    }
}

@Composable
private fun Section(title: String, about: String?, rows: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 560.dp).padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(title, style = Type.title)
        if (about != null) Txt(about, color = Palette.Mist)
        Spacer(Modifier.height(2.dp))
        rows()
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
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(title, if (d.isTv) "Back returns to Settings" else null)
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
