package com.airwave.iptv

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Look
import com.airwave.iptv.data.Places
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.AirwaveTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-television-xhdpi-keysexposed-dpad"
private const val PHONE = "w412dp-h892dp-port-xxhdpi"

/** The first start after installing: country and language are filled in, one press starts, and nobody who updates is asked. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class WelcomeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val catalog by lazy { TestData.catalog() }
    private var state by mutableStateOf(RepoState())
    private val prefs get() = context.getSharedPreferences("user", Context.MODE_PRIVATE)

    @Before fun setUp() {
        TestData.installLocalLogos(context)
        prefs.edit().clear().commit()
        UserStore.reload(context); UserStore.greet(context)
    }
    @After fun tearDown() { Words.use(context, "en"); UserStore.welcomed() }

    private fun open(remote: Boolean = false) {
        rule.setContent {
            if (remote) LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            val welcoming by UserStore.welcoming.collectAsState()
            val taste by UserStore.taste.collectAsState()
            // As the real list does: a choice lays the channels out again at once.
            LaunchedEffect(taste) { state.catalog?.let { state = state.copy(catalog = CatalogBuilder.organize(it.channels, it.updatedAt, taste)) } }
            AirwaveTheme { MainContent(state, emptyList(), emptyList(), Actions({ _, _ -> }, {}, {}, {}), welcoming = welcoming, onWelcomed = UserStore::welcomed) }
        }
        rule.mainClock.advanceTimeBy(1_600)
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription(tr("Start watching")).fetchSemanticsNodes().isNotEmpty() || !UserStore.welcoming.value }
    }
    private fun key(code: Int, times: Int = 1) = repeat(times) {
        rule.runOnUiThread {
            val t = android.os.SystemClock.uptimeMillis()
            rule.activity.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            rule.activity.dispatchKeyEvent(KeyEvent(t, t + 20, KeyEvent.ACTION_UP, code, 0))
        }
        rule.waitForIdle()
    }
    private fun focused(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() } ?: "(nothing)"
    private fun wait(what: String, ok: () -> Boolean) = try { rule.waitUntil(5_000) { ok() } } catch (e: Throwable) { throw AssertionError("$what; the highlight is on ${focused()}") }
    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/outputs/screens/$name.png")

    // ------------------------------------------------------------- who is asked

    @Test fun `only a first install is asked, and until it is answered`() {
        assertTrue("just installed", UserStore.welcoming.value)
        UserStore.setHome("Hindi", "IN") // a choice made, but the app was closed before Start
        UserStore.reload(context); UserStore.greet(context)
        assertTrue("still to be answered", UserStore.welcoming.value)
        assertEquals("and the choice is kept", "Hindi", UserStore.homeLanguage)
        UserStore.welcomed()
        UserStore.reload(context); UserStore.greet(context)
        assertFalse("answered for good", UserStore.welcoming.value)
    }

    @Test fun `someone who updates is not asked, whether or not they ever chose anything`() {
        UserStore.welcomed(); prefs.edit().clear().commit()
        val pm = shadowOf(context.packageManager)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime = 1_000; info.lastUpdateTime = 9_000
        pm.installPackage(info)
        UserStore.reload(context); UserStore.greet(context)
        assertFalse("an update, with nothing saved", UserStore.welcoming.value)
        info.lastUpdateTime = 1_000; pm.installPackage(info)
        UserStore.toggleFavourite("AajTak.in@SD")
        UserStore.reload(context); UserStore.greet(context)
        assertFalse("a device that already has favourites, brought back from a backup", UserStore.welcoming.value)
    }

    @Test fun `the list of countries and languages is the one the channel list uses`() {
        val p = Places.load(context)
        assertTrue(p.countries.size > 150); assertTrue(p.languages.size > 90)
        assertTrue("IN" in p.countries && "AE" in p.countries && "GB" in p.countries)
        assertTrue(p.languages.containsAll(listOf("Malayalam", "Hindi", "Tamil", "Arabic", "Punjabi")))
        assertEquals(listOf("IN", "AE"), p.likelyCountries("IN", "AE"))
        assertEquals(listOf("US", "IN"), p.likelyCountries("US", "XX"))
        val gulf = p.likelyLanguages("Hindi", "AE", "English")
        assertEquals("what is chosen, then what is spoken there", listOf("Hindi", "Arabic"), gulf.take(2))
        assertTrue("Malayalam" in gulf && gulf.distinct() == gulf)
        assertEquals(listOf("Malayalam", "English"), p.likelyLanguages(null, null, "English"))
        assertEquals(listOf("AE", "UAE"), p.shortNames("AE")); assertEquals(listOf("IN"), p.shortNames("IN"))
    }

    // ------------------------------------------------------------------- phone

    @Test @Config(qualifiers = PHONE)
    fun `on a phone one tap starts with India and Malayalam`() {
        state = RepoState(catalog = catalog)
        open()
        assertTrue(shows("Welcome to Airwave"))
        rule.onNodeWithContentDescription("Country: India").assertExists(); rule.onNodeWithContentDescription("Language: Malayalam").assertExists()
        shot("welcome-phone")
        rule.onNodeWithContentDescription("Start watching").performClick(); rule.waitForIdle()
        assertFalse(UserStore.welcoming.value)
        wait("Home is there") { shows("Malayalam") && !shows("Welcome to Airwave") }
        shot("welcome-phone-home")
    }

    @Test @Config(qualifiers = PHONE)
    fun `on a phone both can be changed, by picking or by typing`() {
        state = RepoState(catalog = catalog)
        open()
        rule.onNodeWithContentDescription("Country: India").performClick()
        wait("the list opens") { shows("Choose a country") }
        assertTrue(shows("Suggested") && shows("A to Z"))
        shot("welcome-phone-countries")
        rule.onNode(hasSetTextAction()).performTextInput("uae")
        wait("the list narrows") { !shows("Suggested") && shows("United Arab Emirates") }
        shot("welcome-phone-typed")
        rule.onAllNodesWithText("United Arab Emirates").onFirst().performClick()
        wait("back on the welcome") { shows("Welcome to Airwave") }
        rule.onNodeWithContentDescription("Country: United Arab Emirates").assertExists()
        assertEquals("AE", UserStore.homeCountry); assertEquals("Malayalam", UserStore.homeLanguage)
        rule.onNodeWithContentDescription("Language: Malayalam").performClick()
        wait("the languages") { shows("Choose a language") && shows("Arabic") }
        shot("welcome-phone-languages")
        rule.onNode(hasSetTextAction()).performTextInput("zzz"); wait("says so") { shows("Nothing called \u201Czzz\u201D") }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        wait("Back closes the list and changes nothing") { shows("Welcome to Airwave") }
        assertEquals("Malayalam", UserStore.homeLanguage)
        assertTrue("still to be started", UserStore.welcoming.value)
    }

    @Test @Config(qualifiers = PHONE)
    fun `started before the channels have come, the splash waits for them`() {
        open()
        assertTrue("the welcome does not wait for the list", shows("Welcome to Airwave"))
        rule.onNodeWithContentDescription("Start watching").performClick(); rule.waitForIdle()
        assertEquals("waiting", 1, rule.onAllNodesWithTag("splash", useUnmergedTree = true).fetchSemanticsNodes().size)
        state = RepoState(catalog = catalog); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        wait("then Home") { shows("Malayalam") && rule.onAllNodesWithTag("splash", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test @Config(qualifiers = PHONE)
    fun `a list that cannot be had is not mentioned until Start`() {
        state = RepoState(error = "Couldn't reach the channel list. Check the internet connection and try again.")
        open()
        assertTrue(shows("Welcome to Airwave") && !shows("Can't load channels"))
        rule.onNodeWithContentDescription("Start watching").performClick()
        wait("the reason, and a way to try again") { shows("Can't load channels") && shows("Try again") }
    }

    @Test @Config(qualifiers = "w892dp-h412dp-land-xxhdpi")
    fun `a phone on its side shows all of it`() {
        open()
        rule.onNodeWithContentDescription("Start watching").assertExists()
        shot("welcome-phone-land")
    }

    @Test @Config(qualifiers = PHONE)
    fun `it speaks Malayalam where the menus do`() {
        Words.use(context, "ml"); UserStore.setLook(Look.Glass)
        open(); shot("welcome-phone-ml")
        assertFalse(shows("Welcome to Airwave"))
        rule.onNodeWithContentDescription("രാജ്യം: ഇന്ത്യ").assertExists()
    }

    // ---------------------------------------------------------------------- TV

    @Test @Config(qualifiers = TV)
    fun `on a TV one press of OK starts`() {
        state = RepoState(catalog = catalog)
        open(remote = true)
        wait("the highlight is on Start") { focused() == "Start watching" }
        shot("welcome-tv")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(UserStore.welcoming.value)
        wait("the highlight is on the first channel") { focused() !in listOf("(nothing)", "Home", "Start watching") }
        assertEquals("India", Words.country(UserStore.homeCountry!!)); assertEquals("Malayalam", UserStore.homeLanguage)
        shot("welcome-tv-home")
    }

    @Test @Config(qualifiers = TV)
    fun `on a TV both can be changed with the remote`() {
        state = RepoState(catalog = catalog)
        open(remote = true)
        wait("the highlight is on Start") { focused() == "Start watching" }
        key(KeyEvent.KEYCODE_DPAD_UP); if (!focused().startsWith("Country")) key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Country: India", focused())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        wait("the list opens on what is chosen") { focused() == "India" }
        shot("welcome-tv-countries")
        key(KeyEvent.KEYCODE_BACK)
        wait("Back returns to what opened it") { focused() == "Country: India" }
        key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("Language: Malayalam", focused())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        wait("the languages") { focused() == "Malayalam" }
        key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("what India's channels speak most comes next", "Hindi", focused())
        shot("welcome-tv-languages")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        wait("chosen") { focused() == "Language: Hindi" }
        assertEquals("Hindi", UserStore.homeLanguage)
        key(KeyEvent.KEYCODE_DPAD_DOWN); assertEquals("Start watching", focused())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        wait("Home opens on it") { !UserStore.welcoming.value && shows("Hindi") }
        assertNull(rule.activity.takeIf { it.isFinishing })
    }

    @Test @Config(qualifiers = TV)
    fun `on a TV Back leaves the app and the welcome is there next time`() {
        open(remote = true)
        wait("the highlight is on Start") { focused() == "Start watching" }
        key(KeyEvent.KEYCODE_BACK)
        assertTrue("one press of Back is enough", rule.activity.isFinishing)
        UserStore.reload(context); UserStore.greet(context)
        assertTrue(UserStore.welcoming.value)
    }

    @Test @Config(qualifiers = TV)
    fun `none can be chosen for either`() {
        state = RepoState(catalog = catalog)
        UserStore.setHome(null, null)
        open(remote = true)
        rule.onNodeWithContentDescription("Country: None").assertExists(); rule.onNodeWithContentDescription("Language: None").assertExists()
        key(KeyEvent.KEYCODE_DPAD_CENTER); rule.waitForIdle()
        assertNull(UserStore.homeCountry); assertNull(UserStore.homeLanguage)
    }
}
