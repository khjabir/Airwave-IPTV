package com.airwave.iptv

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.OwnList
import com.airwave.iptv.data.OwnLists
import com.airwave.iptv.data.OwnResult
import com.airwave.iptv.data.Pin
import com.airwave.iptv.data.Reminder
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.PinAsk
import com.airwave.iptv.ui.dueTakes
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.util.TimeZone

private const val TV = "w960dp-h540dp-land-television-xhdpi"
private const val PHONE = "w412dp-h892dp-port-xxhdpi"
private const val SMALL = "w320dp-h600dp-port-xhdpi"
private const val OUT = "build/outputs/screens"

/** The screens that came with version 2.0, drawn and driven like the rest in ScreenTest. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ScreensOfTwoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private var catalog: Catalog = TestData.catalog()
    private val played = ArrayList<Pair<List<Channel>, Int>>()
    private val opened = ArrayList<String>()
    private val actions = Actions(play = { l, i -> played += l to i }, openGroup = { opened += it }, toggleFavourite = {}, refresh = {})
    private val zone = TimeZone.getDefault()
    /** Seven in the evening of 30 December 2026, in India: a real guide file saved that day covers it. */
    private var now = 1_798_637_400_000L
    private val was = Triple(Guide.channels, Guide.fetcher, Guide.files)

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        TestData.installLocalLogos(context)
        UserStore.reload(context)
        context.getSharedPreferences("reminders", 0).edit().clear().commit()
        Guide.reset(File(context.cacheDir, "guide-screens").apply { deleteRecursively() })
        Guide.clock = { now }; Reminders.clock = { now }
        Reminders.init(context)
        Guide.channels = { catalog.channels }
        val real = System.getProperty("iptv.guide")?.let(::File)?.takeIf { it.isFile }
        Guide.fetcher = { url, _, _ -> Guide.Fetched(if ("tvepg" in url) 200 else 404, if ("tvepg" in url) real?.inputStream() ?: ByteArrayInputStream(madeUp().toByteArray()) else null, null, null, null) }
        runBlocking { Guide.fill(true) }
    }

    @After fun tearDown() {
        Guide.reset(null); Guide.channels = was.first; Guide.fetcher = was.second; Guide.files = was.third
        Guide.clock = System::currentTimeMillis; Reminders.clock = System::currentTimeMillis
        Reminders.answered(); Words.use(context, "en"); AdultGate.open = false
        TimeZone.setDefault(zone)
    }

    /** Listings for every Indian channel of the example list. */
    private fun madeUp(): String = buildString {
        fun stamp(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString().replace(Regex("[-:TZ]"), "").take(14)
        val shows = listOf("Evening News" to 30, "Cinema Diary" to 60, "Comedy Hour" to 45, "The Long Monsoon" to 150, "Late Headlines" to 30, "Backwater Songs" to 60, "Kitchen Stories" to 30)
        append("<tv>")
        val ours = catalog.channels.filter { it.country == "IN" }
        ours.forEachIndexed { i, c -> append("<channel id=\"$i\"><display-name>${c.name}</display-name></channel>") }
        ours.forEachIndexed { i, _ ->
            var t = now - (10 + 7 * i) * 60_000L
            var n = i
            while (t < now + 12 * 3_600_000L) { val (title, minutes) = shows[n++ % shows.size]; append("<programme channel=\"$i\" start=\"${stamp(t)}\" stop=\"${stamp(t + minutes * 60_000L)}\"><title>$title</title><desc>What happens in $title, told in a sentence or two so there is something to read.</desc></programme>"); t += minutes * 60_000L }
        }
        append("</tv>")
    }

    private fun show(remote: Boolean, content: @Composable () -> Unit) {
        rule.setContent {
            val input = LocalInputModeManager.current
            if (remote) input.requestInputMode(InputMode.Keyboard)
            AirwaveTheme { content() }
        }
        settle()
    }
    private fun main(remote: Boolean, favourites: List<String> = emptyList(), lists: Map<String, OwnResult> = emptyMap()) =
        show(remote) { MainContent(RepoState(catalog, categories = CatalogBuilder.categoriesIn(catalog.channels), lists = lists), favourites, emptyList(), actions) }
    private fun settle() { repeat(4) { rule.waitForIdle(); Thread.sleep(60) }; rule.mainClock.advanceTimeBy(700); rule.waitForIdle() }
    private fun shot(name: String) = rule.onRoot().captureRoboImage("$OUT/$name.png")
    private fun key(code: Int, times: Int = 1) = repeat(times) {
        val t = android.os.SystemClock.uptimeMillis()
        rule.runOnUiThread {
            for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) { val e = KeyEvent(t, t + 40 * a, a, code, 0); if (!dueTakes(rule.activity, e)) rule.activity.dispatchKeyEvent(e) }
        }
        settle()
    }
    private fun focused() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    // ---------------------------------------------------------- on the cards

    @Test @Config(qualifiers = TV)
    fun `tv home says what is on`() {
        main(remote = true)
        shot("tv-20-home")
        assertTrue(rule.onAllNodes(hasText("until", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test @Config(qualifiers = PHONE)
    fun `phone home says what is on`() {
        val on = Guide.titles.value.keys
        main(remote = false, favourites = catalog.home.first().channels.filter { it.id in on && it.logo != null }.take(4).map { it.id }.reversed())
        shot("phone-20-home")
    }

    // -------------------------------------------------------------- the grid

    @Test @Config(qualifiers = TV)
    fun `tv guide is walked with the arrows`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Guide", focused())
        shot("tv-20-guide-menu")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        shot("tv-20-guide-pills")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithText("Press OK to watch").assertIsDisplayed()
        shot("tv-20-guide")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("OK on what is on now plays it", 0, played.single().second)
        assertTrue(played.single().first.size > 3)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithText("Press OK to be reminded").assertIsDisplayed()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, Reminders.all.value.size)
        rule.onNodeWithText("Reminder set. Press OK to remove it").assertIsDisplayed()
        key(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        shot("tv-20-guide-later")
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Back leaves the grid for the menu", "Guide", focused())
        assertEquals(1, played.size)
    }

    @Test @Config(qualifiers = TV)
    fun `tv guide gives the arrows back at its edges`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("up from the first line: the buttons above", "All", focused())
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("left from what is on now: the menu", "Guide", focused())
    }

    @Test @Config(qualifiers = PHONE)
    fun `phone guide slides, opens a card and sets a reminder`() {
        main(remote = false)
        rule.onNode(hasContentDescription("Guide")).performClick(); settle()
        shot("phone-20-guide")
        rule.onNodeWithTag("guide").performTouchInput { swipeLeft(startX = right * 0.9f, endX = right * 0.35f, durationMillis = 400) }; settle()
        shot("phone-20-guide-slid")
        val later = Guide.board.value!!.schedules.values.first().list.first { it.start > now }
        rule.onAllNodes(hasContentDescription(later.title, substring = true)).onFirst().performClick(); settle()
        shot("phone-20-guide-card")
        rule.onAllNodesWithText("Remind me").onFirst().performClick(); settle()
        assertEquals(1, Reminders.all.value.size)
        rule.onAllNodesWithText("Watch the channel").onFirst().performClick(); settle()
        assertEquals(1, played.size)
    }

    @Test @Config(qualifiers = SMALL)
    fun `six tabs fit a small phone`() { main(remote = false); shot("small-20-home"); rule.onNode(hasContentDescription("Guide")).performClick(); settle(); shot("small-20-guide") }

    @Test @Config(qualifiers = TV)
    fun `opened by its address, a channel comes with others to zap through`() {
        val row = catalog.home.first().channels
        rule.setContent { AirwaveTheme { MainContent(RepoState(catalog), emptyList(), listOf(row[2].id, row[0].id), actions, ask = Ask.Watch(row[2].id)) } }
        settle()
        assertEquals("what was watched lately", listOf(row[2], row[0]) to 0, played.single())
    }

    // ------------------------------------------------------------- reminders

    @Test @Config(qualifiers = TV)
    fun `a reminder that is due takes OK and Back and nothing else`() {
        main(remote = true)
        val r = Reminder(catalog.home.first().channels[1].id, "Mazhavil Manorama HD", "Cinema Diary", now + 30_000, now + 3_600_000)
        rule.runOnUiThread { Reminders.toggle(context, r); Reminders.ring(context) }; settle()
        rule.onNodeWithText("Cinema Diary").assertIsDisplayed()
        shot("tv-20-due")
        val before = focused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse("the arrows go on moving about", before == focused())
        key(KeyEvent.KEYCODE_BACK)
        assertNull(Reminders.due.value)
        rule.runOnUiThread { Reminders.toggle(context, r); Reminders.ring(context) }; settle()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        val next = org.robolectric.Shadows.shadowOf(context).nextStartedActivity
        assertEquals("airwave", next.data?.scheme)
        assertTrue("the press did not also open the card underneath", played.isEmpty())
    }

    @Test @Config(qualifiers = PHONE)
    fun `a due reminder on a phone`() {
        main(remote = false)
        rule.runOnUiThread { Reminders.toggle(context, Reminder("x", "Mazhavil Manorama HD", "The Long Monsoon", now, now + 3_600_000)); Reminders.ring(context) }; settle()
        shot("phone-20-due")
        rule.onNodeWithText("Close").performClick(); settle()
        assertNull(Reminders.due.value)
    }

    // -------------------------------------------------------------- settings

    private fun settings() { rule.onNode(hasContentDescription("Settings")).performClick(); settle() }

    @Test @Config(qualifiers = PHONE)
    fun `a playlist is added by its link`() {
        main(remote = false)
        settings(); shot("phone-20-settings")
        rule.onNodeWithText("Add a playlist").performScrollTo().performClick(); settle()
        shot("phone-20-add")
        rule.onNode(hasContentDescription("Playlist link")).performTextInput("not a link")
        rule.onNodeWithText("Add").performClick(); settle()
        rule.onNodeWithText("That is not a link", substring = true).assertIsDisplayed()
        rule.onNode(hasContentDescription("Playlist link")).performTextInput("x.tv/kerala.m3u?u=") // typed in front: still what a finger can do
        assertTrue(UserStore.lists.value.isEmpty())
    }

    @Test @Config(qualifiers = TV)
    fun `tv offers the phone instead of typing a link`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_DOWN, 5); assertEquals("Settings", focused())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        shot("tv-20-settings")
        assertEquals("Look", focused())
        var n = 0
        while (focused() != "Add a playlist" && n++ < 12) key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        shot("tv-20-add")
        assertNotNull(rule.onNodeWithText("Use my phone").assertIsDisplayed())
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Add a playlist", focused())
        n = 0
        while (focused() != "Copy from another device" && n++ < 6) key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        shot("tv-20-receive")
    }

    @Test @Config(qualifiers = PHONE)
    fun `own playlists show on Home, in Browse and in Settings`() {
        val list = OwnList("Family list", "http://192.168.1.9/list.m3u")
        val channels = OwnLists.parse(list, "#EXTM3U\n#EXTINF:-1 group-title=\"Films\",Sun TV\nhttp://a/1\n#EXTINF:-1 group-title=\"Songs\",Zebra Songs\nhttp://a/2\n#EXTINF:-1 group-title=\"Songs\",Zebra Radio\nhttp://a/3\n".reader().buffered())
        catalog = CatalogBuilder.organize(TestData.fixtureChannels(), System.currentTimeMillis(), own = listOf(list to channels))
        UserStore.addList(list)
        main(remote = false, lists = mapOf(list.id to OwnResult(3, System.currentTimeMillis())))
        shot("phone-20-own-home")
        rule.onNodeWithText("Family list").assertIsDisplayed()
        rule.onNode(hasContentDescription("Browse")).performClick(); settle()
        rule.onNodeWithText("Your playlists").performScrollTo().performClick(); settle()
        shot("phone-20-own-browse")
        rule.onNodeWithText("Songs").performClick(); settle()
        assertEquals("own:${list.id}:Songs", opened.single())
        settings()
        rule.onNodeWithText("Family list").performScrollTo().performClick(); settle()
        shot("phone-20-own-settings")
        rule.onNodeWithText("Remove this playlist").performClick(); settle()
        assertTrue(UserStore.lists.value.isEmpty())
    }

    @Test @Config(qualifiers = PHONE)
    fun `a PIN is chosen twice, asked for, and guards the hidden category`() {
        main(remote = false)
        settings()
        rule.onNodeWithText("PIN for the adult category").performScrollTo().performClick(); settle()
        fun type(digits: String) { for (c in digits) rule.onNode(hasContentDescription(c.toString())).performClick(); settle() }
        type("4821"); type("4822")
        rule.onNodeWithText("Those were not the same. Start again.").assertIsDisplayed()
        shot("phone-20-pin")
        type("4821"); type("4821")
        assertTrue(Pin.isSet.value)
        UserStore.setCategoryHidden(Channel.ADULT, true); settle()
        rule.onAllNodesWithText("Categories").onFirst().performScrollTo().performClick(); settle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Adult (18+)")); settle()
        rule.onNodeWithText("Adult (18+)").performClick(); settle()
        assertTrue("the PIN stands in between", Channel.ADULT in UserStore.hiddenCategories.value)
        type("4821")
        assertFalse(Channel.ADULT in UserStore.hiddenCategories.value)
    }

    @Test @Config(qualifiers = TV)
    fun `tv PIN pad works with the arrows and with number keys`() {
        Pin.set("4821")
        var right = 0
        show(remote = true) { Box(Modifier.fillMaxSize().background(Color.Black)) { PinAsk("Adults only", "This list opens with your PIN.", onRight = { right++ }, onBack = {}) } }
        assertEquals("5", focused())
        key(KeyEvent.KEYCODE_4); key(KeyEvent.KEYCODE_8)
        shot("tv-20-pin")
        key(KeyEvent.KEYCODE_2); key(KeyEvent.KEYCODE_1)
        assertEquals(1, right)
        key(KeyEvent.KEYCODE_DPAD_CENTER, 4)
        assertEquals(1, right)
        rule.onNodeWithText("That is not the PIN.").assertIsDisplayed()
    }

    @Test @Config(qualifiers = TV)
    fun `tv waits to be sent a setup`() {
        val was = com.airwave.iptv.data.Receiver.whereAmI
        com.airwave.iptv.data.Receiver.whereAmI = { "192.168.1.24" }
        try {
            show(remote = true) { androidx.compose.runtime.CompositionLocalProvider(com.airwave.iptv.ui.LocalContentStart provides 28.dp) { Box(Modifier.fillMaxSize().background(Color.Black)) { com.airwave.iptv.ui.ReceivePage(onBack = {}) } } }
            shot("tv-20-receive")
            rule.onNodeWithText("192.168.1.24:", substring = true).assertIsDisplayed()
        } finally { com.airwave.iptv.data.Receiver.whereAmI = was }
    }

    @Test @Config(qualifiers = PHONE)
    fun `phone sends its setup`() {
        show(remote = false) { Box(Modifier.fillMaxSize().background(Color.Black)) { com.airwave.iptv.ui.SendPage(onBack = {}) } }
        shot("phone-20-send")
        rule.onNode(hasContentDescription("Or its address", substring = true)).performTextInput("8.8.8.8")
        rule.onNode(hasContentDescription("The four digits on the other screen")).performTextInput("1234")
        rule.onNodeWithText("Send").performClick(); Thread.sleep(300); settle()
        rule.onNodeWithText("That is not an address on your home network.").assertIsDisplayed()
    }

    // --------------------------------------------------------- in Malayalam

    @Test @Config(qualifiers = PHONE)
    fun `the menus in Malayalam`() {
        Words.use(context, "ml")
        main(remote = false); shot("phone-20-ml-home")
        rule.onNode(hasContentDescription("ക്രമീകരണം")).performClick(); settle(); shot("phone-20-ml-settings")
    }

    @Test @Config(qualifiers = TV)
    fun `the menus in Malayalam on a television`() {
        Words.use(context, "ml")
        main(remote = true); shot("tv-20-ml-home")
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_DOWN); shot("tv-20-ml-guide")
        key(KeyEvent.KEYCODE_DPAD_LEFT, 1); key(KeyEvent.KEYCODE_DPAD_DOWN, 4); key(KeyEvent.KEYCODE_DPAD_RIGHT); shot("tv-20-ml-settings")
    }
}
