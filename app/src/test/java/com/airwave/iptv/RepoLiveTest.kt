package com.airwave.iptv

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Repo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Downloads the real lists from iptv-org exactly as the app does on first start. Enable with -Piptv.live=true. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class RepoLiveTest {
    private fun waitFor(what: String, seconds: Int = 90, done: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (!done()) {
            assertTrue("timed out waiting for $what; state=${Repo.state.value.error}", System.currentTimeMillis() < until)
            Thread.sleep(100)
        }
    }

    @Test fun `first start downloads the list and the next check is cheap`() {
        assumeTrue(System.getProperty("iptv.live") == "true")
        val context: Context = ApplicationProvider.getApplicationContext()
        val t0 = System.currentTimeMillis()
        Repo.init(context)
        waitFor("the first download") { Repo.state.value.catalog != null && !Repo.state.value.refreshing }
        val first = Repo.state.value
        val catalog = first.catalog ?: error("no catalogue")
        println("LIVE first start: ${catalog.channels.size} channels in ${System.currentTimeMillis() - t0} ms; home opens with ${catalog.home.first().title} (${catalog.home.first().channels.size})")
        assertNull(first.error)
        assertTrue(catalog.channels.size > 5000)
        assertEquals("Malayalam", catalog.home.first().title)
        assertTrue(catalog.channels.count { it.streams.size > 1 } > 500)
        val dir = File(context.filesDir, "lists")
        println("LIVE on device: " + dir.listFiles()!!.sortedBy { it.name }.joinToString { "${it.name} ${it.length() / 1024} KB" })
        assertTrue(File(dir, "catalog.bin").length() > 100_000)

        val before = dir.listFiles()!!.associate { it.name to it.lastModified() }
        val t1 = System.currentTimeMillis()
        Repo.refresh()
        waitFor("the re-check to start", 10) { Repo.state.value.refreshing || (Repo.state.value.catalog?.updatedAt ?: 0) > catalog.updatedAt }
        waitFor("the re-check") { !Repo.state.value.refreshing }
        println("LIVE re-check took ${System.currentTimeMillis() - t1} ms, error=${Repo.state.value.error}")
        assertNull(Repo.state.value.error)
        assertEquals("unchanged lists are not downloaded again", before["index.m3u"], File(dir, "index.m3u").lastModified())
        assertEquals(catalog.channels.size, Repo.state.value.catalog?.channels?.size)

        // A channel that will not play asks for the channel as the latest list has it.
        val some = catalog.channels.first { !it.id.startsWith("u:") }
        val calls = dir.listFiles()!!.associate { it.name to it.lastModified() }
        val t2 = System.currentTimeMillis()
        val latest = kotlinx.coroutines.runBlocking { Repo.latest(some) }
        println("LIVE look-up for ${some.name} took ${System.currentTimeMillis() - t2} ms")
        assertTrue("the list counts as checked", latest.checked)
        assertEquals(some.id, latest.channel?.id)
        assertEquals("it was checked a moment ago, so nothing is fetched for this", calls, dir.listFiles()!!.associate { it.name to it.lastModified() })
        assertTrue(System.currentTimeMillis() - t2 < 2000)

        // The programme guide, from the public guides themselves, for the channels just downloaded.
        com.airwave.iptv.data.UserStore.reload(context)
        com.airwave.iptv.data.UserStore.setGuide(true)
        Guide.reset(File(context.cacheDir, "guide-live-${System.nanoTime()}"))
        val all = Repo.state.value.catalog!!.channels
        val indian = all.filter { it.country == "IN" }
        for (name in listOf("Asianet", "Asianet News", "Manorama News", "Mazhavil Manorama", "DW English", "Bloomberg TV")) {
            val c = all.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: all.firstOrNull { it.name.startsWith(name, ignoreCase = true) } ?: continue
            val t3 = System.currentTimeMillis()
            val got = kotlinx.coroutines.runBlocking { Guide.scheduleFor(c) }
            val on = Guide.onNow(got?.list, System.currentTimeMillis())
            println("LIVE guide: ${c.name} (${c.id}) in ${System.currentTimeMillis() - t3} ms -> ${got?.credit ?: "no guide"}: now ${on?.now?.title}, next ${on?.next?.title}, ${got?.list?.size ?: 0} programmes")
        }
        val t4 = System.currentTimeMillis()
        val covered = kotlinx.coroutines.runBlocking { all.filter { Guide.scheduleFor(it) != null } }
        val malayalam = covered.filter { "Malayalam" in it.languages }
        println("LIVE guide: ${covered.size} of ${all.size} channels have a programme on now (${covered.count { it.country == "IN" }} of ${indian.size} Indian, ${covered.count { it.country == "US" }} American); asking about every channel took ${System.currentTimeMillis() - t4} ms")
        println("LIVE guide: Malayalam with a programme on now (${malayalam.size}): " + malayalam.joinToString { it.name })
        println("LIVE guide on device: " + File(context.cacheDir, "").listFiles()!!.filter { it.name.startsWith("guide-live") }.flatMap { it.listFiles()!!.toList() }.joinToString { "${it.name} ${it.length() / 1024} KB" })
        assertTrue("the public guides answer for a fair number of channels", covered.size > 100)

        // The same for the cards and the guide page: all channels in one go, from what was just fetched and then as after a restart.
        val t5 = System.currentTimeMillis()
        kotlinx.coroutines.runBlocking { Guide.fill(mayDownload = true) }
        println("LIVE board: ${Guide.board.value!!.schedules.size} channels, ${Guide.titles.value.size} with a title now, in ${System.currentTimeMillis() - t5} ms from memory")
        val t6 = System.currentTimeMillis()
        repeat(20) { Guide.tick() }
        println("LIVE board: working out what is on takes ${(System.currentTimeMillis() - t6) / 20.0} ms")
        assertTrue(Guide.titles.value.size > 100)

        // Trying channels in the background, on real links from here: a small sample, to see the pace and that nothing is misjudged wholesale.
        val sample = com.airwave.iptv.data.Checker.candidates(Repo.state.value.catalog!!, emptyList(), emptyList())
        val t7 = System.currentTimeMillis()
        kotlinx.coroutines.runBlocking { com.airwave.iptv.data.Checker.check(sample, byHand = true) }
        val p = com.airwave.iptv.data.Checker.progress.value!!
        println("LIVE check: ${p.done} of ${p.of} tried in ${(System.currentTimeMillis() - t7) / 1000} s, ${p.dead} don't answer from here, offline=${p.offline}")
    }
}
