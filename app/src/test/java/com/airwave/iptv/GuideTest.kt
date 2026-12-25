package com.airwave.iptv

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.player.Menu
import com.airwave.iptv.player.PlayerSession
import com.airwave.iptv.player.RemoteScreen
import com.airwave.iptv.player.RemoteState
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.util.zip.GZIPOutputStream

/**
 * The programme guide. The examples in fixture/guide.json are answered here exactly as the web
 * tests answer them (web/test/guide.test.mjs): the two apps follow one set of rules about names,
 * times, reading a guide file and what counts as "on now".
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class GuideTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val fixture = JSONObject(javaClass.getResourceAsStream("/fixture/guide.json")!!.bufferedReader().readText())
    private fun examples(kind: String) = fixture.getJSONArray(kind).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun rows(list: List<Guide.Programme>) = list.map { listOf<Any>(it.start, it.stop, it.title, it.sub, it.desc, it.category) }
    private fun rows(json: JSONArray) = List(json.length()) { i -> json.getJSONArray(i).let { r -> listOf<Any>(r.getLong(0), r.getLong(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5)) } }
    private fun programmes(json: JSONArray) = rows(json).map { Guide.Programme(it[0] as Long, it[1] as Long, it[2] as String, it[3] as String, it[4] as String, it[5] as String) }
    private fun number(o: JSONObject, key: String): Long? = if (o.isNull(key)) null else o.getLong(key)

    @Before fun setUp() {
        UserStore.reload(context)
        UserStore.setGuide(true)
    }

    private val realChannels = Guide.channels
    private val realFetcher = Guide.fetcher

    @After fun tearDown() {
        Guide.reset(null)
        Guide.clock = System::currentTimeMillis
        Guide.files = Guide.FILES
        Guide.channels = realChannels
        Guide.fetcher = realFetcher
    }

    // ----------------------------------------------- the rules, as the web app has them

    @Test fun `names, times and text are read as the web app reads them`() {
        for (x in examples("names")) {
            val answer = x.getJSONArray("answer")
            assertEquals(x.getString("name"), answer.getString(0) to answer.getString(1), Guide.strictKey(x.getString("name")) to Guide.looseKey(x.getString("name")))
        }
        for (x in examples("times")) assertEquals(x.getString("text"), number(x, "answer"), Guide.timeOf(x.getString("text")))
        for (x in examples("iso")) assertEquals(x.getString("text"), number(x, "answer"), Guide.isoTime(x.getString("text")))
        for (x in examples("texts")) assertEquals(x.getString("raw"), x.getString("answer"), Guide.textOf(x.getString("raw")))
        assertTrue("the examples are there", examples("names").size > 10 && examples("times").size > 10 && examples("texts").size > 5)
    }

    private fun readAll(guide: JSONObject, chunk: Int): Map<String, List<List<Any>>> {
        val ours = guide.getJSONArray("ours").let { a -> List(a.length()) { a.getJSONArray(it).getString(0) to a.getJSONArray(it).getString(1) } }
        val reading = Guide.Reading(ours, guide.getBoolean("byName"), guide.getLong("now"))
        val scanner = Guide.Scanner(reading::channel, reading::programme)
        val xml = guide.getString("xml")
        var i = 0
        while (i < xml.length) { scanner.push(xml.substring(i, minOf(xml.length, i + chunk))); i += chunk }
        scanner.end()
        return reading.result().mapValues { rows(it.value) }
    }

    @Test fun `a guide file gives the same channels and programmes as on the web, however the download is cut up`() {
        val guides = examples("guides")
        assertEquals(4, guides.size)
        for (guide in guides) {
            val answer = guide.getJSONObject("answer")
            val expected = answer.keys().asSequence().associateWith { rows(answer.getJSONArray(it)) }
            for (chunk in listOf(guide.getInt("chunk"), 1, 3, 17, 64, 1 shl 20)) assertEquals("${guide.getString("what")} in pieces of $chunk", expected, readAll(guide, chunk))
        }
        // The first example, the way a real one arrives: as bytes, packed.
        val first = guides[0]
        val ours = first.getJSONArray("ours").let { a -> List(a.length()) { a.getJSONArray(it).getString(0) to a.getJSONArray(it).getString(1) } }
        val packed = Guide.read(gzip(first.getString("xml")).inputStream(), ours, true, first.getLong("now"))
        val plain = Guide.read(first.getString("xml").toByteArray().inputStream(), ours, true, first.getLong("now"))
        assertEquals(readAll(first, 64), packed.mapValues { rows(it.value) })
        assertEquals(packed.mapValues { rows(it.value) }, plain.mapValues { rows(it.value) })
    }

    @Test fun `a schedule service's answer and the present moment are read as on the web`() {
        for (x in examples("atlas")) assertEquals(x.getString("what"), rows(x.getJSONArray("answer")), rows(Guide.fromAtlas(x.getJSONObject("json"), x.getLong("now"))))
        for (x in examples("moments")) {
            val on = Guide.onNow(programmes(x.getJSONArray("list")), x.getLong("at"))
            val what = x.getString("what")
            if (x.isNull("answer")) { assertNull(what, on); continue }
            val answer = x.getJSONObject("answer")
            fun row(key: String) = if (answer.isNull(key)) null else answer.getJSONArray(key).getString(2)
            assertEquals(what, row("now"), on?.now?.title)
            assertEquals(what, row("next"), on?.next?.title)
            assertEquals(what, rows(answer.getJSONArray("later")), rows(on!!.later))
        }
        assertEquals(8, examples("moments").size)
    }

    // ------------------------------------------------------------- the guide at work

    private val hour = 3_600_000L
    private val t0 = 1_798_200_000_000L // noon UTC on 25 December 2026
    private var now = t0
    private val served = HashMap<String, ByteArray>()
    private val etags = HashMap<String, String>()
    private val calls = ArrayList<String>()
    private val india = Guide.Source("in", "https://guides.test/in.xml.gz", "IN", names = true, credit = "India guide")
    private val world = Guide.Source("atlas", "https://guides.test/atlas.xml.gz", null, names = false, credit = "Broadcast Atlas")
    private val asianet = channel("Asianet.in@HD", "Asianet HD")
    private val manorama = channel("ManoramaNews.in@SD", "Manorama News")
    private val dw = channel("DW.de@English", "DW English", "DE")
    private val local = channel("u:abc", "Kerala Vision")

    private fun channel(id: String, name: String, country: String = "IN") = Channel(id, name, null, country, emptyList(), emptyList(), false, false, listOf(Stream("https://example.invalid/$id.m3u8")))
    private fun gzip(text: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
    private fun stamp(ms: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms)) + " +0000"
    private fun day(id: String, from: Long, vararg titles: String) = titles.mapIndexed { i, title -> "<programme start=\"${stamp(from + i * hour)}\" stop=\"${stamp(from + (i + 1) * hour)}\" channel=\"$id\"><title>$title</title></programme>" }
    private fun xmltv(channels: List<Pair<String, String>>, programmes: List<String>) =
        "<?xml version=\"1.0\"?><tv>" + channels.joinToString("") { "<channel id=\"${it.first}\"><display-name>${it.second}</display-name></channel>" } + programmes.joinToString("") + "</tv>"

    /** A world with two guide files, a clock that stands still, and a folder that survives "restarts". */
    private fun world(folder: File = File(context.cacheDir, "guide-test-${System.nanoTime()}"), own: String = ""): File {
        Guide.reset(folder, own)
        Guide.clock = { now }
        Guide.files = listOf(india, world)
        Guide.channels = { listOf(asianet, manorama, dw, local) }
        Guide.fetcher = { url, etag, _ ->
            calls += url
            val body = served[url]
            when {
                body == null -> Guide.Fetched(404, null, null, null, null)
                etag != null && etag == etags[url] -> Guide.Fetched(304, null, etag, null, null)
                else -> Guide.Fetched(200, body.inputStream(), etags[url], null, null)
            }
        }
        return folder
    }
    private fun ask(channel: Channel) = runBlocking { Guide.scheduleFor(channel) }
    private fun nowOn(channel: Channel) = ask(channel)?.let { Guide.onNow(it.list, now)?.now?.title }

    @Test fun `an Indian channel is found by name in the country's guide, and one download serves them all`() {
        world()
        served[india.url] = gzip(xmltv(listOf("101" to "Asianet HD", "102" to "Manorama News"), day("101", t0 - hour, "Santhwanam", "Kudumbavilakku", "Mounaragam") + day("102", t0 - hour, "Nere Chovve", "Counter Point", "Nine O'Clock News")))
        val first = ask(asianet)!!
        assertEquals("India guide", first.credit)
        assertEquals("Kudumbavilakku" to "Mounaragam", Guide.onNow(first.list, now)!!.let { it.now!!.title to it.next!!.title })
        assertEquals("Counter Point", nowOn(manorama))
        assertEquals("one download served both channels, and no other guide was asked", listOf(india.url), calls)

        UserStore.setGuide(false)
        assertNull("switched off in Settings, nothing is shown", ask(asianet))
        assertEquals("and nothing is asked", 1, calls.size)
    }

    @Test fun `a guide that has fallen behind shows nothing, the next guide is tried, and the stale one is looked at again later`() {
        world()
        served[india.url] = xmltv(listOf("101" to "Asianet HD"), day("101", t0 - 26 * hour, "Yesterday's serial", "Yesterday's news")).toByteArray()
        served[world.url] = xmltv(listOf("DW.de@English" to "DW"), day("DW.de@English", t0 - hour, "DW News", "Euromaxx", "Arts Unveiled")).toByteArray()
        assertNull("yesterday's programmes are not today's", ask(asianet))
        assertEquals(listOf(india.url, world.url), calls)
        assertEquals("the same download answers for a channel from elsewhere, by its id", "Euromaxx", nowOn(dw))
        assertEquals("Broadcast Atlas", ask(dw)!!.credit)
        assertNull("a channel the list gives no id, and no guide names, has nothing", ask(local))
        assertEquals("and nothing more was downloaded for any of that", 2, calls.size)

        now = t0 + 5 * 60_000
        assertNull(ask(asianet))
        assertEquals("five minutes on, both files are left alone", 2, calls.size)

        served[india.url] = xmltv(listOf("101" to "Asianet HD"), day("101", t0 - hour, "Santhwanam", "Kudumbavilakku")).toByteArray()
        now = t0 + 25 * 60_000
        assertEquals("twenty minutes on, the file is fetched again and has caught up", "Kudumbavilakku", nowOn(asianet))
    }

    @Test fun `what was read is kept on the device, and an unchanged file is not read twice`() {
        val folder = world()
        served[india.url] = gzip(xmltv(listOf("101" to "Asianet HD"), day("101", t0 - hour, "A", "B", "C", "D", "E", "F")))
        etags[india.url] = "\"v1\""
        assertEquals("B", nowOn(asianet))
        assertTrue(File(folder, "in.json").isFile)

        world(folder) // the app is started again
        calls.clear()
        now = t0 + 70 * 60_000
        assertEquals("C", nowOn(asianet))
        assertEquals("an hour later, a restart downloads nothing", emptyList<String>(), calls)

        now = t0 + 3 * hour + 30 * 60_000
        assertEquals("E", nowOn(asianet))
        assertEquals("after three hours the server is asked, and says the file is the same one", listOf(india.url), calls)
        now += 60_000
        assertEquals("E", nowOn(asianet))
        assertEquals(1, calls.size)

        served.remove(india.url)
        now += 4 * hour
        assertNull("the guide has gone, and what is in hand has run out: nothing is shown", ask(asianet))
    }

    @Test fun `a guide that knows what is on but not what follows gives way to one that knows both`() {
        world()
        // Towards midnight a guide that holds one day at a time has nothing after the programme now on.
        served[india.url] = xmltv(listOf("101" to "Asianet HD", "102" to "Manorama News"), day("101", t0 - hour, "Santhwanam", "Last of the day") + day("102", t0 - hour, "Nere Chovve", "Last of the day")).toByteArray()
        served[world.url] = xmltv(listOf("Asianet.in@HD" to "Asianet"), day("Asianet.in@HD", t0, "Last of the day", "Midnight Film")).toByteArray()
        val both = ask(asianet)!!
        assertEquals("Broadcast Atlas", both.credit)
        assertEquals("Midnight Film", Guide.onNow(both.list, now)!!.next!!.title)
        val partial = ask(manorama)!!
        assertEquals("where no other guide knows more, what there is is shown", "India guide", partial.credit)
        assertEquals("Last of the day", Guide.onNow(partial.list, now)!!.now!!.title)
        assertNull(Guide.onNow(partial.list, now)!!.next)
    }

    @Test fun `your own guide comes first and speaks for every channel`() {
        val own = "https://my.test/guide.xml"
        world(own = own)
        served[own] = xmltv(listOf("DW.de@English" to "Deutsche Welle", "x" to "Kerala Vision"), day("DW.de@English", t0 - hour, "Euromaxx", "Arts Unveiled", "DW News") + day("x", t0 - hour, "Local news", "Phone-in", "Film")).toByteArray()
        assertEquals("your own guide", ask(dw)!!.credit)
        assertEquals("Phone-in", nowOn(local))
        assertEquals(listOf(own), calls)
    }

    // ------------------------------------------------------------- in the player

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).run { if (ms > 0) idleFor(Duration.ofMillis(ms)) else idle() }

    @Test fun `the player asks about the channel it settles on, shows it, and follows the clock`() {
        Guide.clock = { now }
        val asked = ArrayList<String>()
        fun programme(from: Long, title: String) = Guide.Programme(from, from + hour, title, "", "", "")
        val lists = mapOf("c2" to listOf(programme(t0 - hour / 2, "News at Noon"), programme(t0 + hour / 2, "Sports Hour")))
        val queue = (1..4).map { channel("c$it", "Channel $it") }
        val s = PlayerSession(context, queue, 0, ranker = { emptyList() }, guideOf = { asked += it.id; lists[it.id]?.let { list -> Guide.Schedule(list, "Test guide") } })
        s.start(); idle(100)
        assertEquals("not asked the instant a channel opens", emptyList<String>(), asked)
        s.zap(1); idle(200); s.zap(1); idle(200); s.zap(-1); idle(2_000)
        assertEquals("flicking past channels asks about none of them, only the one stopped on", listOf("c2"), asked)
        assertEquals("c2", s.channel.id)
        assertEquals("News at Noon" to "Sports Hour", s.onNow()!!.let { it.now!!.title to it.next!!.title })
        assertEquals("Test guide", s.guide!!.credit)

        s.hideBanner(); s.openMenu(Menu.Guide)
        assertEquals(Menu.Guide, s.menu)
        s.closeMenu()

        val tick = s.guideTick
        now = t0 + hour; idle(21_000)
        assertTrue("the clock is followed", s.guideTick > tick)
        assertEquals("Sports Hour", s.onNow()!!.now!!.title)
        assertNull(s.onNow()!!.next)

        now = t0 + 3 * hour; idle(21_000)
        assertNull("when the list runs out and there is no newer one, the lines go", s.guide)
        assertEquals("it was asked once more before giving up", listOf("c2", "c2"), asked)

        s.zap(1); idle(2_000)
        assertNull("a channel no guide knows shows nothing", s.guide)
        assertNotNull(s.channel)
        s.close()
    }

    @Test fun `a guide that answers late brings the name banner back once`() {
        Guide.clock = { now }
        var answer: Guide.Schedule? = null
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val s = PlayerSession(context, listOf(channel("c1", "Channel 1"), channel("c2", "Channel 2")), 0, ranker = { it.streams }, guideOf = { gate.await(); answer })
        // Played on a TV that never reports back, so the channel simply stays "starting" while the guide is awaited.
        val tv = object : RemoteScreen {
            override val name = "Living room TV"
            override fun play(channel: Channel, stream: Stream, mime: String?, onState: (RemoteState) -> Unit) {}
            override fun setPaused(paused: Boolean) {}
            override fun setMuted(muted: Boolean) {}
            override fun stop() {}
        }
        s.start(); s.playOn(tv); idle(1_000)
        s.hideBanner()
        assertFalse(s.bannerVisible)
        answer = Guide.Schedule(listOf(Guide.Programme(t0 - hour, t0 + hour, "Late Show", "", "", "")), "Test guide")
        gate.complete(Unit); idle(50)
        assertEquals("Late Show", s.onNow()!!.now!!.title)
        assertTrue("the banner returns with the programme on it", s.bannerVisible)
        s.close()
    }
}
