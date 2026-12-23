package com.airwave.iptv

import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Taste
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.CatalogCache
import com.airwave.iptv.data.Extras
import com.airwave.iptv.data.LinkProbe
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.M3uParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class CatalogTest {
    private val channels by lazy { TestData.fixtureChannels() }
    private fun named(name: String) = channels.single { it.name == name }

    @Test fun `names lose their quality and status suffixes`() {
        assertEquals("Asianet HD", M3uParser.cleanName("Asianet HD (1080p) [Geo-blocked]"))
        assertEquals("UTV HD 24x7", M3uParser.cleanName("UTV HD 24x7 (1080i)"))
        assertEquals("Kairali TV", M3uParser.cleanName("Kairali TV [Not 24/7]"))
        assertEquals("Channel (Kerala)", M3uParser.cleanName("Channel (Kerala) (720p)"))
        assertEquals("Local, Access \"Channel\"", named("Local, Access \"Channel\"").name)
    }

    @Test fun `country language and category come through`() {
        val asianet = named("Asianet Movies")
        assertEquals("IN", asianet.country)
        assertEquals(listOf("Movies"), asianet.categories)
        assertEquals(listOf("Malayalam"), asianet.languages)
        assertTrue(asianet.geoBlocked)
        assertTrue(named("Raj Musix Malayalam").partTime)
        assertEquals("GB", named("BBC News").country)
        assertEquals(listOf("Entertainment", "General"), named("Sun TV").categories)
        assertEquals("India", CatalogBuilder.countryName("IN"))
        assertEquals("Odia", CatalogBuilder.languageName("Oriya (macrolanguage)"))
        assertEquals("Punjabi", CatalogBuilder.languageName("Panjabi"))
        assertEquals("Malayalam", CatalogBuilder.languageName("Malayalam"))
        assertEquals("\uD83C\uDDEE\uD83C\uDDF3", CatalogBuilder.flag("IN"))
    }

    @Test fun `backup streams follow the list's own choice and stay with the same feed`() {
        val urls = named("Asianet Movies").streams.map { it.url }
        assertEquals(
            listOf(
                "https://streams.example.org/asianet-movies/index.m3u8",
                "https://backup.example.org/asianet-movies/a.m3u8",
                "https://backup.example.org/asianet-movies/b.m3u8",
            ),
            urls,
        )
        assertEquals("Backup/1.0", named("Asianet Movies").streams[1].userAgent)
        assertEquals("https://backup.example.org/", named("Asianet Movies").streams[2].referrer)
    }

    @Test fun `headers a host insists on are kept`() {
        val bbc = named("BBC News").streams.single()
        assertEquals("Mozilla/5.0 Test", bbc.userAgent)
        assertEquals("https://player.example.org/", bbc.referrer)
        assertNull(named("9XM").streams.single().userAgent)
    }

    @Test fun `nothing in the downloads is left out`() {
        val village = named("Village Cable") // a stream no channel claims
        assertEquals(2, village.streams.size)
        assertEquals("t:village cable", village.id)
        val only = named("Only In Streams") // a channel the playlist skips but the stream file carries
        assertEquals("OnlyStreams.az@SD", only.id); assertEquals("AZ", only.country); assertEquals(2, only.streams.size)
        assertTrue(named("Night Owl").adult)
    }

    @Test fun `adult channels sit apart in their own category`() {
        val night = named("Night Owl")
        val catalog = CatalogBuilder.organize(channels, 0)
        assertEquals(listOf(night), catalog.adult)
        assertTrue("not in the main list, so not in All channels or search", catalog.channels.none { it.adult })
        assertTrue(catalog.search("night").isEmpty())
        assertTrue((catalog.home + catalog.languages + catalog.countries).flatMap { it.channels }.none { it.adult })
        val last = catalog.categories.last()
        assertEquals(CatalogBuilder.ADULT_KEY, last.key); assertEquals("Adult (18+)", last.title); assertTrue(last.adult)
        assertEquals(listOf("Night Owl"), last.channels.map { it.name })
        assertTrue(catalog.categories.dropLast(1).none { it.adult || it.channels.any { c -> c.adult } })
        assertNotNull("still found by id, for a link straight to it", catalog.channel(night.id))

        // a channel iptv-org marks as adult by id goes there too, whatever category it carried
        val marked = CatalogBuilder.organize(CatalogBuilder.applyExtras(channels, Extras(emptyList(), emptySet(), adult = setOf("9XM.in"))), 0)
        assertEquals(listOf("9XM", "Night Owl"), marked.adult.map { it.name })
        assertTrue(marked.group("cat:Music")!!.channels.none { it.name == "9XM" })
        assertTrue(Extras.parse("""{"adult":["9XM.in"," "]}""").adult == setOf("9XM.in"))

        // hiding the category in Settings removes it altogether
        val hidden = CatalogBuilder.organize(channels, 0, Taste(hiddenCategories = setOf(Channel.ADULT)))
        assertTrue(hidden.adult.isEmpty() && hidden.categories.none { it.adult })
    }

    @Test fun `home follows the chosen language and country`() {
        val hindi = CatalogBuilder.organize(channels, 0, Taste(language = "Hindi", country = "IN"))
        assertEquals("Hindi", hindi.home[0].title); assertEquals("home:lang", hindi.home[0].key)
        assertEquals(listOf("9XM"), hindi.home[0].channels.map { it.name })
        assertEquals("Hindi news", hindi.home[1].title)
        assertEquals("Hindi", hindi.languages.first().title)
        assertEquals("Hindi speakers first in mixed lists", "Aaj Tak", hindi.group("cat:News")!!.channels.first().name)

        val britain = CatalogBuilder.organize(channels, 0, Taste(language = null, country = "GB"))
        assertEquals("from United Kingdom", britain.home.first().section)
        assertEquals("United Kingdom", britain.countries.first().title)
        assertTrue("Indian channels are now part of the world", britain.home.filter { it.section == CatalogBuilder.SECTION_WORLD }.flatMap { it.channels }.any { it.country == "IN" })

        val nowhere = CatalogBuilder.organize(channels, 0, Taste(language = null, country = null))
        assertTrue(nowhere.home.all { it.section == null } && nowhere.home.first().key.startsWith("home:cat:"))
        assertEquals("every channel is still on Home", nowhere.channels.toSet(), nowhere.home.flatMap { it.channels }.toSet())
    }

    @Test fun `hidden channels and categories are left out everywhere`() {
        val asianet = named("Asianet Movies")
        val catalog = CatalogBuilder.organize(channels, 0, Taste(hiddenChannels = setOf(asianet.id), hiddenCategories = setOf("News", Taste.NO_CATEGORY)))
        assertTrue(catalog.channels.none { it.id == asianet.id })
        assertNull(catalog.channel(asianet.id))
        assertNull(catalog.group("cat:News"))
        assertTrue(catalog.home.none { it.title.contains("news", ignoreCase = true) })
        assertTrue("a channel filed only under a hidden category goes", catalog.channels.none { it.name == "Aaj Tak" || it.name == "Village Cable" })
        assertTrue("one with another category stays", CatalogBuilder.organize(channels, 0, Taste(hiddenCategories = setOf("General"))).channels.any { it.name == "Sun TV" })
        assertEquals(listOf("Movies", "Music", "Entertainment", "Classic", "News", "General"), CatalogBuilder.categoriesIn(channels))
    }

    @Test fun `home opens on Malayalam entertainment then India then the world`() {
        val catalog = CatalogBuilder.organize(channels, 0)
        val home = catalog.home
        assertEquals("Malayalam", home[0].title)
        assertEquals(listOf("Asianet Movies", "Mazhavil Manorama HD", "Raj Musix Malayalam"), home[0].channels.map { it.name })
        assertEquals("Malayalam news", home[1].title)
        val firstIndia = home.indexOfFirst { it.section == "from India" }
        val firstWorld = home.indexOfFirst { it.section == CatalogBuilder.SECTION_WORLD }
        assertTrue(firstIndia in 1 until firstWorld)
        assertTrue(home.filter { it.section == CatalogBuilder.SECTION_WORLD }.flatMap { it.channels }.none { it.country == "IN" })
        assertEquals(home.map { it.key }.distinct(), home.map { it.key })
    }

    @Test fun `browse lists everything with India first`() {
        val catalog = CatalogBuilder.organize(channels, 0)
        assertEquals(channels.size, catalog.channels.size + catalog.adult.size)
        assertEquals("Malayalam", catalog.languages.first().title)
        assertEquals("India", catalog.countries.first().title)
        val news = catalog.group("cat:News")!!.channels.map { it.name }
        assertEquals(listOf("Manorama News", "Aaj Tak", "BBC News", "TV5Monde Info"), news)
        assertNotNull(catalog.group("all"))
        assertEquals("Asianet Movies", catalog.search("asia").first().name)
        assertTrue(catalog.search("   ").isEmpty())
    }

    @Test fun `saved list reads back identically`() {
        val file = File.createTempFile("catalog", ".bin")
        CatalogCache.write(file, channels, 1234L)
        val (back, at) = CatalogCache.read(file)!!
        assertEquals(1234L, at)
        assertEquals(channels.map { it.id }, back.map { it.id })
        for ((a, b) in channels.zip(back)) {
            assertEquals(a.name, b.name); assertEquals(a.logo, b.logo); assertEquals(a.country, b.country)
            assertEquals(a.categories, b.categories); assertEquals(a.languages, b.languages)
            assertEquals(a.geoBlocked, b.geoBlocked); assertEquals(a.partTime, b.partTime)
            assertEquals(a.streams.map { Triple(it.url, it.userAgent, it.referrer) }, b.streams.map { Triple(it.url, it.userAgent, it.referrer) })
        }
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertNull(CatalogCache.read(file))
        assertFalse(File(file.path + ".tmp").exists())
    }

    @Test fun `extras add links and a YouTube button hide channels and add new ones`() {
        val extras = Extras.parse(
            """{"channels":[
                 {"id":"AsianetMovies.in","youtube":"https://www.youtube.com/channel/abc/live","streams":["https://official.example.org/hd.m3u8",{"url":"https://official.example.org/b.m3u8","referrer":"https://official.example.org/"}]},
                 {"name":"My Camera","streams":["https://home.example.org/cam.m3u8"],"categories":["Outdoor"],"languages":["Malayalam"],"country":"in"},
                 {"name":"Nothing to play"}
               ],"hidden":["AajTak.in","BBCNews.uk@SD"]}"""
        )
        val out = CatalogBuilder.applyExtras(channels, extras)
        val asianet = out.single { it.name == "Asianet Movies" }
        assertEquals("https://www.youtube.com/channel/abc/live", asianet.youtube)
        assertEquals("your own links are tried first", "https://official.example.org/hd.m3u8", asianet.streams[0].url)
        assertEquals("https://official.example.org/", asianet.streams[1].referrer)
        assertEquals(5, asianet.streams.size)
        assertEquals("AsianetMovies.in@SD", asianet.id)
        assertTrue(out.none { it.name == "Aaj Tak" || it.name == "BBC News" })
        val cam = out.single { it.name == "My Camera" }
        assertEquals("IN", cam.country); assertEquals(listOf("Malayalam"), cam.languages)
        assertTrue(out.none { it.name == "Nothing to play" })
        assertEquals(channels.size - 2 + 1, out.size)
        assertTrue(CatalogBuilder.organize(out, 0).home.first().channels.any { it.name == "My Camera" })
        assertEquals(channels, CatalogBuilder.applyExtras(channels, Extras.NONE))
    }

    @Test fun `the built-in extras file is valid and a broken one is ignored`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val bundled = Extras.load(context, null)
        assertEquals(setOf("ReporterTV.in", "24News.in"), bundled.channels.mapNotNull { it.id }.toSet())
        assertTrue(bundled.channels.all { it.youtube!!.startsWith("https://www.youtube.com/channel/") })
        val broken = File.createTempFile("extras", ".json").apply { writeText("{ not json") }
        assertEquals("falls back to the built-in copy", 2, Extras.load(context, broken).channels.size)
        TestData.realChannels()?.let { real ->
            val amended = CatalogBuilder.applyExtras(real, bundled).filter { it.youtube != null }.map { it.name }
            println("REAL youtube buttons on: $amended")
            assertTrue(amended.any { it.startsWith("Reporter") } && amended.any { it.startsWith("24") })
        }
    }

    @Test fun `links are ordered sharpest first with dead ones last`() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\na.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080,CODECS=\"avc1\"\nb.m3u8\n"
        assertEquals(1080, LinkProbe.scoreOf(master))
        assertEquals(LinkProbe.UNKNOWN, LinkProbe.scoreOf("#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n"))
        assertEquals(720, LinkProbe.scoreOf("<?xml version=\"1.0\"?><MPD><Representation width=\"1280\" height=\"720\"/><Representation height=\"480\"/></MPD>"))
        assertEquals(LinkProbe.DEAD, LinkProbe.scoreOf("<!DOCTYPE html><html><body>Stream offline</body></html>"))
        assertEquals(LinkProbe.UNKNOWN, LinkProbe.scoreOf("\u0047\u0040binary"))
        val links = listOf("dead", "sd", "plain", "hd", "slow", "hd2").map { Stream("https://example.org/$it") }
        val ordered = LinkProbe.order(links, listOf(LinkProbe.DEAD, 396, LinkProbe.UNKNOWN, 1080, LinkProbe.SLOW, 1080))
        assertEquals(listOf("hd", "hd2", "plain", "sd", "slow", "dead"), ordered.map { it.url.substringAfterLast('/') })
    }

    /** Runs only when a real download is supplied with -Piptv.data=...; prints what the app would show. */
    @Test fun `real list builds a sensible catalogue`() {
        val real = TestData.realChannels()
        assumeNotNull(real)
        val t0 = System.nanoTime()
        val catalog = CatalogBuilder.organize(real!!, 0)
        println("REAL channels=${catalog.channels.size} organizeMs=${(System.nanoTime() - t0) / 1_000_000}")
        println("REAL with backups=${real.count { it.streams.size > 1 }} unmatched=${real.count { it.id.startsWith("t:") }}")
        for (row in catalog.home) println("REAL row ${row.title} ${row.section.orEmpty()} : ${row.channels.size}  e.g. ${row.channels.take(6).joinToString { it.name }}")
        println("REAL languages=${catalog.languages.take(14).joinToString { "${it.title} ${it.channels.size}" }}")
        println("REAL countries=${catalog.countries.take(6).joinToString { "${it.badge} ${it.title} ${it.channels.size}" }} (${catalog.countries.size})")
        println("REAL categories=${catalog.categories.joinToString { "${it.title} ${it.channels.size}" }}")
        assertTrue(catalog.channels.size > 5000)
        assertEquals("Malayalam", catalog.home[0].title)
        assertTrue(catalog.home[0].channels.size > 20)
        assertEquals(catalog.channels.size, catalog.channels.map { it.id }.toSet().size)
        assertTrue(catalog.channels.all { it.streams.isNotEmpty() && it.name.isNotBlank() })
        val file = File.createTempFile("catalog", ".bin")
        CatalogCache.write(file, real, 1L)
        val t1 = System.nanoTime()
        assertEquals(real.size, CatalogCache.read(file)!!.first.size)
        println("REAL cache bytes=${file.length()} readMs=${(System.nanoTime() - t1) / 1_000_000}")
    }
}
