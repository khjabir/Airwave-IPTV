package com.airwave.iptv

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.Aspect
import com.airwave.iptv.player.Menu
import com.airwave.iptv.player.PlayerSession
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
import java.time.Duration

/** The player's controls without a screen: what each key and button does to the session. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class PlayerControlsTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun setUp() = UserStore.init(context)

    private fun channels(n: Int) = (1..n).map { Channel("c$it", "Channel $it", null, "IN", emptyList(), emptyList(), false, false, listOf(Stream("https://example.invalid/$it.m3u8"))) }

    /** No links are handed to the player, so nothing here touches the network. */
    private fun session(n: Int = 12, start: Int = 0) = PlayerSession(context, channels(n), start, ranker = { emptyList() })

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).run { if (ms > 0) idleFor(Duration.ofMillis(ms)) else idle() }
    private fun press(s: PlayerSession, code: Int) {
        assertTrue("key $code is used by the player", s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, code)))
        s.onKey(KeyEvent(KeyEvent.ACTION_UP, code))
        idle()
    }

    @Test fun `pause, play and mute`() {
        val s = session()
        s.start(); idle()
        assertFalse(s.paused)
        press(s, KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertTrue("the Pause key pauses", s.paused)
        press(s, KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertTrue("and pressing it again does not start it", s.paused)
        press(s, KeyEvent.KEYCODE_MEDIA_PLAY)
        assertFalse("the Play key plays", s.paused)
        press(s, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertTrue(s.paused)
        s.togglePlay(); idle()
        assertFalse(s.paused)
        s.pause(); idle()
        s.zap(1); idle(500)
        assertFalse("a new channel starts playing even if the last one was paused", s.paused)

        s.toggleMute()
        assertTrue(s.muted); assertEquals(0f, s.player!!.volume); assertEquals("Sound off", s.notice)
        s.stop(); s.start(); idle()
        assertEquals("still silent after coming back to the app", 0f, s.player!!.volume)
        s.toggleMute()
        assertEquals(1f, s.player!!.volume)
        idle(2500)
        assertNull("the note goes away by itself", s.notice)
        s.close()
    }

    @Test fun `number keys jump to a channel`() {
        val s = session(12)
        press(s, KeyEvent.KEYCODE_5)
        assertEquals("5 can only mean channel 5 in a list of 12, so there is no wait", 4, s.index)
        press(s, KeyEvent.KEYCODE_1)
        assertEquals("1 could still become 10, 11 or 12", "1", s.typed)
        assertEquals("the channel it points at is shown meanwhile", "Channel 1", s.typedChannel?.name)
        assertEquals(4, s.index)
        press(s, KeyEvent.KEYCODE_NUMPAD_2)
        assertEquals(11, s.index); assertEquals("", s.typed)
        press(s, KeyEvent.KEYCODE_1); idle(1700)
        assertEquals("left alone, 1 means channel 1", 0, s.index)
        press(s, KeyEvent.KEYCODE_1); press(s, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("OK jumps without waiting", 0, s.index); assertEquals("", s.typed)
        press(s, KeyEvent.KEYCODE_1); press(s, KeyEvent.KEYCODE_3)
        assertEquals(0, s.index); assertEquals("No channel 13 in this list", s.notice)
        press(s, KeyEvent.KEYCODE_1); press(s, KeyEvent.KEYCODE_BACK)
        assertEquals("Back forgets the number", "", s.typed)
        idle(1700)
        assertEquals(0, s.index)
        press(s, KeyEvent.KEYCODE_0)
        assertEquals("a leading zero is nothing", "", s.typed)
        s.close()
    }

    @Test fun `last channel goes back and forth`() {
        val s = session(12, start = 2)
        assertNull(s.previous)
        s.select(7)
        assertEquals(2, s.previous)
        press(s, KeyEvent.KEYCODE_LAST_CHANNEL)
        assertEquals(2, s.index); assertEquals(7, s.previous)
        s.recall()
        assertEquals(7, s.index)
        s.select(7)
        assertEquals("choosing the same channel again keeps the one before it", 2, s.previous)
        s.close()
    }

    @Test fun `sleep timer stops the player`() {
        val s = session()
        var slept = 0
        s.onSleep = { slept++ }
        s.start(); idle()
        s.sleepIn(30)
        assertEquals(30, s.sleepMinutesLeft())
        idle(10 * 60_000L + 1_000)
        assertEquals("rounded up to whole minutes", 20, s.sleepMinutesLeft())
        s.sleepIn(15)
        assertEquals("choosing again restarts it", 15, s.sleepMinutesLeft())
        idle(14 * 60_000L)
        assertEquals(0, slept)
        idle(61_000)
        assertEquals(1, slept); assertNull(s.sleepMinutesLeft()); assertTrue(s.paused)
        s.sleepIn(15); s.sleepIn(null)
        idle(16 * 60_000L)
        assertEquals("Off cancels it", 1, slept)
        s.close()
    }

    @Test fun `a locked screen ignores everything but points at the way out`() {
        val s = session(12, start = 3)
        s.showPanel()
        s.lock()
        assertTrue(s.locked); assertFalse(s.panelVisible); assertTrue("Unlock shows at first", s.unlockOffered)
        idle(3100)
        assertFalse(s.unlockOffered)
        assertFalse("other keys do nothing", s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("digits too", !s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)) && s.typed.isEmpty())
        assertEquals(3, s.index)
        assertTrue("Back is swallowed, so it cannot close the player", s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertTrue(s.onKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        assertTrue("and brings Unlock back", s.unlockOffered)
        s.unlock()
        assertFalse(s.locked)
        press(s, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(4, s.index)
        s.close()
    }

    @Test fun `picture size cycles and is kept for the next channel`() {
        val s = session()
        assertEquals(Aspect.Fit, s.aspect)
        press(s, KeyEvent.KEYCODE_TV_ZOOM_MODE)
        assertEquals(Aspect.Fill, s.aspect); assertEquals("Picture: Fill", s.notice)
        s.cycleAspect(); assertEquals(Aspect.Stretch, s.aspect)
        assertEquals("a player opened later starts the same way", Aspect.Stretch, session().aspect)
        s.cycleAspect(); assertEquals(Aspect.Fit, s.aspect)
        s.close()
    }

    @Test fun `the menu key opens options and Back steps out of them`() {
        val s = session()
        s.showPanel()
        press(s, KeyEvent.KEYCODE_MENU)
        assertEquals(Menu.Main, s.menu); assertFalse("the channel list makes way", s.panelVisible)
        assertFalse("arrows belong to the menu while it is open", s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(0, s.index)
        s.openMenu(Menu.Sleep)
        press(s, KeyEvent.KEYCODE_BACK)
        assertEquals("Back from a list of choices returns to the menu", Menu.Main, s.menu)
        press(s, KeyEvent.KEYCODE_BACK)
        assertNull(s.menu)
        assertFalse("with nothing open, Back is left to close the player", s.onKey(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        s.close()
    }

    @Test fun `what a stream offers becomes the quality, sound and subtitle choices`() {
        fun video(h: Int) = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(h * 16 / 9).setHeight(h).setAverageBitrate(h * 3000).build()
        fun audio(lang: String?) = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(lang).build()
        fun text(lang: String?, label: String? = null) = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(lang).setLabel(label).build()
        fun group(selected: Boolean, vararg formats: Format) =
            Tracks.Group(TrackGroup(*formats), formats.size > 1, IntArray(formats.size) { C.FORMAT_HANDLED }, BooleanArray(formats.size) { selected && it == 0 })

        val s = session()
        s.readTracks(Tracks(listOf(
            group(true, video(360), video(1080), video(720), video(720)),
            group(false, audio("en")), group(true, audio("ml")), group(false, audio(null)),
            group(false, text("en")), group(true, text(null, "Signs")),
        )))
        assertEquals("sharpest first, each height once", listOf(1080, 720, 360), s.qualities)
        assertEquals(listOf("English", "Malayalam", "Sound 3"), s.audioTracks.map { it.label })
        assertEquals("the one that is playing is marked", 1, s.audio)
        assertEquals(listOf("English", "Signs"), s.subtitleTracks.map { it.label })
        assertEquals(1, s.subtitle)

        s.readTracks(Tracks(listOf(group(true, video(576)), group(true, audio("ml")))))
        assertTrue("one picture size and one language leave nothing to choose", s.qualities.isEmpty() && s.audioTracks.isEmpty() && s.subtitleTracks.isEmpty())
        assertNull(s.subtitle)
        s.close()
    }
}
