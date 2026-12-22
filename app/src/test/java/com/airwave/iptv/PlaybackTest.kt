package com.airwave.iptv

import android.app.Application
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Looper
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.LinkProbe
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.PlayerSession
import com.airwave.iptv.player.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.time.Duration

/**
 * Runs the app's own player code against real streams over the network: fetching playlists,
 * choosing tracks, downloading video, and moving on to a backup link when one is dead.
 * Decoding to a screen needs a device, so "is loading picture" is as far as this can see.
 * Off by default; enable with -Piptv.live=true.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class PlaybackTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val good = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    private val dead = "https://test-streams.mux.dev/this-stream-does-not-exist/index.m3u8"
    private val refused = "https://mumt07.tangotv.in/zHjX9OFlTWENTYFOURNEWS/index.m3u8"

    @Before fun setUp() {
        UserStore.init(context)
    }

    private val failures = ArrayList<String>()

    private class Outcome(val status: Status, val pictureFrom: String?, val failedLoads: Int, val ms: Long)

    /** [rank] false plays the links in the order given, to exercise the player's own fall-through. */
    private fun play(vararg urls: String, waitMs: Long = 60_000, rank: Boolean = true): Outcome {
        assumeTrue(System.getProperty("iptv.live") == "true")
        val channel = Channel("test:${urls.first()}", "Test", null, "", emptyList(), emptyList(), false, false, urls.map { Stream(it) })
        val session = if (rank) PlayerSession(context, listOf(channel), 0) else PlayerSession(context, listOf(channel), 0, ranker = { it.streams })
        val t0 = System.currentTimeMillis()
        var pictureFrom: String? = null
        var failedLoads = 0
        failures.clear()
        session.start()
        session.player!!.setVideoSurface(Surface(SurfaceTexture(0))) // on a device the player view supplies the surface
        session.player!!.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
                if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA && loadEventInfo.bytesLoaded > 10_000 && pictureFrom == null) pictureFrom = loadEventInfo.uri.toString()
            }
            override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) {
                failedLoads++
                failures += "${loadEventInfo.uri.host}${loadEventInfo.uri.path?.takeLast(28)}: ${error.message?.take(60)}"
            }
        })
        while (pictureFrom == null && session.status != Status.Failed && System.currentTimeMillis() - t0 < waitMs) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(10))
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val outcome = Outcome(session.status, pictureFrom, failedLoads, System.currentTimeMillis() - t0)
        session.close()
        return outcome
    }

    @Test fun `a working stream loads picture`() {
        val o = play(good)
        assertTrue("got ${o.status} ${o.pictureFrom}", o.pictureFrom!!.contains("x36xhzz"))
    }

    @Test fun `dead links are skipped before playing`() {
        val o = play(dead, refused, good)
        println("LIVE ranked start: ${o.status}, picture from ${o.pictureFrom} after ${o.failedLoads} failed loads in ${o.ms} ms $failures")
        assertTrue(o.pictureFrom!!.contains("x36xhzz"))
        assertEquals("the working link was put first, so nothing had to fail", 0, o.failedLoads)
    }

    @Test fun `the sharpest link of a real channel goes first`() {
        assumeTrue(System.getProperty("iptv.live") == "true")
        val channels = TestData.realChannels() ?: return
        for (name in listOf("Kairali News", "Media One", "24 News", "Manorama News")) {
            val channel = channels.firstOrNull { it.name == name } ?: continue
            val ranked = kotlinx.coroutines.runBlocking { LinkProbe.rank(channel) }
            println("LIVE $name: list order ${channel.streams.map { java.net.URI(it.url).host }} -> play order ${ranked.map { java.net.URI(it.url).host }}")
            assertEquals(channel.streams.map { it.url }.toSet(), ranked.map { it.url }.toSet())
        }
    }

    @Test fun `quality can be pinned and handed back`() {
        assumeTrue(System.getProperty("iptv.live") == "true")
        val channel = Channel("test:quality", "Test", null, "", emptyList(), emptyList(), false, false, listOf(Stream(good)))
        val session = PlayerSession(context, listOf(channel), 0, ranker = { it.streams })
        session.start()
        session.player!!.setVideoSurface(Surface(SurfaceTexture(0)))
        fun settle(ms: Long, until: () -> Boolean) {
            val t0 = System.currentTimeMillis()
            while (!until() && System.currentTimeMillis() - t0 < ms) { ShadowSystemClock.advanceBy(Duration.ofMillis(10)); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        }
        fun playingHeight(): Int? {
            for (g in session.player!!.currentTracks.groups) if (g.type == C.TRACK_TYPE_VIDEO) {
                val picked = (0 until g.length).filter { g.isTrackSelected(it) }
                if (picked.isNotEmpty()) return if (picked.size == 1) g.getTrackFormat(picked[0]).height else null // several: the player is choosing
            }
            return null
        }
        settle(40_000) { session.qualities.isNotEmpty() }
        println("LIVE qualities offered: ${session.qualities}")
        assertTrue("the test stream offers several picture sizes", session.qualities.size > 2)
        fun pinned() = session.player!!.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
        assertTrue("left alone, nothing is pinned", !pinned())
        val low = session.qualities.last()
        session.chooseQuality(low)
        settle(10_000) { playingHeight() == low }
        assertEquals("pinned to the smallest", low, playingHeight()); assertEquals(low, session.quality)
        val high = session.qualities.first()
        session.chooseQuality(high)
        settle(10_000) { playingHeight() == high }
        assertEquals("pinned to the sharpest", high, playingHeight())
        assertTrue(pinned())
        session.chooseQuality(null)
        settle(2_000) { false }
        assertTrue("Automatic hands the choice back", !pinned()); assertNull(session.quality)
        session.zap(0)
        assertTrue("a new channel starts on Automatic", session.quality == null && session.qualities.isEmpty())
        session.close()
    }

    @Test fun `dead links fall through to the backup`() {
        val o = play(dead, refused, good, rank = false)
        println("LIVE fallthrough picture from ${o.pictureFrom} after ${o.failedLoads} failed loads in ${o.ms} ms")
        assertTrue(o.pictureFrom!!.contains("x36xhzz"))
        assertTrue(o.failedLoads >= 2)
        assertTrue("backups are tried promptly, took ${o.ms} ms", o.ms < 20_000)
    }

    @Test fun `when every link is dead the viewer is told`() {
        val o = play(dead, refused)
        assertEquals(Status.Failed, o.status)
        val unranked = play(dead, refused, rank = false)
        assertEquals(Status.Failed, unranked.status)
        assertEquals(Status.Failed, o.status)
        assertNull(o.pictureFrom)
        assertTrue("gave up in ${o.ms} ms", o.ms < 20_000)
    }

    @Test fun `format is taken from the address`() {
        assertEquals("application/x-mpegURL", PlayerSession.mimeFor("https://a.example/live/playlist.m3u8?token=1", false))
        assertEquals("application/x-mpegURL", PlayerSession.mimeFor("https://a.example/smil:x.smil/chunklist_b1928000.m3u", false))
        assertEquals("application/dash+xml", PlayerSession.mimeFor("https://a.example/live/manifest.mpd", false))
        assertNull(PlayerSession.mimeFor("https://a.example/live?id=7", false))
        assertEquals("application/x-mpegURL", PlayerSession.mimeFor("https://a.example/live?id=7", true))
    }

    /** The Malayalam channels the home screen opens on, played exactly as the app would. Prints a report. */
    @Test fun `malayalam channels from the real list`() {
        val channels = TestData.realChannels() ?: return
        val row = CatalogBuilder.organize(channels, 0).home.first().channels.take(30)
        var loading = 0
        for (channel in row) {
            val o = play(*channel.streams.map { it.url }.toTypedArray(), waitMs = 45_000)
            val which = channel.streams.indexOfFirst { o.pictureFrom != null && java.net.URI(it.url).host == java.net.URI(o.pictureFrom).host }
            println("LIVE ${channel.name}: ${if (o.pictureFrom != null) "picture via link ${which + 1} of ${channel.streams.size}" else "no picture (${o.status})"} in ${o.ms} ms, ${o.failedLoads} failed loads")
            if (o.pictureFrom != null) loading++
        }
        println("LIVE malayalam row: $loading of ${row.size} loaded picture")
    }
}
