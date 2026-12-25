package com.airwave.iptv

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Look
import com.airwave.iptv.data.RepoState
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.Actions
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.Mark
import com.airwave.iptv.ui.TravellingMark
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val SPLASH_TV = "w960dp-h540dp-television-xhdpi-keysexposed-dpad"
private const val SPLASH_PHONE = "w412dp-h892dp-port-xxhdpi"

/** The splash: the same picture as Android's launch window, gone the moment there are channels, and never in the way. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SplashTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val catalog by lazy { TestData.catalog() }
    private var state by mutableStateOf(RepoState())
    private val played = ArrayList<Pair<List<Channel>, Int>>()
    private var retried = 0
    private val actions = Actions(play = { list, i -> played += list to i }, openGroup = {}, toggleFavourite = {}, refresh = { retried++; state = state.copy(refreshing = true, error = null) })

    @Before fun setUp() {
        TestData.installLocalLogos(context)
        UserStore.reload(context)
        rule.mainClock.autoAdvance = false // the splash is all about time, so the tests hold the clock
    }

    private fun open(remote: Boolean = false) {
        rule.setContent {
            if (remote) LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            AirwaveTheme { MainContent(state, emptyList(), emptyList(), actions) }
        }
        pass(50)
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun splashes() = rule.onAllNodesWithTag("splash", useUnmergedTree = true).fetchSemanticsNodes().size
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/outputs/screens/$name.png")

    @Test @Config(qualifiers = SPLASH_PHONE)
    fun `it opens on the very picture Android's launch window shows`() {
        val bare = { Bitmap.createBitmap(288 * 3, 288 * 3, Bitmap.Config.ARGB_8888) }
        val launch = bare().also { b ->
            context.getDrawable(R.drawable.splash_mark)!!.run {
                assertEquals("drawn at the size Android 12 asks for", 288 * 3, intrinsicWidth)
                setBounds(0, 0, b.width, b.height)
                Canvas(b).apply { drawColor(android.graphics.Color.BLACK); this@run.draw(this) }
            }
        }
        rule.setContent { Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { TravellingMark(moving = false) } }
        pass(50)
        val whole = picture()
        val left = (whole.width - 864) / 2
        val top = (whole.height - 864) / 2
        var worst = 0; var off = 0; var lit = 0
        for (y in 0 until 864) for (x in 0 until 864) {
            val a = launch.getPixel(x, y); val b = whole.getPixel(left + x, top + y)
            val d = maxOf(abs(((a shr 16) and 255) - ((b shr 16) and 255)), abs(((a shr 8) and 255) - ((b shr 8) and 255)), abs((a and 255) - (b and 255)))
            if (a and 0xFFFFFF != 0) lit++
            if (d > 96) off++ // an edge that has moved by four tenths of a pixel or more; less is only how two ways of drawing smooth an edge
            worst = maxOf(worst, d)
        }
        println("SPLASH launch window against the app's first frame: $off of $lit lit pixels differ by more than 96, worst $worst")
        assertTrue("the mark is there", lit > 40_000)
        assertTrue("$off edge pixels differ (worst $worst): the picture would jump", off < 10)

        // And the part Android 12 shows is a circle 192 dp across: the whole mark lies inside it.
        for (y in 0 until 864) for (x in 0 until 864) if (launch.getPixel(x, y) and 0xFFFFFF != 0) {
            val dx = x - 432.0; val dy = y - 432.0
            assertTrue("nothing is cut off at $x,$y", dx * dx + dy * dy < 288.0 * 288.0)
        }
    }

    @Test fun `the wave starts from rest, gets going smoothly and comes round without a seam`() {
        assertEquals(0f, Mark.travelAfter(0f), 0f)
        assertTrue("the first frame barely moves", Mark.travelAfter(1 / 60f) < 0.05f)
        var before = 0f; var speed = 0f; var turns = 0
        for (frame in 1..600) {
            val now = Mark.travelAfter(frame / 60f)
            var step = now - before
            if (step < 0) { step += Mark.WAVELENGTH; turns++ }
            assertTrue("never backwards, never a jump: $step after $speed", step >= speed - 0.01f && step < 0.7f)
            speed = step; before = now
        }
        assertEquals("a wave goes by every two seconds", 4, turns)
    }

    @Test @Config(qualifiers = SPLASH_TV)
    fun `tv shows the splash until there are channels, then hands over with the remote on the first one`() {
        open(remote = true)
        rule.onNodeWithContentDescription("Airwave IPTV is loading").assertIsDisplayed()
        pass(700)
        shot("tv_splash")
        pass(1_600)
        shot("tv_splash_waiting")

        state = RepoState(catalog)
        rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
        val first = catalog.home.first().channels.first()
        assertEquals("still dissolving", 1, splashes())
        val focused = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        assertNotNull("the remote is on a channel while the splash is still going", focused)
        assertTrue("on the first one: $focused", focused!!.startsWith(first.name))
        shot("tv_splash_leaving")
        val t = android.os.SystemClock.uptimeMillis()
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            rule.activity.dispatchKeyEvent(KeyEvent(t, t + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        }
        rule.waitForIdle()
        assertEquals("and OK already plays it", first, played.single().first[played.single().second])
        pass(600)
        assertEquals("the splash is gone, not just invisible", 0, splashes())
    }

    @Test @Config(qualifiers = SPLASH_PHONE)
    fun `phone shows it too, a touch goes through while it leaves, and a failed download is told as before`() {
        open()
        pass(700)
        shot("phone_splash")
        state = RepoState(error = "Couldn't reach the channel list.")
        pass(1_000)
        assertEquals("the message has the screen to itself", 0, splashes())
        rule.onNodeWithText("Couldn't reach the channel list.").assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        pass(200)
        assertEquals(1, retried)
        assertEquals("trying again brings it back", 1, splashes())
        rule.onNodeWithContentDescription("Airwave IPTV is loading").assertIsDisplayed()

        state = RepoState(catalog)
        pass(100)
        assertEquals(1, splashes())
        rule.onNodeWithText("Settings").performClick()
        pass(100)
        rule.onNodeWithText("Check for changes now").assertIsDisplayed()
        pass(600)
        assertEquals(0, splashes())
    }

    @Test @Config(qualifiers = SPLASH_PHONE)
    fun `with channels already in hand there is no splash at all`() {
        state = RepoState(catalog)
        open()
        assertEquals(0, splashes())
    }

    @Test @Config(qualifiers = SPLASH_PHONE)
    fun `with fewer animations it stands still and goes at once`() {
        UserStore.setMotion(false)
        UserStore.setLook(Look.Backwater)
        open()
        val still = picture()
        assertEquals("in the look's own colour", Color(0xFF0A1C1F).toArgb(), still.getPixel(5, 5))
        pass(700)
        assertTrue("nothing moves", still.sameAs(picture()))
        state = RepoState(catalog)
        pass(60)
        assertEquals("and it is gone within a frame or two", 0, splashes())
    }

    /** The real activity, launched, left and closed: the hand-over from the launch window runs on old and new Android alike. */
    private fun launchForReal(look: Look) {
        UserStore.setLook(look)
        val activity = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).setup()
        val worn = android.util.TypedValue().also { activity.get().theme.resolveAttribute(android.R.attr.windowBackground, it, true) }
        assertEquals("the launch window's picture is not left behind the app", R.color.night, worn.resourceId)
        activity.pause().stop().destroy()
    }
    @Test @Config(qualifiers = SPLASH_PHONE) fun `the app itself starts and leaves on Android 15`() = Look.entries.forEach(::launchForReal)
    @Test @Config(sdk = [28], qualifiers = SPLASH_PHONE) fun `the app itself starts and leaves on Android 9`() = launchForReal(Look.Glass)

    /** The whole window as it is at this instant. */
    private fun picture(): Bitmap {
        val view = rule.activity.window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { view.draw(Canvas(b)) } }
    }
}
