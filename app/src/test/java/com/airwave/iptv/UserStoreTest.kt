package com.airwave.iptv

import android.app.Application
import org.robolectric.Shadows.shadowOf
import com.airwave.iptv.ui.lightOf
import com.airwave.iptv.ui.LogoTones
import com.airwave.iptv.data.Look
import androidx.compose.ui.graphics.Color
import android.graphics.Color as AndroidColor
import android.graphics.Bitmap
import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Leave
import com.airwave.iptv.data.Taste
import com.airwave.iptv.data.UserStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Duration

/** What the viewer chooses is kept, and shapes the lists the way Settings says it does. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class UserStoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun setUp() = UserStore.reload(context)

    @Test fun `a first start is Malayalam and India with nothing hidden`() {
        assertEquals(Taste(language = "Malayalam", country = "IN"), UserStore.taste.value)
        assertEquals(Leave.Window, UserStore.leave.value)
        assertFalse(UserStore.hideBroken.value)
    }

    @Test fun `choices survive a restart`() {
        UserStore.setHome("Tamil", null)
        UserStore.setChannelHidden("A.in", true); UserStore.setChannelHidden("B.in", true); UserStore.setChannelHidden("A.in", false)
        UserStore.setCategoryHidden("Shop", true); UserStore.setCategoryHidden(Taste.NO_CATEGORY, true); UserStore.setCategoryHidden(Channel.ADULT, true)
        UserStore.setLeave(Leave.Sound)
        val expected = Taste("Tamil", null, setOf("B.in"), setOf("Shop", Taste.NO_CATEGORY, Channel.ADULT))
        assertEquals(expected, UserStore.taste.value)
        UserStore.reload(context)
        assertEquals("read back from what was saved", expected, UserStore.taste.value)
        assertEquals(Leave.Sound, UserStore.leave.value)
        UserStore.setHome(null, null); UserStore.reload(context)
        assertEquals("choosing none is remembered as none, not as the default", null, UserStore.taste.value.language)
    }

    @Test fun `favourites keep the order they are put in`() {
        for (id in listOf("c", "b", "a")) UserStore.toggleFavourite(id) // newest first: a, b, c
        assertEquals(listOf("a", "b", "c"), UserStore.favourites.value)
        assertEquals(1, UserStore.moveFavourite("a", 1))
        assertEquals(listOf("b", "a", "c"), UserStore.favourites.value)
        assertEquals("stops at the end", 2, UserStore.moveFavourite("a", 5))
        assertEquals(0, UserStore.moveFavourite("c", -9))
        assertEquals(listOf("c", "b", "a"), UserStore.favourites.value)
        assertEquals(-1, UserStore.moveFavourite("nope", 1))
        UserStore.reload(context)
        assertEquals(listOf("c", "b", "a"), UserStore.favourites.value)
    }

    @Test fun `watch again can be cleared`() {
        UserStore.addRecent("a"); UserStore.addRecent("b")
        assertEquals(listOf("b", "a"), UserStore.recents.value)
        UserStore.clearRecents()
        assertTrue(UserStore.recents.value.isEmpty())
        UserStore.reload(context)
        assertTrue(UserStore.recents.value.isEmpty())
    }

    @Test fun `channels that failed are remembered for three days and can be hidden`() {
        UserStore.toggleFavourite("fav")
        UserStore.markFailed("x"); UserStore.markFailed("y"); UserStore.markFailed("fav")
        assertEquals(setOf("x", "y", "fav"), UserStore.broken.value)
        assertTrue("only marked, not hidden, until asked", UserStore.taste.value.hiddenChannels.isEmpty())
        UserStore.setHideBroken(true)
        assertEquals("a favourite is never hidden", setOf("x", "y"), UserStore.taste.value.hiddenChannels)
        UserStore.markWorking("x")
        assertEquals("it played, so it is back", setOf("y"), UserStore.taste.value.hiddenChannels)
        UserStore.reload(context)
        assertEquals(setOf("y", "fav"), UserStore.broken.value); assertTrue(UserStore.hideBroken.value)

        val start = System.currentTimeMillis()
        try {
            UserStore.clock = { start + Duration.ofDays(2).toMillis() }; UserStore.reload(context)
            assertEquals(setOf("y", "fav"), UserStore.broken.value)
            UserStore.clock = { start + Duration.ofDays(4).toMillis() }; UserStore.reload(context)
            assertTrue("after three days a channel gets another chance", UserStore.broken.value.isEmpty() && UserStore.taste.value.hiddenChannels.isEmpty())
        } finally { UserStore.clock = System::currentTimeMillis }

        UserStore.markFailed("z"); UserStore.forgetBroken()
        assertTrue(UserStore.broken.value.isEmpty())
        UserStore.setHideBroken(false)
    }

    @Test fun `a fresh install wears Pure black and moves, and both choices are kept`() {
        assertEquals(Look.Black, UserStore.look.value)
        assertEquals("Pure black is listed first, as the one a fresh install gets", Look.Black, Look.entries.first())
        assertTrue(UserStore.motion.value)
        UserStore.setLook(Look.Glass); UserStore.setMotion(false)
        UserStore.reload(context)
        assertEquals(Look.Glass, UserStore.look.value)
        assertFalse(UserStore.motion.value)
    }

    @Test fun `a device Android calls low on memory starts still, until the viewer says otherwise`() {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        shadowOf(manager).setIsLowRamDevice(true)
        UserStore.reload(context)
        assertEquals("the look that costs least to draw, as everywhere", Look.Black, UserStore.look.value)
        assertFalse(UserStore.motion.value)
        UserStore.setLook(Look.Glass); UserStore.setMotion(true)
        UserStore.reload(context)
        assertEquals("but the choice is the viewer's", Look.Glass to true, UserStore.look.value to UserStore.motion.value)
    }

    @Test fun `a logo lends its own colour to the light, and a grey one lends none`() {
        fun logo(paint: (Int, Int) -> Int): Bitmap {
            val b = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            for (y in 0 until 48) for (x in 0 until 48) b.setPixel(x, y, paint(x, y))
            return b
        }
        val clear = 0x00000000
        // A red mark with a small blue corner, on nothing.
        val red = logo { x, y -> if (x in 8..40 && y in 12..36) (if (x > 34 && y > 30) 0xFF1030D0.toInt() else 0xFFD81E28.toInt()) else clear }
        val vivid = LogoTones.vividOf(red)
        assertTrue("mostly red: ${Integer.toHexString(vivid)}", AndroidColor.red(vivid) > 180 && AndroidColor.blue(vivid) < 90)
        // White lettering on nothing, and a grey photograph.
        assertEquals(0, LogoTones.vividOf(logo { x, y -> if ((x + y) % 3 == 0) 0xFFFFFFFF.toInt() else clear }))
        assertEquals(0, LogoTones.vividOf(logo { x, y -> AndroidColor.rgb(40 + x * 3, 40 + x * 3, 44 + x * 3) }))
        // A grey logo with one coloured dot is still a grey logo.
        assertEquals(0, LogoTones.vividOf(logo { x, y -> if (x == 2 && y == 2) 0xFFFF0000.toInt() else 0xFF808080.toInt() }))

        LogoTones.remember("https://example.org/red.png", red)
        fun named(logo: String?) = Channel("Red.in", "Red TV", logo, "IN", emptyList(), emptyList(), false, false, emptyList())
        val channel = named("https://example.org/red.png")
        val light = lightOf(channel)
        assertTrue("the light is the logo's red, evened out", light.red > 0.7f && light.blue < 0.45f && light.green < 0.45f)
        val unseen = named("https://example.org/not-loaded-yet.png")
        assertTrue("a logo that has not arrived lends nothing yet", lightOf(unseen) == Color.Unspecified)
        assertTrue("a channel without a logo lends the colour of its initials plate", lightOf(named(null)) != Color.Unspecified)
    }
}
