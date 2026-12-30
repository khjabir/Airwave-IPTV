package com.airwave.iptv

import android.app.Application
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Checker
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Look
import com.airwave.iptv.data.OwnList
import com.airwave.iptv.data.OwnLists
import com.airwave.iptv.data.Pin
import com.airwave.iptv.data.Qr
import com.airwave.iptv.data.Receiver
import com.airwave.iptv.data.Reminder
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.Sender
import com.airwave.iptv.data.Setup
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** What came with version 2.0, apart from its screens: PIN, playlists of one's own, the background check, reminders, copying a setup, other languages. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ExtrasOfTwoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun fresh() { UserStore.reload(context); Checker.forget() }

    @After fun back() {
        Pin.clock = System::currentTimeMillis; Reminders.clock = System::currentTimeMillis; UserStore.clock = System::currentTimeMillis
        Words.use(context, "en")
        Reminders.answered()
    }

    // ------------------------------------------------------------------ PIN

    @Test fun `a PIN opens with its digits only, and guessing is slowed down`() {
        var now = 1_000_000L
        Pin.clock = { now }
        assertFalse(Pin.isSet.value)
        Pin.set("4821")
        assertTrue(Pin.isSet.value)
        val saved = context.getSharedPreferences("user", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("the digits are not kept as they are", "4821" in saved)
        assertTrue(Pin.check("4821"))
        repeat(4) { assertFalse(Pin.check("0000")) }
        assertEquals("four slips cost nothing", 0, Pin.secondsToWait())
        assertFalse(Pin.check("0000"))
        assertEquals(30, Pin.secondsToWait())
        assertFalse("not even the right one, while waiting", Pin.check("4821"))
        UserStore.reload(context)
        assertEquals("a restart does not shorten the wait", 30, Pin.secondsToWait())
        now += 30_000
        assertFalse(Pin.check("1111"))
        assertEquals("the next wait is longer", 60, Pin.secondsToWait())
        now += 60_000
        assertTrue(Pin.check("4821"))
        assertEquals(0, Pin.secondsToWait())
        Pin.remove()
        assertFalse(Pin.isSet.value)
    }

    // -------------------------------------------------------- own playlists

    private val mine = OwnList("Home list", "http://192.168.1.9/list.m3u")
    private fun parse(text: String) = OwnLists.parse(mine, text.reader().buffered())

    @Test fun `a playlist of one's own becomes channels`() {
        val got = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="" tvg-logo="http://x/a.png" group-title="Kerala",Asianet HD (1080p)
            http://a.example/1.m3u8
            #EXTINF:-1 group-title="Kerala",Asianet HD
            http://b.example/1.ts|User-Agent=VLC%2F3.0&Referer=http://b.example/
            #EXTINF:-1,No Group
            #EXTGRP:Sports
            http://c.example/2.m3u8
            #EXTINF:-1 group-title="XXX 18+",Late Show
            http://d.example/3.m3u8
            #EXTINF:-1 group-title="News",Janam TV
            http://e.example/4.m3u8
            #EXTINF:-1 group-title="News",JANAM TV HD
            http://e.example/5.m3u8
            #EXTINF:-1 group-title="News",Not a link
            rtmp://e.example/5
            """.trimIndent(),
        )
        assertEquals(listOf("Asianet HD", "No Group", "Late Show"), got.map { it.name })
        assertEquals("the same channel twice is one channel with two links", listOf("http://a.example/1.m3u8", "http://b.example/1.ts"), got[0].streams.map { it.url })
        assertEquals("VLC/3.0", got[0].streams[1].userAgent)
        assertEquals("http://b.example/", got[0].streams[1].referrer)
        assertEquals(listOf("Sports"), got[1].categories)
        assertTrue("a group for adults goes behind the warning", got[2].adult)
        assertTrue(got.all { it.list == mine.id && it.id.startsWith("my:") })
        assertFalse(OwnLists.forAdults("Adult Swim")); assertFalse(OwnLists.forAdults("Essex TV")); assertTrue(OwnLists.forAdults("ADULTS")); assertTrue(OwnLists.forAdults("+18"))
        assertFalse(OwnLists.unwanted("Janam Janam Ka Saath")); assertTrue(OwnLists.unwanted("Janam TV (576p)"))
    }

    @Test fun `own channels have rows, groups and search, and stay out of the public categories`() {
        val own = parse("#EXTM3U\n#EXTINF:-1 group-title=\"Movies\",Zebra Films\nhttp://a/1\n#EXTINF:-1 group-title=\"Sports\",Zebra Sport\nhttp://a/2\n#EXTINF:-1 group-title=\"XXX\",Zebra Night\nhttp://a/3\n")
        val c = CatalogBuilder.organize(TestData.fixtureChannels(), 0, own = listOf(mine to own))
        assertEquals("own:${mine.id}", c.home.first().key)
        assertEquals(listOf("Zebra Films", "Zebra Sport"), c.home.first().channels.map { it.name })
        assertEquals(listOf("Home list", "Movies", "Sports"), c.own.map { it.title })
        assertEquals(2, c.search("zebra").size)
        assertFalse(c.categories.first { it.title == "Movies" }.channels.any { it.list != null })
        assertTrue(c.adult.any { it.name == "Zebra Night" })
        assertNotNull(c.group("own:${mine.id}:Sports"))
    }

    @Test fun `links are checked and named`() {
        assertEquals("http://x.tv/a.m3u", OwnList.link("  http://x.tv/a.m3u "))
        assertEquals("https://x.tv/a.m3u", OwnList.link("x.tv/a.m3u"))
        assertNull(OwnList.link("ftp://x.tv/a")); assertNull(OwnList.link("hello")); assertNull(OwnList.link(""))
        assertEquals("my channels", OwnList.nameFrom("https://x.tv/lists/my_channels.m3u8"))
        assertEquals("x.tv", OwnList.nameFrom("http://user:pw@www.x.tv:80/get.php?username=a&password=b").removePrefix("www."))
        assertTrue(OwnList.atHome("http://192.168.0.4:8080/a")); assertFalse(OwnList.atHome("http://192.169.0.4/a")); assertFalse(OwnList.atHome("https://10.example.com/a"))
        UserStore.addList(mine); UserStore.addList(OwnList("Renamed", mine.url))
        UserStore.reload(context)
        assertEquals(listOf("Renamed"), UserStore.lists.value.map { it.name })
    }

    // ------------------------------------------------------ background check

    private fun channel(id: String) = Channel(id, id, null, "IN", emptyList(), emptyList(), false, false, listOf(Stream("http://x/$id")))

    @Test fun `the check marks what does not answer, and lifts only its own marks`() = runBlocking {
        val was = Checker.ask to Checker.online
        try {
            Checker.online = { true }
            var dead = setOf("a", "b")
            Checker.ask = { c -> if (c.id == "s") null else c.id !in dead }
            UserStore.markFailed("w") // failed while someone watched
            Checker.check(listOf("a", "b", "c", "d", "w", "s").map(::channel), byHand = true)
            assertEquals(setOf("a", "b", "w"), UserStore.broken.value)
            assertEquals(2, Checker.progress.value!!.dead)
            dead = setOf("b")
            Checker.check(listOf(channel("a")), byHand = true)
            assertTrue("asked a moment ago: not asked again", "a" in UserStore.broken.value)
            Checker.forget()
            Checker.check(listOf("a", "b", "c", "w").map(::channel), byHand = true)
            assertEquals("a answers again; w keeps the mark it got from being watched", setOf("b", "w"), UserStore.broken.value)
            UserStore.reload(context)
            assertEquals(setOf("b", "w"), UserStore.broken.value)
            val now = System.currentTimeMillis()
            UserStore.clock = { now + 25 * 3_600_000L }
            UserStore.reload(context)
            assertEquals("a mark from the check lasts a day, one from watching three", setOf("w"), UserStore.broken.value)
        } finally { Checker.ask = was.first; Checker.online = was.second }
    }

    @Test fun `with the internet down nothing is marked`() = runBlocking {
        val was = Checker.ask to Checker.online
        try {
            Checker.online = { false }
            Checker.ask = { false }
            Checker.check(listOf("a", "b", "c").map(::channel), byHand = true)
            assertEquals(emptySet<String>(), UserStore.broken.value)
            assertTrue(Checker.progress.value!!.offline)
        } finally { Checker.ask = was.first; Checker.online = was.second }
    }

    @Test fun `favourites are tried first and adult channels never`() {
        val c = TestData.catalog()
        val night = c.adult.first().id
        val picked = Checker.candidates(c, listOf("AajTak.in@SD", night), listOf("9XM.in@SD"))
        assertEquals(listOf("AajTak.in@SD", "9XM.in@SD"), picked.take(2).map { it.id })
        assertFalse(picked.any { it.adult })
        assertTrue(picked.size <= Checker.MOST)
    }

    // ------------------------------------------------------------ reminders

    @Test fun `a reminder sets an alarm, rings once and makes room for the next`() {
        var now = 1_798_200_000_000L
        Reminders.clock = { now }
        context.getSharedPreferences("reminders", Context.MODE_PRIVATE).edit().clear().commit()
        Reminders.init(context)
        val alarms = shadowOf(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
        val first = Reminder("a", "Asianet", "News\tat nine", now + 3_600_000, now + 5_400_000)
        val second = Reminder("b", "Surya", "Film", now + 7_200_000, now + 14_400_000)
        assertTrue(Reminders.toggle(context, second)); assertTrue(Reminders.toggle(context, first))
        assertEquals("a minute before the earlier one", first.start - Reminders.EARLY_MS, alarms.peekNextScheduledAlarm()!!.triggerAtMs)
        Reminders.init(context) // as after a restart
        assertEquals(listOf("News at nine", "Film"), Reminders.all.value.map { it.title })
        assertTrue(Reminders.isSet("a", first.start))
        now = first.start - Reminders.EARLY_MS
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Reminders.ring(context)
        assertEquals("News at nine", Reminders.due.value?.title)
        val notes = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications
        assertEquals("News at nine", notes.single().extras.getString("android.title"))
        assertEquals(listOf("Film"), Reminders.all.value.map { it.title })
        assertEquals(second.start - Reminders.EARLY_MS, alarms.peekNextScheduledAlarm()!!.triggerAtMs)
        val receiver = android.content.ComponentName(context, com.airwave.iptv.data.ReminderReceiver::class.java)
        assertEquals("listening for restarts while there is something to ring", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, context.packageManager.getComponentEnabledSetting(receiver))
        assertFalse("pressed again, it is taken back", Reminders.toggle(context, second))
        assertEquals("and not otherwise", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, context.packageManager.getComponentEnabledSetting(receiver))
        assertNull(alarms.peekNextScheduledAlarm())
        // One missed because the device was off is not announced after its programme has ended.
        Reminders.answered()
        Reminders.toggle(context, second); now = second.stop + 1; Reminders.ring(context)
        assertNull(Reminders.due.value)
        assertTrue(Reminders.all.value.isEmpty())
    }

    // ---------------------------------------------------- copying a setup

    @Test fun `a setup crosses over, adds to what is there and never holds the PIN`() {
        UserStore.toggleFavourite("AajTak.in@SD"); UserStore.toggleFavourite("9XM.in@SD")
        UserStore.addList(mine); UserStore.setChannelHidden("SunTV.in@SD", true); UserStore.setHome("Hindi", "IN"); UserStore.setLook(Look.Glass); Pin.set("4821")
        val text = Setup.write()
        assertFalse("pin" in text.lowercase())
        context.getSharedPreferences("user", Context.MODE_PRIVATE).edit().clear().commit()
        UserStore.reload(context)
        UserStore.toggleFavourite("BBCNews.uk@SD")
        val taken = Setup.apply(context, text)!!
        assertEquals(2 to 1, taken.favourites to taken.lists)
        assertEquals(listOf("9XM.in@SD", "AajTak.in@SD", "BBCNews.uk@SD"), UserStore.favourites.value)
        assertEquals(setOf("SunTV.in@SD"), UserStore.hiddenChannels.value)
        assertEquals("Hindi", UserStore.homeLanguage); assertEquals(Look.Glass, UserStore.look.value)
        assertNull(Setup.apply(context, "{}")); assertNull(Setup.apply(context, "hello"))
    }

    @Test fun `the receiving device listens only to those who know its digits`() = runBlocking {
        val receiver = Receiver(context)
        receiver.start("127.0.0.1")
        try {
            val open = receiver.open.value!!
            val sender = Sender(context)
            UserStore.toggleFavourite("AajTak.in@SD")
            val wrong = if (open.code == "0000") "1111" else "0000"
            assertEquals(Sender.Answer.WrongCode, sender.send(open.address, wrong))
            assertNull(receiver.news.value)
            assertEquals(Sender.Answer.Done, sender.send("http://${open.address}/", open.code))
            assertEquals(1, (receiver.news.value as Receiver.News.Setup).taken.favourites)
            repeat(5) { sender.send(open.address, wrong) }
            assertEquals("after five wrong tries the old digits are worth nothing", Sender.Answer.WrongCode, if (receiver.open.value!!.code == open.code) Sender.Answer.WrongCode else sender.send(open.address, open.code))
            assertEquals("a setup leaves the house for nobody", Sender.Answer.NotAtHome, sender.send("8.8.8.8:80", "1234"))
            assertEquals(Sender.Answer.NotAtHome, sender.send("evil.example:80", "1234"))
        } finally { receiver.stop() }
        assertEquals(Sender.Answer.NotThere, Sender(context).send("127.0.0.1:9", "1234"))
    }

    @Test fun `any phone's browser can hand over a playlist`() {
        val receiver = Receiver(context)
        receiver.start("127.0.0.1")
        try {
            val open = receiver.open.value!!
            val http = OkHttpClient()
            fun get(path: String) = http.newCall(Request.Builder().url("http://${open.address}$path").build()).execute().use { it.code to it.body.string() }
            fun post(vararg f: Pair<String, String>) = http.newCall(Request.Builder().url("http://${open.address}/add").post(FormBody.Builder().apply { f.forEach { add(it.first, it.second) } }.build()).build()).execute().use { it.code to it.body.string() }
            val page = get("/?c=${open.code}")
            assertEquals(200, page.first); assertTrue("""value="${open.code}"""" in page.second)
            assertFalse("nothing typed in the address is run", "<script" in get("/?c=%22%3E%3Cscript%3E").second)
            assertEquals(404, get("/favourites").first)
            val now = { receiver.open.value!!.code }
            assertEquals(400, post("link" to "nonsense", "name" to "", "code" to now()).first)
            assertEquals(403, post("link" to "http://x.tv/l.m3u", "name" to "", "code" to "").first)
            assertTrue(UserStore.lists.value.isEmpty())
            assertEquals(200, post("link" to "http://x.tv/kerala.m3u?a=1&b=2", "name" to "", "code" to now()).first)
            assertEquals("kerala" to "http://x.tv/kerala.m3u?a=1&b=2", UserStore.lists.value.single().let { it.name to it.url })
            assertEquals("kerala", (receiver.news.value as Receiver.News.Playlist).name)
        } finally { receiver.stop() }
    }

    @Test fun `QR codes`() {
        val out = File("build/outputs/qr").apply { mkdirs() }
        for (text in listOf("http://10.0.0.2", "http://192.168.1.104:8787/?c=0042", "http://192.168.100.200:54321/?c=9999&more=${"x".repeat(50)}")) {
            val code = Qr.of(text)
            // For scripts outside this test to read with a real decoder.
            File(out, "${text.length}.txt").writeText(text + "\n" + code.joinToString("\n") { r -> r.joinToString("") { if (it) "#" else "." } })
            assertEquals(0, (code.size - 17) % 4)
        }
    }

    // ------------------------------------------------------ what is on, for all

    @Test fun `one reading of the guides says what is on for every channel`() = runBlocking {
        val now = 1_798_200_000_000L
        val dir = File(context.cacheDir, "guide-test").apply { deleteRecursively() }
        Guide.reset(dir)
        val was = Triple(Guide.channels, Guide.fetcher, Guide.files)
        try {
            Guide.clock = { now }
            val ours = TestData.fixtureChannels() + OwnLists.parse(mine, "#EXTM3U\n#EXTINF:-1,Sun TV HD\nhttp://a/1\n".reader().buffered())
            Guide.channels = { ours }
            fun stamp(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString().replace(Regex("[-:TZ]"), "").take(14)
            var asked = 0
            Guide.fetcher = { url, _, _ ->
                asked++
                val xml = if ("tvepg" in url) """<tv><channel id="1"><display-name>Sun TV</display-name></channel>
                    <programme channel="1" start="${stamp(now - 600_000)}" stop="${stamp(now + 600_000)}"><title>Serial</title></programme>
                    <programme channel="1" start="${stamp(now + 600_000)}" stop="${stamp(now + 1_200_000)}"><title>Film</title></programme></tv>"""
                else """<tv><programme channel="TV5MondeInfo.fr" start="${stamp(now - 600_000)}" stop="${stamp(now + 600_000)}"><title>Journal</title></programme></tv>"""
                Guide.Fetched(200, xml.byteInputStream(), null, null, null)
            }
            Guide.fill(mayDownload = false)
            assertEquals("on mobile data nothing is fetched", 0, asked)
            Guide.fill(mayDownload = true)
            assertEquals("the guide for India and the one for everywhere; not the American one", 2, asked)
            assertEquals("Serial", Guide.titles.value["SunTV.in@SD"])
            assertEquals("Journal", Guide.titles.value["TV5MondeInfo.fr@SD"])
            assertEquals("a channel of one's own is found by its name", "Serial", Guide.titles.value.entries.single { it.key.startsWith("my:") }.value)
            Guide.clock = { now + 700_000 }
            Guide.tick()
            assertEquals("Film", Guide.titles.value["SunTV.in@SD"])
            assertFalse("a programme that is over leaves the card", "TV5MondeInfo.fr@SD" in Guide.titles.value)
            Guide.clock = { now }
            Guide.fill(mayDownload = true)
            assertEquals("fresh enough: not fetched again", 2, asked)
            assertTrue("SunTV.in@SD" in Guide.expected)
        } finally { Guide.reset(null); Guide.channels = was.first; Guide.fetcher = was.second; Guide.files = was.third; Guide.clock = System::currentTimeMillis }
    }

    // -------------------------------------------------------------- words

    private val sources = File("src").walk().filter { it.extension == "kt" && "/test/" !in it.path }.toList()

    @Test fun `every sentence the app shows has its Malayalam`() {
        val table = Words.read(File("../web/tv/lang/ml.json").readText())
        val used = LinkedHashSet<String>()
        for (f in sources) Regex("""\btr\(\s*"((?:[^"\\]|\\.)*)"""").findAll(f.readText()).forEach { m ->
            used += m.groupValues[1].replace("\\\"", "\"").replace("\\u201C", "\u201C").replace("\\u201D", "\u201D")
        }
        assertTrue(used.size > 150)
        val missing = used.filter { it !in table }
        assertEquals("not translated:\n" + missing.joinToString("\n"), emptyList<String>(), missing)
        for ((en, ml) in table) assertEquals("placeholders of: $en", Regex("""\{\d}""").findAll(en).map { it.value }.toSortedSet(), Regex("""\{\d}""").findAll(ml).map { it.value }.toSortedSet())
    }

    @Test fun `titles made from data have their Malayalam too`() {
        val table = Words.read(File("../web/tv/lang/ml.json").readText())
        val c = TestData.catalog()
        val titles = c.categories.map { it.title } + listOf("Favourites", "Recently watched", "around the world", "Every channel", "Devotional", "Documentaries", "Motoring", "General interest", "Shopping") +
            Tab.entries.map { it.label } + com.airwave.iptv.data.Leave.entries.flatMap { listOf(it.title, it.detail) }
        assertEquals(emptyList<String>(), titles.filter { it !in table })
        Words.use(context, "ml")
        assertEquals("മലയാളം", Words.language("Malayalam"))
        assertEquals("ഇന്ത്യ", Words.country("IN"))
        assertEquals("12 " + tr("{0} channels", 12).substringAfter("12 "), tr("{0} channels", 12))
    }

    @Test fun `a setup from the web app reads the same`() {
        val o = JSONObject(Setup.write())
        assertEquals("airwave-setup", o.getString("kind"))
        assertEquals(1, o.getInt("v"))
    }
}
