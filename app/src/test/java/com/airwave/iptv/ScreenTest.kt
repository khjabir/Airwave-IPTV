package com.airwave.iptv

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.PlayerScreen
import com.airwave.iptv.player.PlayerSession
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.Palette
import org.junit.Assert.assertEquals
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
        UserStore.init(ApplicationProvider.getApplicationContext())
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
        show(remote) { MainContent(RepoState(catalog), favourites, recents, actions) }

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
        val group = catalog.home.first { it.key == "home:in-movies" }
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

    // ------------------------------------------------------------- phone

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
        assertEquals("one press up from the channel list", "Watch on YouTube", focusedLabel())
        shot("tv_player_youtube")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Add to Favourites", focusedLabel())
        session.close()
    }
}
