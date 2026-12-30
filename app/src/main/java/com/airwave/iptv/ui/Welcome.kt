package com.airwave.iptv.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.BrandMark
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Places
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

private enum class Asked { Country, Language }

/** One country or language to choose. [key] is null for "none". */
private class Place(val key: String?, val name: String, val english: String, val badge: String? = null, private val short: List<String> = emptyList()) {
    /** How well it answers what was typed: a short name such as UAE, then a name that begins with it, then one that holds it. Null for not at all. */
    fun rank(typed: String): Int? = when {
        short.any { it.equals(typed, ignoreCase = true) } -> 0
        name.startsWith(typed, ignoreCase = true) || english.startsWith(typed, ignoreCase = true) -> 1
        name.contains(typed, ignoreCase = true) || english.contains(typed, ignoreCase = true) -> 2
        else -> null
    }
}

private fun countryPlace(code: String, short: List<String> = emptyList()) = Place(code, Words.country(code), CatalogBuilder.countryName(code), CatalogBuilder.flag(code), short)
private fun languagePlace(name: String) = Place(name, Words.language(name), name)

/** Everything there is to choose from, in the order of the menu's own language. */
private class Offer(val places: Places) {
    private val order = compareBy<Place, String>(Collator.getInstance(Words.locale)) { it.name }
    val countries = places.countries.map { countryPlace(it, places.shortNames(it)) }.sortedWith(order)
    val languages = places.languages.map(::languagePlace).sortedWith(order)
}

/**
 * The first thing someone sees after installing: which country and language come first on Home. Both are
 * filled in already and Start has the highlight, so one press is enough. The channel list loads meanwhile,
 * and a choice takes effect as it is made, so Home is ready as soon as it is asked for.
 */
@Composable
fun Welcome(onStart: () -> Unit) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val taste by UserStore.taste.collectAsStateWithLifecycle()
    var asked by rememberSaveable { mutableStateOf<Asked?>(null) }
    var cameFrom by rememberSaveable { mutableStateOf<Asked?>(null) } // back from a list, the highlight returns to what opened it
    val offer by produceState<Offer?>(null, Words.code) { value = withContext(Dispatchers.IO) { Offer(Places.load(context)) } }
    val leave = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    BackHandler(enabled = asked != null) { asked = null }
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).onPreviewKeyEvent { event ->
            // Taken before Compose's own Back handling, which would first park the highlight on an invisible container.
            val e = event.nativeKeyEvent
            if (!d.isTv || leave == null || (e.keyCode != KeyEvent.KEYCODE_BACK && e.keyCode != KeyEvent.KEYCODE_ESCAPE)) return@onPreviewKeyEvent false
            if (e.action == KeyEvent.ACTION_UP) leave.onBackPressed()
            true
        },
    ) {
        Arriving(asked, Modifier.fillMaxSize()) {
            val from = offer
            fun open(what: Asked) { cameFrom = what; asked = what }
            when (asked) {
                null -> Greeting(taste.country, taste.language, cameFrom, onCountry = { open(Asked.Country) }, onLanguage = { open(Asked.Language) }, onStart = onStart)
                Asked.Country -> if (from != null) Chooser(
                    tr("Choose a country"), tr("Find a country"), taste.country, from.countries,
                    likely = remember(from) { from.places.likelyCountries(taste.country).map { countryPlace(it) } },
                    onPick = { UserStore.setHome(taste.language, it); asked = null }, onBack = { asked = null },
                )
                Asked.Language -> if (from != null) Chooser(
                    tr("Choose a language"), tr("Find a language"), taste.language, from.languages,
                    likely = remember(from) { from.places.likelyLanguages(taste.language, taste.country).map(::languagePlace) },
                    onPick = { UserStore.setHome(it, taste.country); asked = null }, onBack = { asked = null },
                )
            }
        }
    }
}

@Composable
private fun Greeting(country: String?, language: String?, cameFrom: Asked?, onCountry: () -> Unit, onLanguage: () -> Unit, onStart: () -> Unit) {
    val d = LocalDimens.current
    val start = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val second = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val words: @Composable () -> Unit = {
            BrandMark(Modifier.size(if (wide) 60.dp else 72.dp))
            Spacer(Modifier.height(if (wide) 14.dp else 20.dp))
            Txt(tr("Welcome to Airwave"), style = if (d.isTv) Type.display else Type.heading, align = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Txt(
                tr("Channels from this country and in this language come first. You can change both later in Settings."),
                color = Palette.Mist, align = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp),
            )
        }
        val countryIs = country?.let(Words::country) ?: tr("None")
        val languageIs = language?.let(Words::language) ?: tr("None")
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = if (wide) d.edge else 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (wide) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            if (wide) {
                words()
                Spacer(Modifier.height(28.dp))
                Row(Modifier.widthIn(max = 620.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    key("country") { Pick(tr("Country"), countryIs, country?.let(CatalogBuilder::flag), onCountry, Modifier.weight(1f).focusRequester(first)) }
                    key("language") { Pick(tr("Language"), languageIs, null, onLanguage, Modifier.weight(1f).focusRequester(second)) }
                }
                Spacer(Modifier.height(22.dp))
                StartButton(onStart, Modifier.widthIn(min = 260.dp).focusRequester(start))
            } else {
                Spacer(Modifier.height(1.dp))
                Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    words()
                    Spacer(Modifier.height(32.dp))
                    key("country") { Pick(tr("Country"), countryIs, country?.let(CatalogBuilder::flag), onCountry, Modifier.fillMaxWidth().focusRequester(first)) }
                    Spacer(Modifier.height(10.dp))
                    key("language") { Pick(tr("Language"), languageIs, null, onLanguage, Modifier.fillMaxWidth().focusRequester(second)) }
                    Spacer(Modifier.height(24.dp))
                }
                StartButton(onStart, Modifier.widthIn(max = 480.dp).fillMaxWidth().focusRequester(start)) // low, where the thumb is
            }
        }
    }
    if (d.isTv) LaunchedEffect(Unit) { (when (cameFrom) { Asked.Country -> first; Asked.Language -> second; null -> start }).requestWhenReady() }
}

/** A choice as it stands, which opens the list to change it. */
@Composable
private fun Pick(label: String, value: String, badge: String?, onClick: () -> Unit, modifier: Modifier) {
    val press = remember { PressState() }
    val scale = focusScale(press, focused = 1.04f)
    val lit = focusGlow(press)
    Row(
        modifier
            .zIndex(if (press.focused) 1f else 0f)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = "$label: $value", onClick = onClick)
            .focusRing(lit, corner = 12.dp, rest = if (Palette.tones.edge == null) Palette.Hairline else Color.Transparent)
            .surface(RowShape, if (press.focused || press.pressed) Palette.ReedHi else Palette.Reed)
            .heightIn(min = 68.dp)
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(label, style = Type.small, color = Palette.Mist, maxLines = 1)
            Row(Modifier.heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (badge != null) { Txt(badge, style = Type.title); Spacer(Modifier.width(8.dp)) }
                Txt(value, style = Type.title, maxLines = 1)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, if (press.focused) Palette.Kasavu else Palette.Mist)
    }
}

/** The one thing most people press here. With a finger it is gold from the start; on a TV gold is the highlight, which it has to begin with. */
@Composable
private fun StartButton(onClick: () -> Unit, modifier: Modifier) {
    val press = remember { PressState() }
    val scale = focusScale(press, focused = 1.05f)
    val gold = press.focused || !LocalDimens.current.isTv
    Box(
        modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .pressable(press, label = tr("Start watching"), onClick = onClick)
            .then(if (gold) Modifier.background(Palette.Kasavu, CircleShape) else Modifier.surface(CircleShape))
            .clip(CircleShape)
            .height(54.dp)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(tr("Start watching"), style = Type.title, color = if (gold) Palette.Ink else Palette.Cotton, maxLines = 1) }
}

/** A full page of choices: the likely ones first, then all by name. A phone can also type to find one. */
@Composable
private fun Chooser(title: String, hint: String, chosen: String?, all: List<Place>, likely: List<Place>, onPick: (String?) -> Unit, onBack: () -> Unit) {
    val d = LocalDimens.current
    val start = remember { FocusRequester() }
    val field = rememberTextFieldState()
    val typed = field.text.toString().trim()
    val none = Place(null, tr("None"), "None")
    val top = if (chosen == null) listOf(none) + likely else likely + none
    val found = remember(typed, all) {
        if (typed.isEmpty()) emptyList()
        else all.mapNotNull { p -> p.rank(typed)?.let { p to it } }.sortedBy { it.second }.map { it.first }
    }
    val sections = if (typed.isEmpty()) listOf(tr("Suggested") to top, tr("A to Z") to all) else listOf(null to found)
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(title, null)
        }
        if (!d.isTv) {
            Row(
                Modifier.padding(horizontal = d.edge).widthIn(max = 560.dp).fillMaxWidth().height(48.dp).surface(CircleShape).clip(CircleShape).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, Palette.Mist, size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (field.text.isEmpty()) Txt(hint, color = Palette.Dusk, maxLines = 1)
                    BasicTextField(
                        state = field, lineLimits = TextFieldLineLimits.SingleLine, inputTransformation = InputTransformation.maxLengthReject(40),
                        textStyle = Type.body.copy(color = Palette.Cotton), cursorBrush = SolidColor(Palette.Kasavu),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (typed.isNotEmpty() && found.isEmpty()) {
            Txt(tr("Nothing called \u201C{0}\u201D", typed), color = Palette.Mist, modifier = Modifier.padding(horizontal = d.edge, vertical = 16.dp))
            return@Column
        }
        KeepFocusAt(lead = if (d.isTv) 120.dp else 0.dp) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (d.isTv) 196.dp else 150.dp),
                modifier = Modifier.fillMaxSize().focusRestorer(start),
                contentPadding = PaddingValues(start = d.edge, end = d.edge, top = 8.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                sections.forEachIndexed { s, (heading, list) ->
                    if (heading != null) item(key = "title:$s", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                        Txt(heading, style = Type.title, modifier = Modifier.padding(top = if (s == 0) 0.dp else 14.dp))
                    }
                    items(list.size, key = { "$s:${list[it].key}" }, contentType = { "place" }) { i ->
                        val place = list[i]
                        key(place.key) { PlaceTile(place, place.key == chosen, { onPick(place.key) }, if (s == 0 && i == 0) Modifier.focusRequester(start) else Modifier) }
                    }
                }
            }
        }
    }
    if (d.isTv) LaunchedEffect(title) { start.requestWhenReady() }
}

@Composable
private fun PlaceTile(place: Place, chosen: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val press = remember { PressState() }
    val ink = press.focused
    Row(
        modifier
            .fillMaxWidth()
            .then(if (ink) Modifier.background(Palette.Kasavu, RowShape) else Modifier.surface(RowShape, if (press.pressed) Palette.ReedHi else Palette.Reed))
            .clip(RowShape)
            .pressable(press, label = place.name, onClick = onClick)
            .height(54.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (place.badge != null) { Txt(place.badge, style = Type.title); Spacer(Modifier.width(10.dp)) }
        Txt(place.name, Modifier.weight(1f), style = Type.button, color = if (ink) Palette.Ink else Palette.Cotton, maxLines = 2)
        if (chosen) Icon(Icons.Filled.Check, if (ink) Palette.Ink else Palette.Kasavu, modifier = Modifier.padding(start = 6.dp), size = 18.dp)
    }
}
