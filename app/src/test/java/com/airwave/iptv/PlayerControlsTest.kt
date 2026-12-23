package com.airwave.iptv

import com.airwave.iptv.player.Status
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
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.Aspect
import com.airwave.iptv.player.Menu
import com.airwave.iptv.player.PlayerSession
import androidx.media3.common.Player
import com.airwave.iptv.player.RemoteScreen
import com.airwave.iptv.player.RemoteState
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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

    @Before fun setUp() = UserStore.reload(context)

    @Test fun `a channel that will not play is remembered, and one that is hidden moves on`() {
        val s = session(3)
        s.start(); idle(600)
        assertEquals(Status.Failed, s.status)
        assertEquals("no link worked, so it is marked", setOf("c1"), UserStore.broken.value)
        s.hideChannel()
        assertEquals(setOf("c1"), UserStore.hiddenChannels.value)
        assertEquals("the hidden channel leaves the queue", listOf("c2", "c3"), s.queue.map { it.id })
        assertEquals("the next channel takes over", "c2", s.channel.id)
        assertEquals("Channel 1 is hidden", s.notice)
        s.select(1); idle()
        s.hideChannel()
        assertEquals("hiding the last one steps back to what is left", "c2", s.channel.id)
        assertNull("and there is no 'last channel' to go back to", s.previous)
        s.close()

        val adult = Channel("a1", "After Dark", null, "US", listOf("XXX"), emptyList(), false, false, emptyList())
        assertTrue(adult.adult && !channels(1)[0].adult)
        assertTrue(channels(1)[0].asAdult().adult)
    }

    private fun channels(n: Int) = (1..n).map { Channel("c$it", "Channel $it", null, "IN", emptyList(), emptyList(), false, false, listOf(Stream("https://example.invalid/$it.m3u8"))) }

    /** No links are handed to the player, so nothing here touches the network. */
    private fun session(n: Int = 12, start: Int = 0) = PlayerSession(context, channels(n), start, ranker = { emptyList() })

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).run { if (ms > 0) idleFor(Duration.ofMillis(ms)) else idle() }
    private fun press(s: PlayerSession, code: Int) {
        assertTrue("key $code is used by the player", s.onKey(KeyEvent(KeyEvent.ACTION_DOWN, code)))
        s.onKey(KeyEvent(KeyEvent.ACTION_UP, code))
        idle()
    }

    @Test fun `sound carries on in the background without the picture`() {
        val s = session()
        s.start(); idle()
        val p = s.player!!
        assertNotNull("a media session is there for the lock screen, a headset and the notification", s.mediaSession)
        assertFalse(p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
        s.toBackground(true)
        assertTrue(s.background)
        assertTrue("the picture is switched off while nobody can see it", p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
        s.zap(1); idle(600)
        assertTrue("changing channel from the notification keeps it off", p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
        s.toBackground(false)
        assertFalse("back on screen, the picture returns", p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO))
        s.stop()
        assertNull("the media session ends with the player", s.mediaSession)
        assertFalse(s.background)
        s.close()
    }

    @Test fun `a headset or the notification can pause, play and change channel`() {
        val s = session(3)
        s.start(); idle()
        val outside = s.mediaSession!!.player
        assertTrue("Next is offered although live TV has a single item", outside.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(outside.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        outside.pause(); idle()
        assertTrue(s.paused)
        outside.play(); idle()
        assertFalse(s.paused)
        var stopped = false
        s.onStopRequested = { stopped = true }
        outside.stop(); idle()
        assertTrue("Stop from outside closes the player instead of leaving a dead screen", stopped)
        s.close()

        val alone = session(1)
        alone.start(); idle()
        assertFalse("with one channel there is nothing to skip to", alone.mediaSession!!.player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        alone.close()
    }

    private fun channel(id: String, name: String, vararg links: String, country: String = "IN") =
        Channel(id, name, null, country, emptyList(), emptyList(), false, false, links.map { Stream("https://example.invalid/$it") })

    @Test fun `when no link plays the latest list is asked once, and a newer link plays by itself`() {
        val old = channel("c1", "Channel 1", "old.m3u8")
        val repaired = channel("c1", "Channel 1", "new.m3u8", "old.m3u8")
        var asked = 0
        val s = PlayerSession(context, listOf(old) + channels(3).drop(1), 0, ranker = { it.streams }, latest = { asked++; Repo.Latest(repaired, true) })
        s.start(); idle()
        val tv = FakeTv()
        s.playOn(tv); idle()
        assertEquals(listOf("https://example.invalid/old.m3u8"), tv.played)
        assertEquals("nothing is asked while there is still a link to try", 0, asked)

        tv.tell!!(RemoteState.Failed); idle()
        assertEquals("the only link failed: the latest list is asked", 1, asked)
        assertEquals("and the link that was not tried yet plays, with nobody pressing anything", listOf("https://example.invalid/old.m3u8", "https://example.invalid/new.m3u8"), tv.played)
        assertEquals(Status.Loading, s.status)
        assertFalse(s.lookingUp)
        assertEquals("Found a newer link", s.notice)
        assertEquals("the channel carries its new links from now on", listOf("https://example.invalid/new.m3u8", "https://example.invalid/old.m3u8"), s.channel.streams.map { it.url })
        tv.tell!!(RemoteState.Playing)
        assertEquals(Status.Playing, s.status)

        tv.tell!!(RemoteState.Failed); idle()
        assertEquals("it was playing: the same link once more", 3, tv.played.size)
        tv.tell!!(RemoteState.Failed); idle()
        assertEquals("then the viewer is told. The list is not asked a second time for the same attempt", Status.Failed to 1, s.status to asked)
        assertTrue(s.listChecked)
        assertEquals("the link already known to be dead is not played again", 3, tv.played.size)

        s.retry(); idle()
        tv.tell!!(RemoteState.Failed); idle(); tv.tell!!(RemoteState.Failed); idle()
        assertEquals("Try again starts over, and that includes asking", 2, asked)
        s.close()
    }

    @Test fun `with no newer link, or no way to ask, the viewer is told as before`() {
        val old = channel("c1", "Channel 1", "old.m3u8")
        fun failing(latest: suspend (Channel) -> Repo.Latest): PlayerSession {
            val s = PlayerSession(context, listOf(old), 0, ranker = { it.streams }, latest = latest)
            s.start(); idle()
            val tv = FakeTv()
            s.playOn(tv); idle()
            tv.tell!!(RemoteState.Failed); idle()
            assertEquals("nothing else was played", 1, tv.played.size)
            return s
        }
        val same = failing { Repo.Latest(old, true) }
        assertEquals(Status.Failed, same.status)
        assertTrue("the list was checked, and says so on the screen", same.listChecked)
        same.close()

        val offline = failing { Repo.Latest(old, false) }
        assertEquals(Status.Failed, offline.status)
        assertFalse("the list could not be reached: no claim that it was checked", offline.listChecked)
        offline.close()

        val delisted = failing { Repo.Latest(null, true) }
        assertEquals(Status.Failed, delisted.status)
        delisted.close()

        val broken = failing { throw java.io.IOException("no route to host") }
        assertEquals("a look-up that goes wrong is not a crash", Status.Failed, broken.status)
        assertFalse(broken.listChecked)
        broken.close()

        // On this device a channel whose links all fail is still marked, but only once the look-up found nothing.
        val here = PlayerSession(context, channels(2), 0, ranker = { emptyList() }, latest = { Repo.Latest(channel("c1", "Channel 1", "1.m3u8"), true) })
        here.start(); idle(600)
        assertEquals(Status.Failed, here.status)
        assertEquals(setOf("c1"), UserStore.broken.value)
        here.close()
    }

    @Test fun `a channel is found again in a newer list by its id, or by name when it has none`() {
        val listed = listOf(
            channel("Asia.in@SD", "Asia TV", "asia-new.m3u8"),
            channel("u:https://example.invalid/kerala-new.m3u8", "Kerala Local", "kerala-new.m3u8"),
            channel("u:https://example.invalid/twin-a.m3u8", "Twin TV", "twin-a.m3u8"),
            channel("u:https://example.invalid/twin-b.m3u8", "Twin TV", "twin-b.m3u8"),
            channel("u:https://example.invalid/kerala-us.m3u8", "Kerala Local", "kerala-us.m3u8", country = "US"),
        )
        val catalog = CatalogBuilder.organize(listed, 1L)
        assertEquals("by its id", "https://example.invalid/asia-new.m3u8", Repo.asListedNow(channel("Asia.in@SD", "Asia TV", "asia-old.m3u8"), catalog)!!.streams[0].url)
        assertNull("a channel with an id that is gone from the list is gone", Repo.asListedNow(channel("Gone.in@SD", "Asia TV", "x.m3u8"), catalog))
        val moved = Repo.asListedNow(channel("u:https://example.invalid/kerala-old.m3u8", "kerala local", "kerala-old.m3u8"), catalog)
        assertEquals("one with no id is known by its address, so it is found by name and country", "https://example.invalid/kerala-new.m3u8", moved!!.streams[0].url)
        assertNull("but not when two channels share the name", Repo.asListedNow(channel("u:https://example.invalid/twin-old.m3u8", "Twin TV", "twin-old.m3u8"), catalog))
        assertNull(Repo.asListedNow(channel("Asia.in@SD", "Asia TV", "asia-old.m3u8"), null))
    }

    /** A TV that records what it was asked to do. */
    private class FakeTv(override val name: String = "Living room TV") : RemoteScreen {
        val played = mutableListOf<String>()
        var wasPaused = false; var wasMuted = false; var stopped = 0
        var tell: ((RemoteState) -> Unit)? = null
        override fun play(channel: Channel, stream: Stream, mime: String?, onState: (RemoteState) -> Unit) { played += stream.url; tell = onState }
        override fun setPaused(paused: Boolean) { wasPaused = paused }
        override fun setMuted(muted: Boolean) { wasMuted = muted }
        override fun stop() { stopped++ }
    }

    @Test fun `casting hands the channel to the TV and takes it back`() {
        val two = Channel("c1", "Channel 1", null, "IN", emptyList(), emptyList(), false, false, listOf(
            Stream("https://example.invalid/needs-headers.m3u8", userAgent = "Special/1.0"),
            Stream("https://example.invalid/a.m3u8"), Stream("https://example.invalid/b.m3u8"),
        ))
        val s = PlayerSession(context, listOf(two) + channels(3).drop(1), 0, ranker = { it.streams })
        s.start(); idle()
        val tv = FakeTv()
        s.playOn(tv); idle()
        assertNull("this device goes quiet", s.player)
        assertSame(tv, s.remote)
        assertEquals("links that need the app's own headers are not sent to a TV", listOf("https://example.invalid/a.m3u8"), tv.played)
        assertEquals(Status.Loading, s.status)
        tv.tell!!(RemoteState.Playing)
        assertEquals(Status.Playing, s.status)
        assertEquals(listOf("c1"), UserStore.recents.value)

        s.pause(); assertTrue(tv.wasPaused)
        tv.tell!!(RemoteState.Paused); assertTrue(s.paused)
        s.play(); assertFalse(tv.wasPaused)
        s.toggleMute(); assertTrue(tv.wasMuted)

        tv.tell!!(RemoteState.Failed); idle()
        assertEquals("it was playing: the same link is tried once more", 2, tv.played.size)
        tv.tell!!(RemoteState.Failed); idle()
        assertEquals("then the backup", "https://example.invalid/b.m3u8", tv.played.last())
        tv.tell!!(RemoteState.Failed); idle()
        assertEquals(Status.Failed, s.status)
        assertTrue("what a TV can't play is not held against the channel on this device", UserStore.broken.value.isEmpty())

        s.zap(1); idle(600)
        assertEquals("changing channel sends the next one to the TV", "https://example.invalid/2.m3u8", tv.played.last())
        tv.tell!!(RemoteState.Playing)

        s.playOn(null); idle()
        assertEquals(1, tv.stopped)
        assertNull(s.remote)
        assertNotNull("playback is back on this device", s.player)

        // The TV is switched off, or someone else takes it over.
        val again = FakeTv()
        s.playOn(again); idle()
        again.tell!!(RemoteState.Playing)
        var gone = false
        s.onRemoteGone = { gone = true }
        again.tell!!(RemoteState.Gone)
        assertTrue("the player is told, and does not start playing aloud here by itself", gone && s.player == null && s.remote == null)

        // A TV that never answers: back to this device.
        val silent = FakeTv("Bedroom TV")
        s.playOn(silent); idle()
        silent.tell!!(RemoteState.Gone); idle()
        assertEquals("Couldn't reach Bedroom TV", s.notice)
        assertNotNull(s.player)
        s.close()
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
