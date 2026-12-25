package com.airwave.iptv

import androidx.compose.ui.test.performScrollTo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.airwave.iptv.data.CatalogBuilder
import android.app.Application
import androidx.compose.ui.graphics.Color
import com.airwave.iptv.ui.Motion
import com.airwave.iptv.data.Look
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import com.airwave.iptv.ui.UpdatePrompt
import com.airwave.iptv.player.ScreenFinder
import com.airwave.iptv.player.RemoteState
import com.airwave.iptv.player.RemoteScreen
import com.airwave.iptv.data.Update
import com.airwave.iptv.data.Install
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.speech.RecognizerIntent
import android.content.pm.ResolveInfo
import android.content.pm.ActivityInfo
import android.content.Intent
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.Aspect
import com.airwave.iptv.player.Menu
import com.airwave.iptv.player.PlayerScreen
import com.airwave.iptv.player.PlayerSession
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-xhdpi"
private const val PHONE = "w412dp-h892dp-port-xxhdpi"
private const val PHONE_LAND = "w892dp-h412dp-land-xxhdpi"
private const val OUT = "build/outputs/screens"

/**
 * Renders the real screens off-device and drives them with remote keys.
 * Pictures land in app/build/outputs/screens for a look by eye.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val catalog: Catalog by lazy { TestData.catalog() }
    private val played = ArrayList<Pair<List<Channel>, Int>>()
    private val opened = ArrayList<String>()
    private val hearted = ArrayList<Channel>()
    private val actions = Actions(
        play = { list, i -> played += list to i },
        openGroup = { opened += it },
        toggleFavourite = { hearted += it },
        refresh = {},
    )

    @Before fun setUp() {
        TestData.installLocalLogos(ApplicationProvider.getApplicationContext())
        UserStore.reload(ApplicationProvider.getApplicationContext()) // every test starts with nothing chosen
    }

    private fun show(remote: Boolean, content: @Composable () -> Unit) {
        rule.setContent {
            val input = LocalInputModeManager.current
            if (remote) input.requestInputMode(InputMode.Keyboard)
            AirwaveTheme { Box(Modifier.fillMaxSize().background(Palette.Night)) { content() } }
        }
        settle()
    }

    private fun main(remote: Boolean, favourites: List<String> = emptyList(), recents: List<String> = emptyList()) =
        show(remote) { MainContent(RepoState(catalog, categories = CatalogBuilder.categoriesIn(catalog.channels)), favourites, recents, actions) }

    /** Lets logos decode and focus animations finish. */
    private fun settle() {
        repeat(4) { rule.waitForIdle(); Thread.sleep(60) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun shot(name: String) = rule.onRoot().captureRoboImage("$OUT/$name.png")

    private fun key(code: Int, holdRepeats: Int = 0) {
        val t = android.os.SystemClock.uptimeMillis()
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            for (r in 1..holdRepeats) rule.activity.dispatchKeyEvent(KeyEvent(t, t + 400L * r, KeyEvent.ACTION_DOWN, code, r))
            rule.activity.dispatchKeyEvent(KeyEvent(t, t + 60 + 400L * holdRepeats, KeyEvent.ACTION_UP, code, 0))
        }
        settle()
    }

    private fun focusedLabel(): String? {
        val nodes = rule.onAllNodes(isFocused()).fetchSemanticsNodes()
        return nodes.firstOrNull()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    }

    private val firstRow get() = catalog.home.first().channels

    // ------------------------------------------------------------ remote

    @Test @Config(qualifiers = TV)
    fun `tv starts on the first Malayalam channel and the remote moves as expected`() {
        main(remote = true)
        assertEquals(firstRow[0].name, focusedLabel())
        shot("tv_home")

        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(firstRow[1].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(firstRow[2].name, focusedLabel())

        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val second = catalog.home[1].channels
        assertTrue("landed on ${focusedLabel()}", focusedLabel() in second.map { it.name })
        shot("tv_home_second_row")

        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("a row remembers where you were", firstRow[2].name, focusedLabel())

        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val inSecond = focusedLabel()
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Home", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("back from the menu to the row you left, got ${focusedLabel()}", focusedLabel() in second.map { it.name })
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(firstRow[2].name, focusedLabel())

        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, played.size)
        assertEquals(firstRow[2].id, played[0].first[played[0].second].id)

        key(KeyEvent.KEYCODE_DPAD_CENTER, holdRepeats = 2)
        assertEquals("holding OK adds a favourite and does not play", 1, played.size)
        assertEquals(listOf(firstRow[2].id), hearted.map { it.id })
    }

    @Test @Config(qualifiers = TV)
    fun `tv menu is one press left and back steps out`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(firstRow[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Home", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("right from the menu returns to the channel you left", firstRow[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Home", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Browse", focusedLabel())
        rule.onNodeWithText("Categories").assertIsDisplayed()
        shot("tv_browse_menu")

        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("focus entered Browse, got ${focusedLabel()}", focusedLabel() !in Tab.entries.map { it.label })
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        shot("tv_browse")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, opened.size)

        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Browse", focusedLabel())
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Home", focusedLabel())
        rule.onAllNodesWithText("Malayalam").onFirst().assertIsDisplayed()
    }

    @Test @Config(qualifiers = TV)
    fun `tv search types with the remote`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("Search", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("a", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        // s is on the fourth row, first column
        repeat(3) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("s", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.onNodeWithText("as").assertIsDisplayed()
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(catalog.search("as").first().name))).onFirst().assertIsDisplayed()
        shot("tv_search")
        repeat(6) { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("right of the keyboard are the matches, got ${focusedLabel()}", focusedLabel() in catalog.search("as").map { it.name })
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("left returns to the keyboard, got ${focusedLabel()}", focusedLabel()?.length == 1)
    }

    @Test @Config(qualifiers = TV)
    fun `tv other screens`() {
        val favs = firstRow.take(5).map { it.id }
        main(remote = true, favourites = favs, recents = catalog.home[3].channels.take(4).map { it.id })
        shot("tv_home_with_favourites")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Favourites", focusedLabel())
        shot("tv_favourites")
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Settings", focusedLabel())
        shot("tv_settings")
    }

    @Test @Config(qualifiers = TV)
    fun `tv channel list`() {
        val group = catalog.home.first { it.key == "home:country-movies" }
        show(remote = true) { GridContent(group, emptySet(), actions, onBack = {}) }
        assertEquals(group.channels[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_RIGHT)
        shot("tv_list")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, played.size)
        assertEquals(focusedLabel(), played[0].first[played[0].second].name)
    }

    @Test @Config(qualifiers = TV)
    fun `tv player panel and keys`() {
        val queue = firstRow
        val session = PlayerSession(ApplicationProvider.getApplicationContext(), queue, 1)
        show(remote = true) { PlayerScreen(session, onExit = {}) }
        shot("tv_player_banner")

        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(2, session.index)
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(0, session.index)
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals("wraps to the end", queue.size - 1, session.index)
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CHANNEL_UP)))
        assertEquals(0, session.index)

        rule.runOnUiThread {
            session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            session.onKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        settle()
        assertTrue(session.panelVisible)
        assertEquals("the list opens on the channel being watched", queue[0].name, focusedLabel())
        shot("tv_player_panel")
        // with the panel open, arrows belong to the on-screen list
        assertTrue(!session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(queue[1].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, session.index)
        assertTrue(!session.panelVisible)

        assertTrue("with nothing open, Back is left to close the player", !session.onKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        rule.runOnUiThread { session.showPanel() }
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertTrue(session.onKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        assertTrue("Back closes the list first", !session.panelVisible)
        session.close()
    }

    @Test @Config(qualifiers = TV)
    fun `tv settings pages open, choose and step back`() {
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(4) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Check for changes now", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Look", focusedLabel())
        repeat(2) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("the programme guide's switch comes after the look", "Show what's on", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Language on top", focusedLabel())
        shot("tv_settings_home")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("the list opens on the current choice", "Malayalam", focusedLabel())
        shot("tv_settings_language")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val other = focusedLabel()!!
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(other, UserStore.taste.value.language)
        assertEquals("choosing returns to Settings, on the same line", "Language on top", focusedLabel())

        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Country", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("opens on India, got ${focusedLabel()}", focusedLabel()!!.endsWith("India"))
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Back leaves the list without changing anything", "Country", focusedLabel())
        assertEquals("IN", UserStore.taste.value.country)

        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Categories", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        val category = focusedLabel()!!
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("OK hides a category and stays in the list", 1, UserStore.hiddenCategories.value.size)
        assertEquals(category, focusedLabel())
        shot("tv_settings_categories")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("OK again shows it", UserStore.hiddenCategories.value.isEmpty())
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Categories", focusedLabel())

        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Hide them instead", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(UserStore.hideBroken.value)
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("with no list open, Back goes to the menu as before", "Settings", focusedLabel())
    }

    @Test @Config(qualifiers = TV)
    fun `tv favourites can be put in order`() {
        val chosen = catalog.channels.take(4)
        val ids = chosen.map { it.id }
        ids.reversed().forEach { UserStore.toggleFavourite(it) }
        assertEquals(ids, UserStore.favourites.value)
        show(remote = true) {
            val favs by UserStore.favourites.collectAsState()
            MainContent(RepoState(catalog), favs, emptyList(), actions)
        }
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Favourites", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Right from the menu goes to the channels", chosen[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("Change the order", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(chosen[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("picking up a channel does not play it", 0, played.size)
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Right carries it along", listOf(ids[1], ids[2], ids[0], ids[3]), UserStore.favourites.value)
        assertEquals("and the highlight stays on it", chosen[0].name, focusedLabel())
        shot("tv_favourites_arrange")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(ids[1], ids[0], ids[2], ids[3]), UserStore.favourites.value)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("once put down, the arrows move the highlight again", listOf(ids[1], ids[0], ids[2], ids[3]), UserStore.favourites.value)
        assertEquals(chosen[2].name, focusedLabel())
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Back ends arranging and the highlight goes to its button", "Change the order", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("out of arranging, OK plays", 1, played.size)
    }

    @Test @Config(qualifiers = TV)
    fun `the adult list asks first and starts on the way out`() {
        var accepted = 0; var left = 0
        show(remote = true) { com.airwave.iptv.AdultWarning(onAccept = { accepted++ }, onBack = { left++ }) }
        assertEquals("Go back", focusedLabel())
        shot("tv_adult_warning")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, left); assertEquals(0, accepted)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("I am 18 or over: show the list", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, accepted)
    }

    // ------------------------------------------------------------- phone

    @Test @Config(qualifiers = PHONE)
    fun `phone settings and arranging favourites by touch`() {
        val chosen = catalog.channels.take(3)
        val ids = chosen.map { it.id }
        ids.reversed().forEach { UserStore.toggleFavourite(it) }
        UserStore.addRecent(chosen[1].id)
        UserStore.markFailed(chosen[2].id)
        show(remote = false) {
            val favs by UserStore.favourites.collectAsState()
            val recents by UserStore.recents.collectAsState()
            MainContent(RepoState(catalog, categories = CatalogBuilder.categoriesIn(catalog.channels)), favs, recents, actions)
        }
        shot("phone_home_with_a_faint_channel")
        rule.onNodeWithContentDescription("Favourites").performClick(); settle()
        rule.onNodeWithContentDescription("Change the order").performClick(); settle()
        fun tap(i: Int) { rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(chosen[i].name))).onFirst().performClick(); settle() }
        tap(0); tap(2)
        assertEquals("tap one, then tap where it goes", listOf(ids[1], ids[2], ids[0]), UserStore.favourites.value)
        assertEquals(0, played.size)
        rule.onNodeWithContentDescription("Done").performClick(); settle()

        rule.onNodeWithContentDescription("Settings").performClick(); settle()
        shot("phone_settings")
        rule.onNodeWithContentDescription("Clear the list").performScrollTo().performClick(); settle()
        assertTrue(UserStore.recents.value.isEmpty())
        rule.onNodeWithContentDescription("Forget them").performScrollTo().performClick(); settle()
        assertTrue(UserStore.broken.value.isEmpty())
        rule.onNodeWithContentDescription("When you leave").performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription("Keep the sound").performClick(); settle()
        assertEquals(com.airwave.iptv.data.Leave.Sound, UserStore.leave.value)
        rule.onNodeWithContentDescription("Country").performScrollTo().performClick(); settle()
        rule.onNodeWithContentDescription("None").performClick(); settle()
        assertEquals(null, UserStore.taste.value.country)
    }

    @Test @Config(qualifiers = PHONE)
    fun `phone screens`() {
        main(remote = false, favourites = firstRow.take(3).map { it.id })
        assertEquals("no highlight without a remote", null, focusedLabel())
        shot("phone_home")
        rule.onNodeWithContentDescription("Browse").performClick(); settle()
        shot("phone_browse")
        rule.onNodeWithText("Languages").performClick(); settle()
        rule.onNodeWithText("Malayalam").assertIsDisplayed()
        shot("phone_browse_languages")
        rule.onNodeWithContentDescription("Search").performClick(); settle()
        rule.onNode(hasSetTextAction()).performTextInput("kair"); settle()
        shot("phone_search")
        rule.onNodeWithContentDescription("Settings").performClick(); settle()
        shot("phone_settings")
        rule.onNodeWithContentDescription("Home").performClick(); settle()
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(firstRow[0].name))).onFirst().performClick()
        assertEquals(1, played.size)
    }

    private val withYouTube get() = firstRow.take(6).mapIndexed { i, c ->
        if (i == 0) c.amended(com.airwave.iptv.data.ExtraChannel(null, null, null, null, emptyList(), emptyList(), emptyList(), "https://www.youtube.com/channel/example/live")) else c
    }

    @Test @Config(qualifiers = PHONE_LAND)
    fun `phone player panel`() {
        val session = PlayerSession(ApplicationProvider.getApplicationContext(), withYouTube, 0)
        show(remote = false) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.showPanel() }
        settle()
        rule.onNodeWithContentDescription("YouTube").assertIsDisplayed()
        shot("phone_player_panel")
        rule.runOnUiThread { session.zap(1) }
        settle()
        assertEquals("only channels that have one show the button", 0, rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("YouTube"))).fetchSemanticsNodes().size)
        session.close()
    }

    @Test @Config(qualifiers = TV)
    fun `tv player offers YouTube where the broadcaster streams there`() {
        val session = PlayerSession(ApplicationProvider.getApplicationContext(), withYouTube, 0)
        show(remote = true) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.showPanel() }
        settle()
        assertEquals(withYouTube[0].name, focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("one press up from the channel list", "Pause", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Watch on YouTube", focusedLabel())
        shot("tv_player_youtube")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Add to Favourites", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Options", focusedLabel())
        session.close()
    }

    @Test @Config(qualifiers = TV)
    fun `tv options menu works with the remote`() {
        val session = PlayerSession(ApplicationProvider.getApplicationContext(), firstRow, 0)
        show(remote = true) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.select(2); session.showPanel() }
        settle()
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("Pause", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("the channel watched before this one is one button away", "Last channel", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Options", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Menu.Main, session.menu)
        assertEquals("the menu opens with its first line highlighted", "Last channel", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Picture size", focusedLabel())
        shot("tv_player_options")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Menu.Picture, session.menu)
        assertEquals("the current choice is highlighted", "Fit", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Fill", focusedLabel())
        assertEquals("Down inside the menu does not change channel", 2, session.index)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Aspect.Fill, session.aspect)
        assertEquals("choosing returns to the menu", Menu.Main, session.menu)
        assertEquals("on the line that was just used", "Picture size", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Sleep timer", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("Off", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("30 minutes", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(30, session.sleepMinutesLeft())
        assertEquals("Sleep timer", focusedLabel())
        shot("tv_player_options_sleep")
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Back closes the menu and the player stays", null, session.menu)
        // typing a channel number
        rule.runOnUiThread { session.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)) }
        settle()
        if (session.typed.isNotEmpty()) shot("tv_player_number")
        rule.runOnUiThread { session.sleepIn(null); session.choose(Aspect.Fit) }
        session.close()
    }

    @Test @Config(qualifiers = PHONE_LAND)
    fun `phone swipes change volume, brightness and channel`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max / 3, 0)
        val session = PlayerSession(context, firstRow, 0)
        show(remote = false) { PlayerScreen(session, onExit = {}) }
        val picture = rule.onNodeWithTag("picture")
        val brightness = { rule.activity.window.attributes.screenBrightness }
        assertTrue("the phone's own brightness is in charge until a swipe", brightness() < 0f)

        // right half: volume
        picture.performTouchInput { swipe(Offset(width * 0.8f, height * 0.75f), Offset(width * 0.8f, height * 0.45f), 200) }; settle()
        val louder = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        assertTrue("up on the right is louder ($louder of $max)", louder > max / 3)
        picture.performTouchInput { swipe(Offset(width * 0.8f, height * 0.2f), Offset(width * 0.8f, height * 0.85f), 200) }; settle()
        assertEquals("a long swipe down on the right is silence", 0, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue("brightness was not touched", brightness() < 0f)

        // left half: brightness
        picture.performTouchInput { swipe(Offset(width * 0.2f, height * 0.7f), Offset(width * 0.2f, height * 0.4f), 200) }; settle()
        val bright = brightness()
        assertTrue("up on the left is brighter ($bright)", bright > 0.6f)
        picture.performTouchInput { swipe(Offset(width * 0.2f, height * 0.15f), Offset(width * 0.2f, height * 0.9f), 200) }; settle()
        assertTrue("down on the left dims, but never to black (${brightness()})", brightness() in 0.015f..0.1f)
        assertEquals("volume was not touched", 0, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue("a swipe is not a tap", !session.panelVisible)

        // the indicator, caught mid-swipe
        picture.performTouchInput { down(Offset(width * 0.8f, height * 0.8f)); moveBy(Offset(0f, -height * 0.2f)); moveBy(Offset(0f, -height * 0.2f)) }
        settle()
        shot("phone_player_volume")
        picture.performTouchInput { up() }; settle()

        // sideways: channel
        picture.performTouchInput { swipe(Offset(width * 0.7f, height * 0.5f), Offset(width * 0.62f, height * 0.5f), 150) }; settle()
        assertEquals("a short sideways drag changes nothing", 0, session.index)
        picture.performTouchInput { down(Offset(width * 0.7f, height * 0.5f)); moveBy(Offset(-width * 0.15f, 0f)); moveBy(Offset(-width * 0.15f, 0f)) }
        settle()
        shot("phone_player_swipe")
        picture.performTouchInput { up() }; settle()
        assertEquals("swiping left is the next channel", 1, session.index)
        picture.performTouchInput { swipe(Offset(width * 0.3f, height * 0.5f), Offset(width * 0.7f, height * 0.5f), 150) }; settle()
        assertEquals("swiping right is the one before", 0, session.index)

        // swipes that start at the very edge belong to Android
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        picture.performTouchInput { swipe(Offset(width * 0.8f, height - 4f), Offset(width * 0.8f, height * 0.4f), 200) }; settle()
        assertEquals(before, audio.getStreamVolume(AudioManager.STREAM_MUSIC))

        // tap, the buttons, lock
        picture.performTouchInput { click(Offset(width * 0.5f, height * 0.3f)) }; settle()
        assertTrue("a tap brings up the controls", session.panelVisible)
        shot("phone_player_panel_controls")
        rule.onNodeWithContentDescription("Turn sound off").performClick(); settle()
        assertTrue(session.muted)
        rule.onNodeWithContentDescription("Turn sound on").assertIsDisplayed()
        rule.onNodeWithContentDescription("Picture size").performClick(); settle()
        assertEquals(Aspect.Fill, session.aspect)
        rule.onNodeWithContentDescription("Options").performClick(); settle()
        assertEquals(Menu.Main, session.menu)
        shot("phone_player_options")
        rule.onNodeWithText("Sleep timer").performClick(); settle()
        rule.onNodeWithText("15 minutes").performClick(); settle()
        assertEquals(15, session.sleepMinutesLeft())
        rule.onNodeWithContentDescription("Close options").performClick(); settle()
        assertEquals(null, session.menu)

        picture.performTouchInput { click(Offset(width * 0.5f, height * 0.3f)) }; settle()
        rule.onNodeWithContentDescription("Lock the screen").performClick(); settle()
        assertTrue(session.locked && !session.panelVisible)
        shot("phone_player_locked")
        picture.performTouchInput { swipe(Offset(width * 0.8f, height * 0.75f), Offset(width * 0.8f, height * 0.3f), 200) }; settle()
        assertEquals("locked: swipes do nothing", before, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        picture.performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }; settle()
        assertTrue("locked: a tap offers Unlock instead of the controls", !session.panelVisible && session.unlockOffered)
        rule.onNodeWithContentDescription("Unlock").performClick(); settle()
        assertTrue(!session.locked)
        rule.runOnUiThread { session.sleepIn(null); session.choose(Aspect.Fit) }
        session.close()
    }

    // ------------------------------------------- outside requests, updates

    private fun mainAsked(ask: Ask, remote: Boolean = true, favourites: List<String> = emptyList(), done: () -> Unit = {}) =
        show(remote) { MainContent(RepoState(catalog, categories = CatalogBuilder.categoriesIn(catalog.channels)), favourites, emptyList(), actions, ask, done) }

    @Test @Config(qualifiers = TV)
    fun `a spoken request plays the channel it names`() {
        var answered = 0
        mainAsked(Ask.Find("Play Sun TV on Airwave")) { answered++ }
        assertEquals(1, played.size)
        assertEquals("Sun TV", played[0].first[played[0].second].name)
        assertEquals(1, answered)
    }

    @Test @Config(qualifiers = TV)
    fun `a spoken request that several channels fit opens Search with the words`() {
        mainAsked(Ask.Find("watch news"))
        assertTrue("nothing plays by guesswork", played.isEmpty())
        assertEquals("the Search title and its menu entry", 2, rule.onAllNodesWithText("Search").fetchSemanticsNodes().size)
        rule.onNodeWithText("news").assertIsDisplayed()
        rule.onNodeWithText("Manorama News").assertIsDisplayed()
        shot("tv_search_spoken")
    }

    @Test @Config(qualifiers = TV)
    fun `a card on the TV home screen opens its channel, with the favourites to zap through`() {
        val favourites = firstRow.take(3).map { it.id }
        mainAsked(Ask.Watch(favourites[1]), favourites = favourites)
        assertEquals(1, played.size)
        assertEquals(favourites, played[0].first.map { it.id })
        assertEquals(1, played[0].second)
    }

    @Test @Config(qualifiers = TV)
    fun `adult channels are not opened by a link`() {
        mainAsked(Ask.Watch(catalog.adult.first().id))
        assertTrue(played.isEmpty())
    }

    @Test @Config(qualifiers = TV)
    fun `the offer of a new version, on a television`() {
        var downloads = 0; var later = 0
        val update = Update("1.4", "https://example.org/AirwaveIPTV-1.4.apk", 4_300_000)
        var state by mutableStateOf<Install>(Install.Idle)
        show(remote = true) { UpdatePrompt(update, "1.3", state, onDownload = { downloads++ }, onLater = { later++ }) }
        rule.onNodeWithText("Airwave 1.4 is ready").assertIsDisplayed()
        assertEquals("the highlight starts on the download", "Download and install", focusedLabel())
        shot("tv_update")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, downloads)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Not now", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, later)
        state = Install.Downloading(42); settle()
        rule.onNodeWithText("Downloading: 42%").assertIsDisplayed()
        assertEquals("while it downloads there is only Close", "Close", focusedLabel())
        state = Install.Failed("The download answered 404"); settle()
        rule.onNodeWithText("That didn't work. The download answered 404.").assertIsDisplayed()
        rule.onNodeWithText("Download again").assertIsDisplayed()
    }

    @Test @Config(qualifiers = PHONE)
    fun `the offer of a new version, on a phone, and the Settings line`() {
        val update = Update("1.4", "https://example.org/AirwaveIPTV-1.4.apk", 4_300_000)
        show(remote = false) { UpdatePrompt(update, "1.3", Install.Idle, onDownload = {}, onLater = {}) }
        rule.onNodeWithText("Download and install").assertIsDisplayed()
        rule.onNodeWithText("Not now").assertIsDisplayed()
        shot("phone_update")
    }

    @Test @Config(qualifiers = PHONE)
    fun `Settings shows the installed version`() {
        main(remote = false)
        rule.onNodeWithText("Settings").performClick(); settle()
        rule.onNodeWithText("Version").performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = PHONE)
    fun `the microphone appears in Search when the phone can listen`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        main(remote = false)
        rule.onNodeWithText("Search").performClick(); settle()
        assertEquals("no recogniser, no button", 0, rule.onAllNodesWithContentDescription("Say a channel name").fetchSemanticsNodes().size)
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = "voice.example"; name = "Listen" } },
        )
        rule.onNodeWithText("Home").performClick(); settle()
        rule.onNodeWithText("Search").performClick(); settle()
        rule.onNodeWithContentDescription("Say a channel name").assertIsDisplayed()
        shot("phone_search_mic")
    }

    // --------------------------------- background sound, casting, small windows

    private class Tv(override val name: String) : RemoteScreen {
        var tell: ((RemoteState) -> Unit)? = null
        override fun play(channel: Channel, stream: com.airwave.iptv.data.Stream, mime: String?, onState: (RemoteState) -> Unit) { tell = onState }
        override fun setPaused(paused: Boolean) = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun stop() = Unit
    }

    private class Finder : ScreenFinder {
        override var screens by mutableStateOf<List<RemoteScreen>>(emptyList())
        var looking = false
        override fun look(on: Boolean) { looking = on }
    }

    @Test @Config(qualifiers = PHONE_LAND)
    fun `phone options offer background sound and casting`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = PlayerSession(context, firstRow, 0, ranker = { it.streams })
        val finder = Finder()
        var background = 0
        show(remote = false) { PlayerScreen(session, onExit = {}, onBackground = { background++ }, finder = finder) }
        rule.runOnUiThread { session.openMenu() }; settle()
        rule.onNodeWithText("Listen in the background").performScrollTo().assertIsDisplayed()
        shot("phone_player_options_more")
        rule.onNodeWithText("Listen in the background").performClick(); settle()
        assertEquals(1, background)

        rule.onNodeWithText("Cast to a TV").performScrollTo().performClick(); settle()
        assertEquals(Menu.Cast, session.menu)
        assertTrue("opening the list starts the search for TVs", finder.looking)
        rule.onNodeWithText("This device").assertIsDisplayed()
        rule.onNodeWithText("Looking for a Chromecast, or a TV with Chromecast built in, on this Wi-Fi.").assertIsDisplayed()
        val tv = Tv("Living room TV")
        rule.runOnUiThread { finder.screens = listOf(tv) }; settle()
        shot("phone_player_cast_list")
        rule.onNodeWithText("Living room TV").performClick(); settle()
        assertSame("the channel goes to the TV", tv, session.remote)
        assertEquals("and the menu returns to its first page", Menu.Main, session.menu)
        rule.runOnUiThread { tv.tell?.invoke(RemoteState.Playing); session.closeMenu() }; settle()
        assertFalse("with the list closed, the search stops", finder.looking)
        rule.onNodeWithText("Playing on Living room TV").assertIsDisplayed()
        shot("phone_player_casting")
        rule.runOnUiThread { session.openMenu() }; settle()
        assertEquals("background sound is not offered while the TV is doing the playing", 0, rule.onAllNodesWithText("Listen in the background").fetchSemanticsNodes().size)
        rule.onNodeWithText("Cast to a TV").performScrollTo().performClick(); settle()
        rule.onNodeWithText("This device").performClick(); settle()
        assertNull("This device takes the channel back", session.remote)
        rule.runOnUiThread { session.close() }
    }

    @Test @Config(qualifiers = TV)
    fun `tv player looks for a newer link before it gives up, and says what it found`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val answer = kotlinx.coroutines.CompletableDeferred<com.airwave.iptv.data.Repo.Latest>()
        val session = PlayerSession(context, firstRow.take(3), 0, ranker = { emptyList() }, latest = { answer.await() })
        show(remote = true) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.start() }
        settle()
        assertTrue("no link played: the latest list is being asked", session.lookingUp && session.status == com.airwave.iptv.player.Status.Loading)
        rule.onNodeWithText("Looking for a newer link").assertIsDisplayed()
        shot("tv_player_looking")
        rule.runOnUiThread { answer.complete(com.airwave.iptv.data.Repo.Latest(firstRow[0], true)) }
        settle()
        assertEquals("the list has nothing that was not tried", com.airwave.iptv.player.Status.Failed, session.status)
        rule.onNodeWithText("The channel list was checked just now and has no newer link for it.", substring = true).assertIsDisplayed()
        assertEquals("the remote is on the way out, as before", "Next channel", focusedLabel())
        shot("tv_player_failed_checked")
        rule.runOnUiThread { session.close() }
    }

    /** An evening's listings around [at], made up. */
    private fun evening(at: Long): List<Guide.Programme> {
        val m = 60_000L
        return listOf(
            Guide.Programme(at - 20 * m, at + 40 * m, "Evening News", "", "The day's main stories from Kerala and beyond, with reports from the districts and tomorrow's weather.", "News"),
            Guide.Programme(at + 40 * m, at + 70 * m, "Cinema Diary", "This week's releases", "", "Film"),
            Guide.Programme(at + 70 * m, at + 130 * m, "Comedy Hour", "", "", ""),
            Guide.Programme(at + 130 * m, at + 310 * m, "Friday Film: The Long Monsoon", "", "A ferryman takes one last passenger across the backwaters.", "Film"),
            Guide.Programme(at + 310 * m, at + 340 * m, "Late Headlines", "", "", "News"),
        )
    }

    /** Runs [block] at twenty past six on an Indian evening, with the first channel in the row covered by a guide. */
    private fun atSixTwenty(block: (PlayerSession) -> Unit) {
        val zone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
        val at = 1_798_200_000_000L + 50 * 60_000L
        Guide.clock = { at }
        val session = PlayerSession(ApplicationProvider.getApplicationContext(), firstRow, 0, guideOf = { c -> if (c == firstRow[0]) Guide.Schedule(evening(at), "Broadcast Atlas") else null })
        try { block(session) } finally {
            rule.runOnUiThread { session.close() }
            Guide.clock = System::currentTimeMillis
            java.util.TimeZone.setDefault(zone)
        }
    }
    private fun pass(ms: Long) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)); settle() }

    @Test @Config(qualifiers = TV)
    fun `tv player shows what is on now and next, and its guide page lists the hours ahead`() = atSixTwenty { session ->
        show(remote = true) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.select(0) }
        pass(800)
        assertNotNull("the guide answered for this channel", session.guide)
        rule.onNodeWithText("Now").assertIsDisplayed()
        rule.onNodeWithText("Evening News").assertIsDisplayed()
        rule.onNodeWithText("Cinema Diary").assertIsDisplayed()
        shot("tv_player_guide_banner")

        rule.runOnUiThread { session.showPanel() }; settle()
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("Pause", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("the guide is one button away", "Guide", focusedLabel())
        shot("tv_player_guide_panel")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Menu.Guide, session.menu)
        assertEquals("the page opens on what is on now", "Evening News", focusedLabel())
        rule.onNodeWithText("Friday Film: The Long Monsoon").assertIsDisplayed()
        rule.onNodeWithText("From Broadcast Atlas.", substring = true).assertExists()
        shot("tv_player_guide")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Cinema Diary", focusedLabel())
        assertEquals("Down inside the guide does not change channel", 0, session.index)

        rule.runOnUiThread { session.select(1) }
        pass(800)
        assertNull("a channel no guide knows shows no programme lines", session.guide)
        assertEquals(0, rule.onAllNodesWithText("Now").fetchSemanticsNodes().size)
    }

    @Test @Config(qualifiers = PHONE_LAND)
    fun `phone player shows what is on under the channel's name, and Options has the guide`() = atSixTwenty { session ->
        show(remote = false) { PlayerScreen(session, onExit = {}) }
        rule.runOnUiThread { session.select(0) }
        pass(800)
        rule.onNodeWithText("Evening News").assertIsDisplayed()
        shot("phone_player_guide_banner")
        rule.onNodeWithTag("picture").performTouchInput { click(Offset(width * 0.5f, height * 0.3f)) }; settle()
        assertTrue(session.panelVisible)
        rule.onNodeWithText("Evening News").assertIsDisplayed()
        shot("phone_player_guide_panel")
        rule.onNodeWithContentDescription("Options").performClick(); settle()
        rule.onNodeWithText("Programme guide").assertIsDisplayed()
        rule.onNodeWithText("Now: Evening News").assertIsDisplayed()
        rule.onNodeWithText("Programme guide").performClick(); settle()
        assertEquals(Menu.Guide, session.menu)
        rule.onNodeWithText("Cinema Diary").assertIsDisplayed()
        shot("phone_player_guide")
    }

    @Test @Config(qualifiers = PHONE)
    fun `settings can switch the programme guide off`() {
        main(remote = false)
        rule.onNodeWithText("Settings").performClick(); settle()
        assertTrue("it starts switched on", UserStore.guide.value)
        rule.onNodeWithText("Show what's on").performScrollTo().assertIsDisplayed()
        shot("phone_settings_guide")
        rule.onNodeWithText("Show what's on").performClick(); settle()
        assertFalse(UserStore.guide.value)
        rule.onNodeWithText("Show what's on").performClick(); settle()
        assertTrue(UserStore.guide.value)
    }

    @Test @Config(qualifiers = "w412dp-h420dp-port-xxhdpi")
    fun `in half a split screen the player keeps its controls within reach`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val session = PlayerSession(context, firstRow, 0, ranker = { emptyList() })
        show(remote = false) { PlayerScreen(session, onExit = {}) }
        rule.onNodeWithTag("picture").performTouchInput { click(Offset(width * 0.5f, height * 0.3f)) }; settle()
        assertTrue(session.panelVisible)
        for (label in listOf("Back", "Options", "Turn sound off")) rule.onNodeWithContentDescription(label).assertIsDisplayed()
        shot("split_player_panel")
        rule.onNodeWithContentDescription("Options").performClick(); settle()
        rule.onNodeWithText("Sleep timer").assertIsDisplayed()
        shot("split_player_options")
        rule.runOnUiThread { session.close() }
    }

    @Test @Config(qualifiers = "w412dp-h420dp-port-xxhdpi")
    fun `in half a split screen the channel lists still work`() {
        main(remote = false)
        rule.onNodeWithText(firstRow[0].name).assertIsDisplayed()
        shot("split_home")
        rule.onNodeWithText("Settings").performClick(); settle()
        rule.onNodeWithText("Language on top").performScrollTo().assertIsDisplayed()
        shot("split_settings")
    }

    // ----------------------------------------------------------------- looks

    @Test @Config(qualifiers = TV)
    fun `the look is chosen in Settings and changes the whole app at once`() {
        assertEquals("a fresh install wears Pure black", Look.Black, UserStore.look.value)
        main(remote = true)
        assertEquals("true black from the first frame", Color.Black, Palette.Night)
        shot("tv_look_black")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(4) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Look", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("the list opens on the look in use, which is the first", "Pure black", focusedLabel())
        shot("tv_settings_look")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Glass", focusedLabel())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Look.Glass, UserStore.look.value)
        assertEquals("the page changes the moment a look is chosen", Color(0xFF06090D), Palette.Night)
        assertEquals("and the list stays open, to try another", "Glass", focusedLabel())
        shot("tv_settings_look_glass")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Look.Backwater, UserStore.look.value)
        assertEquals("the original colours are still there", Color(0xFF0A1C1F), Palette.Night)
        key(KeyEvent.KEYCODE_BACK)
        assertEquals("Back returns to Settings, on the same line", "Look", focusedLabel())
        rule.onNodeWithText("Backwater").assertIsDisplayed()

        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Animations", focusedLabel())
        assertTrue(UserStore.motion.value && Motion.full)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse("Animations switches off with one press", UserStore.motion.value || Motion.full)
        val context = ApplicationProvider.getApplicationContext<Context>()
        UserStore.reload(context)
        assertEquals("both choices are remembered", Look.Backwater to false, UserStore.look.value to UserStore.motion.value)
    }

    @Test @Config(qualifiers = TV)
    fun `every look on a television`() {
        main(remote = true, favourites = firstRow.take(2).map { it.id })
        for (look in Look.entries) {
            rule.runOnUiThread { UserStore.setLook(look) }; settle()
            shot("tv_look_${look.name.lowercase()}_home")
        }
    }

    @Test @Config(qualifiers = PHONE)
    fun `every look on a phone`() {
        main(remote = false, favourites = firstRow.take(2).map { it.id })
        for (look in Look.entries) {
            rule.runOnUiThread { UserStore.setLook(look) }; settle()
            shot("phone_look_${look.name.lowercase()}_home")
        }
        rule.onNodeWithText("Browse").performClick(); settle()
        for (look in Look.entries) {
            rule.runOnUiThread { UserStore.setLook(look) }; settle()
            shot("phone_look_${look.name.lowercase()}_browse")
        }
    }

    @Test @Config(qualifiers = TV)
    fun `the highlight is drawn around a card without moving anything`() {
        main(remote = true)
        val first = rule.onAllNodesWithContentDescription(firstRow[0].name).onFirst()
        val second = rule.onAllNodesWithContentDescription(firstRow[1].name).onFirst()
        val before = first.fetchSemanticsNode().boundsInRoot to second.fetchSemanticsNode().boundsInRoot
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(firstRow[1].name, focusedLabel())
        val after = first.fetchSemanticsNode().boundsInRoot to second.fetchSemanticsNode().boundsInRoot
        assertEquals("neither the card that lost the highlight nor the one that gained it changed size or place", before, after)
    }

    @Test @Config(qualifiers = TV)
    fun `with fewer animations nothing is left half-way`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        UserStore.setMotion(false)
        main(remote = true)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithText("Categories").assertIsDisplayed()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        val landed = focusedLabel()
        assertNotNull("the highlight crosses into the screen that just appeared", landed)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("and moves on from there", focusedLabel() != null && focusedLabel() != landed)
        key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT)
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("back on Home, its rows are there at once", rule.onAllNodesWithContentDescription(firstRow[0].name).fetchSemanticsNodes().isNotEmpty())
        UserStore.reload(context)
    }
}
