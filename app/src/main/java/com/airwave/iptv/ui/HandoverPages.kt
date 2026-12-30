package com.airwave.iptv.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airwave.iptv.data.OwnList
import com.airwave.iptv.data.Qr
import com.airwave.iptv.data.Receiver
import com.airwave.iptv.data.Sender
import com.airwave.iptv.data.Setup
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.tr
import kotlinx.coroutines.launch

/** Android 17 and later ask before an app may talk to other devices at home. */
private fun homeAllowed(context: Context) =
    Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** Asks for the home network where Android wants that, and carries on whatever the answer. */
@Composable
fun AskHomeNetwork() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (!homeAllowed(context)) ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
}

/** Runs [content] once the home network may be used; asks for it first where Android wants that. */
@Composable
private fun WithHomeNetwork(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(homeAllowed(context)) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
    if (allowed) content()
    else if (refused) Txt(tr("Android didn't let the app reach other devices at home. Allow \"Nearby devices\" for Airwave in Android's settings and open this page again."), color = Palette.Chethi, modifier = Modifier.widthIn(max = 560.dp))
}

/** A page of Settings with a heading and room for whatever it needs. */
@Composable
fun PlainPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val d = LocalDimens.current
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!d.isTv) RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), onBack, Modifier.padding(start = 10.dp))
            ScreenTitle(title, if (d.isTv) tr("Back returns to Settings") else null)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = contentStart(), end = d.edge, bottom = 40.dp)) { content() }
    }
}

@Composable
fun Field(state: TextFieldState, hint: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, longest: Int = 1_000, action: ImeAction = ImeAction.Next) {
    Box(modifier.fillMaxWidth().widthIn(max = 560.dp).surface(RowShape).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (state.text.isEmpty()) Txt(hint, color = Palette.Dusk, maxLines = 1)
        BasicTextField(
            state = state, lineLimits = TextFieldLineLimits.SingleLine, inputTransformation = InputTransformation.maxLengthReject(longest),
            textStyle = Type.body.copy(color = Palette.Cotton), cursorBrush = SolidColor(Palette.Kasavu),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = action, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
    }
}

// ------------------------------------------------------------ own playlists

/** Typing in a playlist's link: with the keyboard on a phone, letter by letter with a remote. */
@Composable
fun AddListPage(onDone: () -> Unit, onReceive: () -> Unit) {
    val d = LocalDimens.current
    val context = LocalContext.current
    var note by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf<OwnList?>(null) }
    fun keep(list: OwnList) { UserStore.addList(list); onDone() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ready?.let(::keep) }
    fun add(link: String, name: String) {
        val url = OwnList.link(link)
        if (url == null) { note = tr("That is not a link. It should start with http:// or https://."); return }
        val list = OwnList(Setup.clean(name).ifEmpty { OwnList.nameFrom(url) }, url)
        // A playlist on a server at home: Android 17 asks before the app may reach it.
        if (OwnList.atHome(url) && !homeAllowed(context)) { ready = list; ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) } else keep(list)
    }
    PlainPage(tr("Add a playlist"), onDone) {
        Txt(
            tr("A playlist is a link to an M3U file, as TV providers and sites that collect channels give out. Its channels get their own row on Home, and it is read again every few hours."),
            color = Palette.Mist, modifier = Modifier.widthIn(max = 560.dp),
        )
        Spacer(Modifier.height(16.dp))
        if (note.isNotEmpty()) { Txt(note, color = Palette.Chethi); Spacer(Modifier.height(12.dp)) }
        if (d.isTv) {
            var typed by rememberSaveable { mutableStateOf("http://") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Column(Modifier.width(520.dp)) {
                    QueryLine(typed, tr("Playlist link"))
                    Spacer(Modifier.height(12.dp))
                    LinkKeyboard(onType = { if (typed.length < 1_000) typed += it }, onDelete = { typed = typed.dropLast(1) }, onClear = { typed = "" })
                    Spacer(Modifier.height(12.dp))
                    PillButton(tr("Add"), onClick = { add(typed, "") }, selected = true)
                }
                Column(Modifier.weight(1f)) {
                    Txt(tr("Easier from your phone"), style = Type.title)
                    Spacer(Modifier.height(4.dp))
                    Txt(tr("Open this and paste the link on the phone instead of typing it here."), color = Palette.Mist)
                    Spacer(Modifier.height(12.dp))
                    val phone = remember { FocusRequester() }
                    PillButton(tr("Use my phone"), onClick = onReceive, modifier = Modifier.focusRequester(phone))
                    LaunchedEffect(Unit) { phone.requestWhenReady() }
                }
            }
        } else {
            val link = rememberTextFieldState()
            val name = rememberTextFieldState()
            @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
            Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(link, tr("Playlist link"), keyboard = KeyboardType.Uri)
                Field(name, tr("Name (you choose)"), longest = 60, action = ImeAction.Done)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(tr("Add"), onClick = { add(link.text.toString(), name.text.toString()) }, selected = true)
                    PillButton(tr("Paste"), onClick = { clipboard.getText()?.text?.let { link.setTextAndPlaceCursorAtEnd(it.trim().take(1_000)) } })
                }
            }
        }
    }
}

// ------------------------------------------------- copying between devices

/** This device waits to be sent something, and shows how. */
@Composable
fun ReceivePage(onBack: () -> Unit) = PlainPage(tr("Copy from another device"), onBack) {
    val d = LocalDimens.current
    val context = LocalContext.current
    WithHomeNetwork {
        val receiver = remember { Receiver(context) }
        DisposableEffect(receiver) { receiver.start(); onDispose { receiver.stop() } }
        val open by receiver.open.collectAsStateWithLifecycle()
        val news by receiver.news.collectAsStateWithLifecycle()
        val here = open
        when (val n = news) {
            null -> {}
            is Receiver.News.Setup -> Txt(tr("Received: {0} favourites and {1} playlists.", n.taken.favourites, n.taken.lists), style = Type.title, color = Palette.Kasavu)
            is Receiver.News.Playlist -> Txt(tr("Received the playlist {0}.", n.name), style = Type.title, color = Palette.Kasavu)
        }
        if (news != null) Spacer(Modifier.height(14.dp))
        if (here == null) {
            Txt(tr("This device isn't on a home network. Connect it to the same Wi-Fi as the other device and open this page again."), color = Palette.Mist, modifier = Modifier.widthIn(max = 560.dp))
        } else {
            val words: @Composable () -> Unit = {
                Txt(tr("The digits"), color = Palette.Mist)
                Txt(here.code.toList().joinToString(" "), style = Type.display.copy(fontSize = Type.display.fontSize * 1.5f, lineHeight = Type.display.lineHeight * 1.5f), color = Palette.Kasavu)
                Spacer(Modifier.height(14.dp))
                Txt(tr("From the Airwave app"), style = Type.title)
                Txt(tr("On the other device open Settings, Copy to another device, and type the digits. Favourites, playlists, hidden channels and your look come over."), color = Palette.Mist)
                Spacer(Modifier.height(14.dp))
                Txt(tr("From any phone"), style = Type.title)
                Txt(tr("Point its camera at the code, or open {0} in its browser, to send a playlist's link.", here.address), color = Palette.Mist)
                Spacer(Modifier.height(14.dp))
                Txt(tr("Both devices have to be on the same Wi-Fi. This works only while this page is open."), color = Palette.Dusk)
            }
            if (d.isTv) Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) { QrCode("http://${here.address}/?c=${here.code}", Modifier.size(230.dp)); Column(Modifier.widthIn(max = 440.dp)) { words() } }
            else Column { words(); Spacer(Modifier.height(20.dp)); QrCode("http://${here.address}/?c=${here.code}", Modifier.size(200.dp)) }
        }
    }
    if (d.isTv) { // something for the remote to stand on
        val back = remember { FocusRequester() }
        Spacer(Modifier.height(20.dp))
        PillButton(tr("Done"), onClick = onBack, modifier = Modifier.focusRequester(back))
        LaunchedEffect(Unit) { back.requestWhenReady() }
    }
}

@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val code = remember(text) { runCatching { Qr.of(text) }.getOrNull() } ?: return
    // Dark on light, with the light border cameras look for.
    Canvas(modifier.background(Color(0xFFF7F2E6), RoundedCornerShape(14.dp)).semantics { contentDescription = "QR" }) {
        val n = code.size + 6
        val cell = kotlin.math.floor(size.minDimension / n)
        val lead = (size.minDimension - cell * code.size) / 2
        for ((y, row) in code.withIndex()) for ((x, dark) in row.withIndex()) if (dark) drawRect(Color.Black, Offset(lead + x * cell, lead + y * cell), Size(cell, cell))
    }
}

/** Sends this device's setup to one whose Receive page is open. */
@Composable
fun SendPage(onBack: () -> Unit) = PlainPage(tr("Copy to another device"), onBack) {
    val context = LocalContext.current
    val d = LocalDimens.current
    val scope = rememberCoroutineScope()
    Txt(tr("On the TV, or whichever device should have your setup, open Settings, Copy from another device. Both have to be on the same Wi-Fi."), color = Palette.Mist, modifier = Modifier.widthIn(max = 560.dp))
    Spacer(Modifier.height(16.dp))
    WithHomeNetwork {
        val sender = remember { Sender(context) }
        DisposableEffect(sender) { sender.look(); onDispose { sender.stop() } }
        val found by sender.found.collectAsStateWithLifecycle()
        var to by remember { mutableStateOf<Sender.Found?>(null) }
        var note by remember { mutableStateOf("") }
        var good by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        val address = rememberTextFieldState()
        val code = rememberTextFieldState()
        LaunchedEffect(found) { if (to == null && found.size == 1) to = found[0] }
        fun send(digits: String) {
            val where = to?.address ?: address.text.toString()
            busy = true; note = ""
            scope.launch {
                val answer = sender.send(where, digits)
                busy = false
                good = answer == Sender.Answer.Done
                note = when (answer) {
                    Sender.Answer.Done -> tr("Sent. The other device has your favourites and playlists now.")
                    Sender.Answer.WrongCode -> tr("Those are not the digits on the other screen.")
                    Sender.Answer.NotThere -> tr("The other device didn't answer. Is its page still open, and is it on the same Wi-Fi?")
                    Sender.Answer.NotAtHome -> tr("That is not an address on your home network.")
                }
            }
        }
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (note.isNotEmpty()) Txt(note, color = if (good) Palette.Kasavu else Palette.Chethi)
            if (good) return@Column
            if (found.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) { Spinner(size = 20.dp); Spacer(Modifier.width(12.dp)); Txt(tr("Looking for it on your Wi-Fi"), color = Palette.Mist) }
            Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in found) key(f.address) { ListRow(f.name, { to = f }, value = f.address, selected = to?.address == f.address) }
            }
            if (d.isTv) {
                if (to != null) { Txt(tr("The four digits on the other screen")); DigitsRow { send(it) } }
                return@Column
            }
            if (to == null) Field(address, tr("Or its address, like 192.168.1.20:8787"), keyboard = KeyboardType.Uri, longest = 40)
            Field(code, tr("The four digits on the other screen"), keyboard = KeyboardType.Number, longest = 4, action = ImeAction.Done)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (busy) tr("Sending") else tr("Send"), onClick = { if (!busy) send(code.text.toString()) }, selected = true, icon = Glyphs.Send)
                if (busy) { Spacer(Modifier.width(14.dp)); Spinner(size = 22.dp) }
            }
        }
    }
}

/** Four digits typed with a remote. */
@Composable
private fun DigitsRow(onWhole: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    QueryLine(typed, "0000")
    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in 1..10) key(n) { KeyCap((n % 10).toString(), Modifier.size(38.dp)) { typed += (n % 10); if (typed.length == 4) { onWhole(typed); typed = "" } } }
    }
}
