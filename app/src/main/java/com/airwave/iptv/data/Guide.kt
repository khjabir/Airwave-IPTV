package com.airwave.iptv.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * The programme guide: what is on a channel now, what comes next and later.
 *
 * Nobody publishes one free guide for every channel, so this reads the few public ones there are
 * ([FILES]) and shows a programme only when a guide really covers the present moment. A channel no
 * guide knows shows nothing, and so does one whose guide has fallen behind.
 *
 * The rules here (how names are compared, how a guide file is read, what counts as "on now") are
 * the same ones the web app uses in web/tv/guide.js. One shared set of examples,
 * app/src/test/resources/fixture/guide.json, holds both to the same answers.
 */
object Guide {
    const val BEHIND_MS = 60 * 60 * 1000L       // programmes that ended within the last hour are kept, so a late look still knows what is on
    const val AHEAD_MS = 24 * 60 * 60 * 1000L   // and nothing further ahead than a day
    const val FRESH_MS = 3 * 60 * 60 * 1000L    // a guide file is asked for again after this long
    const val RECHECK_MS = 20 * 60 * 1000L      // or this soon, when it has nothing for a channel it should know
    const val SOON_MS = 2 * 60 * 60 * 1000L     // with nothing on now, "next" is only worth showing if it starts this soon
    const val LATER = 6                         // how many programmes after "next" the guide page lists
    const val DESC_MAX = 600
    private const val MAX_CHARS = 400_000_000L  // no guide is this long: one that seems to be is not read to the end

    class Programme(val start: Long, val stop: Long, val title: String, val sub: String, val desc: String, val category: String) {
        override fun equals(other: Any?) = other is Programme && start == other.start && stop == other.stop && title == other.title && sub == other.sub && desc == other.desc && category == other.category
        override fun hashCode() = (start * 31 + stop).toInt() * 31 + title.hashCode()
        override fun toString() = "$start-$stop $title"
    }

    /** A channel's programmes in order, and whose guide they are from. */
    class Schedule(val list: List<Programme>, val credit: String)

    class OnNow(val now: Programme?, val next: Programme?, val later: List<Programme>)

    /**
     * A guide file in XMLTV, the format TV guides are exchanged in.
     * [country]: the only channels it is asked about, or null for all of them.
     * [names]: channels are found by name as well as by id. For a guide whose ids are its own.
     */
    class Source(val key: String, val url: String, val country: String?, val names: Boolean, val credit: String)

    /** Tried in this order, for the channels of each one's country, until one knows what is on. */
    val FILES = listOf(
        Source("in", "https://raw.githubusercontent.com/mitthu786/tvepg/main/epg.xml.gz", "IN", names = true, credit = "TechieSneh's guide for India"),
        Source("atlas", "https://broadcastatlas.com/guide.xml.gz", null, names = false, credit = "Broadcast Atlas"),
        Source("us", "https://epg.kanya.io/us/guide.xml.gz", "US", names = false, credit = "epg.kanya.io"),
    )

    // ------------------------------------------------------------------ names

    private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*\]""")
    private val NOT_PLAIN = Regex("[^a-zA-Z0-9]+")
    private val DROPPED = setOf("hd", "sd", "fhd", "uhd", "4k", "tv", "channel")
    private fun words(name: String): List<String> =
        NOT_PLAIN.replace(BRACKETS.replace(name, " ").replace("&", " and "), " ").lowercase(Locale.ROOT).split(' ').filter { it.isNotEmpty() }

    /** A name as written, less its punctuation and case: "Kairali WE TV" and "kairali we tv (576p)" are the same channel. */
    fun strictKey(name: String) = words(name).joinToString("")

    /** The same, also deaf to "HD", "TV" and the like: "Asianet Movies HD" is "Asianet Movies". */
    fun looseKey(name: String) = words(name).filter { it !in DROPPED }.joinToString("")

    private fun baseOf(id: String): String { val at = id.indexOf('@'); return if (at < 0) id else id.substring(0, at) }

    // ------------------------------------------------------------------ times

    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Long? {
        if (y < 1970 || mo !in 1..12 || d !in 1..31 || h > 23 || mi > 59 || s > 59) return null
        // Days since 1970, counted from March so the leap day falls at the end of the year.
        val yy = if (mo <= 2) y - 1 else y
        val era = yy / 400
        val yoe = yy - era * 400
        val doy = (153 * (if (mo > 2) mo - 3 else mo + 9) + 2) / 5 + d - 1
        val days = era * 146_097L + (yoe * 365 + yoe / 4 - yoe / 100 + doy) - 719_468L
        return ((days * 24 + h) * 60 + mi) * 60_000L + s * 1000L
    }

    private fun offsetMs(sign: String, h: String, m: String) = (if (sign == "-") -1 else 1) * (h.toInt() * 60 + m.toInt()) * 60_000L

    private val XMLTV_TIME = Regex("""^ *(\d{4})(\d{2})(\d{2})(\d{2})?(\d{2})?(\d{2})? *(?:([+-])(\d{2}):?(\d{2}))?""")

    /** "20261225183000 +0530" as milliseconds since 1970, or null. A time without a zone is taken as UTC. */
    fun timeOf(text: String?): Long? {
        val g = XMLTV_TIME.find(text ?: "")?.groupValues ?: return null
        val t = utc(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, g[6].toIntOrNull() ?: 0) ?: return null
        return if (g[7].isNotEmpty()) t - offsetMs(g[7], g[8], g[9]) else t
    }

    private val ISO_TIME = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(?:Z|([+-])(\d{2}):?(\d{2}))?$""")

    /** "2026-12-25T17:30:00.000Z" as milliseconds since 1970, or null. */
    fun isoTime(text: String?): Long? {
        val g = ISO_TIME.find(text ?: "")?.groupValues ?: return null
        val t = utc(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toIntOrNull() ?: 0) ?: return null
        return if (g[7].isNotEmpty()) t - offsetMs(g[7], g[8], g[9]) else t
    }

    // ------------------------------------------------------------------- text

    private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|amp|lt|gt|quot|apos|nbsp);")
    private val TAG = Regex("<[^>]*>")
    private val SPACES = Regex("[ \t\r\n]+")
    private fun entity(e: String): String = when (e) {
        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
        else -> {
            val n = if (e[1] == 'x') e.substring(2).toInt(16) else e.substring(1).toInt()
            if (n in 1..0x10ffff && (n < 0xd800 || n > 0xdfff)) String(Character.toChars(n)) else ""
        }
    }

    private fun plain(text: String): String {
        val s = if (text.contains('<')) TAG.replace(text, " ") else text
        return if (s.contains('&')) ENTITY.replace(s) { entity(it.groupValues[1]) } else s
    }

    /** What a piece of XML says once its wrapping, stray tags and entities are gone. */
    fun textOf(raw: String?): String {
        val s = raw ?: ""
        val out = StringBuilder()
        var i = 0
        while (true) {
            val open = s.indexOf("<![CDATA[", i)
            if (open < 0) { out.append(plain(s.substring(i))); break }
            out.append(plain(s.substring(i, open)))
            val close = s.indexOf("]]>", open + 9)
            if (close < 0) { out.append(s, open + 9, s.length); break }
            out.append(s, open + 9, close) // taken as written: that is what the wrapping is for
            i = close + 3
        }
        return SPACES.replace(out, " ").removePrefix(" ").removeSuffix(" ")
    }

    private fun clip(text: String): String {
        if (text.length <= DESC_MAX) return text
        var end = DESC_MAX
        if (text[end - 1].isHighSurrogate()) end-- // never half of a pair
        return text.substring(0, end).removeSuffix(" ") + "…"
    }

    // ------------------------------------------------------------ reading XML

    private val ATTRS = listOf("id", "start", "stop", "channel").associateWith { Regex("""\s$it\s*=\s*(?:"([^"]*)"|'([^']*)')""") }
    private fun attr(tag: String, name: String): String {
        val m = ATTRS.getValue(name).find(tag) ?: return ""
        return textOf(m.groups[1]?.value ?: m.groups[2]?.value)
    }

    private fun endsName(c: Char?) = c == ' ' || c == '>' || c == '/' || c == '\t' || c == '\n' || c == '\r'

    /** The text of the first <name> inside an element, or "". */
    fun child(el: String, name: String, from: Int = 0): String {
        val open = "<$name"
        var i = el.indexOf(open, from)
        while (i >= 0 && !endsName(el.getOrNull(i + open.length))) i = el.indexOf(open, i + 1)
        if (i < 0) return ""
        val gt = el.indexOf('>', i)
        if (gt < 0 || el[gt - 1] == '/') return ""
        val end = el.indexOf("</$name", gt)
        return if (end < 0) "" else textOf(el.substring(gt + 1, end))
    }

    private const val TOO_LONG = 2_000_000 // an element that never closes is skipped rather than collected for ever
    private const val TAIL = 16

    /**
     * Finds the <channel> and <programme> elements in XMLTV text handed over piece by piece. It is a
     * lenient reader, not an XML parser: guides in the wild are often not quite well-formed, and all
     * that is wanted from them is these two elements.
     */
    class Scanner(
        private val onChannel: (id: String, names: List<String>) -> Unit,
        /** The times are given as XMLTV writes them. */
        private val onProgramme: (channel: String, start: String, stop: String, element: String) -> Unit,
    ) {
        private val buf = StringBuilder()

        fun push(text: CharSequence) { if (text.isNotEmpty()) { buf.append(text); drain(false) } }
        fun push(chars: CharArray, count: Int) { if (count > 0) { buf.append(chars, 0, count); drain(false) } }
        fun end() { drain(true); buf.setLength(0) }

        private fun drain(last: Boolean) {
            var at = 0
            var keep = -1
            var c = buf.indexOf("<channel", 0)
            var p = buf.indexOf("<programme", 0)
            while (true) {
                val isChannel = c >= 0 && (p < 0 || c < p)
                val pick = if (isChannel) c else p
                if (pick < 0) break
                val name = if (isChannel) "channel" else "programme"
                val after = pick + 1 + name.length
                if (after >= buf.length) { keep = pick; break }
                var end = -1
                if (!endsName(buf[after])) end = after // "<channels>": not ours
                else {
                    val gt = buf.indexOf(">", after)
                    if (gt >= 0 && buf[gt - 1] == '/') { end = gt + 1; element(isChannel, buf.substring(pick, end)) }
                    else if (gt >= 0) {
                        val close = buf.indexOf("</$name>", gt)
                        if (close >= 0) { end = close + name.length + 3; element(isChannel, buf.substring(pick, end)) }
                    }
                    if (end < 0) {
                        if (buf.length - pick > TOO_LONG) end = after else { keep = pick; break }
                    }
                }
                at = end
                if (isChannel) { c = buf.indexOf("<channel", at); if (p in 0 until at) p = buf.indexOf("<programme", at) }
                else { p = buf.indexOf("<programme", at); if (c in 0 until at) c = buf.indexOf("<channel", at) }
            }
            if (last) return
            // What is left is either an element still arriving, or nothing but a tail that might be the start of a tag name.
            buf.delete(0, if (keep >= 0) keep else maxOf(at, buf.length - TAIL))
        }

        private fun element(isChannel: Boolean, el: String) {
            val tag = el.substring(0, el.indexOf('>') + 1)
            if (!isChannel) { onProgramme(attr(tag, "channel"), attr(tag, "start"), attr(tag, "stop"), el); return }
            val names = ArrayList<String>(1)
            val open = "<display-name"
            var i = el.indexOf(open)
            while (i >= 0) {
                val name = child(el, "display-name", i)
                if (name.isNotEmpty()) names += name
                i = el.indexOf(open, i + 1)
            }
            onChannel(attr(tag, "id"), names)
        }
    }

    /**
     * Pairs a guide's channels with ours and keeps the programmes worth keeping.
     * [ours]: (id, name) of only the channels this guide may speak for. A guide channel is ours when
     * its id is ours (case aside), failing that when its id less the feed is, and failing that,
     * where the guide is one read by name, when its name is, as written or loosely.
     */
    class Reading(private val ours: List<Pair<String, String>>, private val byName: Boolean, private val now: Long) {
        private val byId = HashMap<String, MutableList<String>>()
        private val byBase = HashMap<String, MutableList<String>>()
        private val byStrict = HashMap<String, MutableList<String>>()
        private val byLoose = HashMap<String, MutableList<String>>()
        private val declared = HashSet<String>()
        /** Guide id -> programmes kept (null: not ours), once the channels have all been seen. */
        private var wanted: HashMap<String, MutableList<Programme>?>? = null
        /** Our id -> the guide ids that may stand for it. */
        private val choices = LinkedHashMap<String, List<String>>()
        private val ourIds = HashMap<String, MutableList<String>>()
        /** The same show, category and summary come back all day: one copy of each is enough. */
        private val said = HashMap<String, String>()
        private fun once(text: String): String = if (text.isEmpty()) "" else said.getOrPut(text) { text }

        private fun add(map: HashMap<String, MutableList<String>>, key: String, value: String) {
            if (key.isEmpty()) return
            val list = map.getOrPut(key) { ArrayList(1) }
            if (value !in list) list += value
        }

        fun channel(id: String, names: List<String>) {
            if (id.isEmpty() || wanted != null) return // (a channel declared after the programmes began is one this reader never heard of)
            declared += id
            val lower = id.lowercase(Locale.ROOT)
            add(byId, lower, id)
            add(byBase, baseOf(lower), id)
            if (byName) for (name in names) { add(byStrict, strictKey(name), id); add(byLoose, looseKey(name), id) }
        }

        private fun settle(): HashMap<String, MutableList<Programme>?> {
            val w = HashMap<String, MutableList<Programme>?>()
            wanted = w
            for ((id, name) in ours) {
                val lower = id.lowercase(Locale.ROOT)
                add(ourIds, lower, id)
                add(ourIds, baseOf(lower), id)
                var found: List<String>? = byId[lower] ?: byBase[baseOf(lower)]
                if (found == null && byName) {
                    // "Colors" may be listed as "Colors" and as "Colors HD", and only one of the two kept up to date: both are candidates.
                    val exact = byStrict[strictKey(name)]
                    val near = byLoose[looseKey(name)]
                    found = if (exact != null && near != null) exact + near.filter { it !in exact } else exact ?: near
                }
                if (found == null) continue
                choices[id] = found
                for (g in found) if (!w.containsKey(g)) w[g] = ArrayList()
            }
            return w
        }

        fun programme(guideId: String, start: String, stop: String, el: String) {
            val w = wanted ?: settle()
            val kept: MutableList<Programme>?
            if (w.containsKey(guideId)) kept = w[guideId]
            else {
                // A guide that never declared this channel: ours only if the id itself is.
                var mine: MutableList<Programme>? = null
                if (guideId.isNotEmpty() && guideId !in declared) {
                    val lower = guideId.lowercase(Locale.ROOT)
                    val ids = ourIds[lower] ?: ourIds[baseOf(lower)]
                    if (ids != null) { mine = ArrayList(); for (id in ids) if (!choices.containsKey(id)) choices[id] = listOf(guideId) }
                }
                w[guideId] = mine
                kept = mine
            }
            if (kept == null) return
            val from = timeOf(start) ?: return
            val to = timeOf(stop) ?: return
            if (to <= from || to <= now - BEHIND_MS || from >= now + AHEAD_MS) return
            val title = child(el, "title")
            if (title.isEmpty()) return
            kept += Programme(from, to, once(title), once(child(el, "sub-title")), once(clip(child(el, "desc"))), once(child(el, "category")))
        }

        /** Our id -> its programmes in order. */
        fun result(): Map<String, List<Programme>> {
            val w = wanted ?: settle()
            val out = LinkedHashMap<String, List<Programme>>()
            for ((id, guides) in choices) {
                // Of several candidates, the one that knows what is on now; between equals, the one that knows more.
                var best: List<Programme>? = null
                var score = 0
                for (g in guides) {
                    val kept = w[g]
                    if (kept.isNullOrEmpty()) continue
                    val list = tidy(kept)
                    val worth = (if (onNow(list, now) != null) 1_000_000 else 0) + list.size
                    if (worth > score) { best = list; score = worth }
                }
                if (best != null) out[id] = best
            }
            return out
        }
    }

    /** In order of starting, one programme per starting time. */
    fun tidy(list: List<Programme>): List<Programme> {
        val sorted = list.sortedWith(compareBy<Programme> { it.start }.thenBy { it.stop })
        return sorted.filterIndexed { i, p -> i == 0 || p.start != sorted[i - 1].start }
    }

    /** Broadcast Atlas's answer for one channel (its schedule service), as programmes. The web app asks it; here it serves the shared examples. */
    fun fromAtlas(json: JSONObject, now: Long): List<Programme> {
        val out = ArrayList<Programme>()
        val list = json.optJSONArray("programmes") ?: return out
        for (i in 0 until list.length()) {
            val p = list.optJSONObject(i) ?: continue
            fun say(key: String) = textOf(p.opt(key) as? String)
            val from = isoTime(p.opt("start") as? String) ?: continue
            val to = isoTime(p.opt("stop") as? String) ?: continue
            val title = say("title")
            if (to <= from || to <= now - BEHIND_MS || from >= now + AHEAD_MS || title.isEmpty()) continue
            out += Programme(from, to, title, say("subtitle"), clip(say("description")), say("category"))
        }
        return tidy(out)
    }

    /**
     * What a list of programmes says about this moment, or null when it says nothing: the list has
     * run out, or has not reached the present yet.
     */
    fun onNow(list: List<Programme>?, at: Long): OnNow? {
        if (list == null) return null
        var i = 0
        while (i < list.size && list[i].stop <= at) i++
        if (i == list.size) return null
        val now = list[i].takeIf { it.start <= at }
        val n = if (now != null) i + 1 else i
        val next = list.getOrNull(n)
        if (now == null && !(next != null && next.start - at <= SOON_MS)) return null
        return OnNow(now, next, list.subList(minOf(n + 1, list.size), minOf(n + 1 + LATER, list.size)))
    }

    /** Reads a whole guide, packed with gzip or not. */
    fun read(stream: InputStream, ours: List<Pair<String, String>>, byName: Boolean, now: Long): Map<String, List<Programme>> {
        val input = BufferedInputStream(stream, 1 shl 16)
        input.mark(2)
        val packed = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        val reading = Reading(ours, byName, now)
        val scanner = Scanner(reading::channel, reading::programme)
        InputStreamReader(if (packed) GZIPInputStream(input, 1 shl 16) else input, Charsets.UTF_8).use { reader ->
            val chunk = CharArray(1 shl 16)
            var total = 0L
            while (total < MAX_CHARS) {
                val n = reader.read(chunk)
                if (n < 0) break
                total += n
                scanner.push(chunk, n)
            }
        }
        scanner.end()
        return reading.result()
    }

    // ------------------------------------------------------------- the guide

    /** A guide file as it came, or the news that ours is still the latest (304). */
    class Fetched(val code: Int, val body: InputStream?, val etag: String?, val modified: String?, private val closer: Closeable?) : Closeable {
        override fun close() { runCatching { closer?.close() } }
    }

    private class Held(val url: String) {
        val lock = Mutex()
        var restored = false
        var etag: String? = null
        var modified: String? = null
        var checked = 0L
        var tried = 0L
        /** How many channels of the viewer's own playlists were looked for when [map] was read. */
        var asked = 0
        var map: Map<String, List<Programme>>? = null
    }

    private val held = HashMap<String, Held>()
    private var dir: File? = null
    private var ownUrl = ""
    internal var clock: () -> Long = System::currentTimeMillis
    /** Every channel a guide may be asked about. */
    internal var channels: () -> List<Channel> = { Repo.state.value.catalog?.let { it.channels + it.adult } ?: emptyList() }
    internal var fetcher: (url: String, etag: String?, modified: String?) -> Fetched = ::download
    internal var files: List<Source> = FILES

    // -------------------------------------------- what is on, for every channel

    /** Every channel some guide covers just now, with its programmes: what the cards and the guide page show. */
    class Board(val schedules: Map<String, Schedule>, val at: Long)
    private val _board = MutableStateFlow<Board?>(null)
    val board: StateFlow<Board?> = _board
    /** Channel id -> the title that is on now. Published anew each minute, and only when something changed. */
    private val _titles = MutableStateFlow<Map<String, String>>(emptyMap())
    val titles: StateFlow<Map<String, String>> = _titles
    private val _filling = MutableStateFlow(false)
    val filling: StateFlow<Boolean> = _filling
    private val filler = Mutex()
    /** Channels the guide covered when it was last read: their cards keep a line free from the first moment. */
    @Volatile var expected: Set<String> = emptySet()
        private set

    /**
     * Reads the guides for all channels at once. [mayDownload] is false on mobile data: then only
     * what the device already holds is used. Costs nothing when what is held is still fresh.
     */
    suspend fun fill(mayDownload: Boolean) {
        if (dir == null || !UserStore.guide.value) return
        withContext(Dispatchers.IO) {
            filler.withLock {
                val all = channels()
                if (all.isEmpty()) return@withLock
                _filling.value = true
                try {
                    val out = HashMap<String, Schedule>()
                    val now = clock()
                    val home = UserStore.homeCountry
                    val sources = (if (ownUrl.isEmpty()) emptyList() else listOf(ownSource())) + files.filter { it.country == null || it.country == home }
                    for (source in sources) {
                        val map = try { wholeFile(source, mayDownload) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: continue
                        for (c in all) {
                            if (source.country != null && c.guideCountry() != source.country) continue
                            val list = map[c.id] ?: continue
                            val on = onNow(list, now) ?: continue
                            val had = out[c.id]
                            // The same choice scheduleFor makes: the first guide that knows both now and next.
                            if (had == null || (on.now != null && on.next != null && onNow(had.list, now).let { it?.now == null || it.next == null })) out[c.id] = Schedule(list, source.credit)
                        }
                        publish(out, now) // what is known already shows while the next guide is on its way
                    }
                    if (out.isNotEmpty() && out.keys != expected) {
                        expected = out.keys.toSet()
                        runCatching { File(dir, "covered.txt").writeText(expected.joinToString("\n")) }
                    }
                } finally {
                    _filling.value = false
                }
            }
        }
    }

    private fun publish(all: Map<String, Schedule>, now: Long) {
        _board.value = Board(HashMap(all), now)
        tick()
    }

    /** Works out again what is on now. Called each minute while the menus are in front. */
    fun tick() {
        val now = clock()
        val out = HashMap<String, String>()
        _board.value?.schedules?.forEach { (id, s) -> onNow(s.list, now)?.now?.let { out[id] = it.title } }
        if (out != _titles.value) _titles.value = out
    }

    /** With the guide switched off nothing of it stays on the cards. */
    fun clear() { _board.value = null; _titles.value = emptyMap() }

    /** The country whose guide may speak for a channel. One from the viewer's own playlist rarely says where it is from: it is taken to be from home. */
    private fun Channel.guideCountry() = country.ifEmpty { if (list != null) UserStore.homeCountry.orEmpty() else "" }

    private suspend fun wholeFile(source: Source, mayDownload: Boolean): Map<String, List<Programme>>? {
        val h = hold(source)
        return h.lock.withLock {
            if (!h.restored) { h.restored = true; runCatching { restore(source.key, h) } }
            val age = clock() - h.checked
            // Read again when old, and sooner when most of it has run out: a newer one may be there.
            fun ranOut() = h.map!!.values.let { all -> val now = clock(); all.count { onNow(it, now) != null } * 2 < all.size }
            if (mayDownload && (h.map == null || age > FRESH_MS || h.asked != askedOf(source) || (age > RECHECK_MS && ranOut()))) refresh(source, h)
            h.map
        }
    }

    private fun ownSource() = Source("own", ownUrl, null, names = true, credit = "your own guide")
    private fun hold(source: Source) = synchronized(held) { held[source.key]?.takeIf { it.url == source.url } ?: Held(source.url).also { held[source.key] = it } }
    /** The channels a guide is read for. When playlists of the viewer's own come or go, it has to be read again. */
    private fun oursFor(source: Source) = channels().filter { source.country == null || it.guideCountry() == source.country }
    private fun askedOf(source: Source) = oursFor(source).count { it.list != null }

    /** [own]: the address of your own XMLTV guide (res/values/strings.xml, guide_url), asked first and for every channel. */
    fun init(context: Context, own: String = "") {
        dir = File(context.cacheDir, "guide").apply { mkdirs() }
        ownUrl = own.trim()
        expected = runCatching { File(dir, "covered.txt").readLines().toSet() }.getOrDefault(emptySet())
    }

    /** For tests: as if the app had just been started. */
    internal fun reset(directory: File?, own: String = "") {
        synchronized(held) { held.clear() }
        _board.value = null; _titles.value = emptyMap(); expected = emptySet()
        dir = directory?.apply { mkdirs() }
        ownUrl = own
    }

    private fun sourcesFor(channel: Channel): List<Source> {
        val list = files.filter { it.country == null || it.country == channel.guideCountry() }
        return if (ownUrl.isEmpty()) list else listOf(ownSource()) + list
    }

    /**
     * The programmes of a channel some guide covers at this moment, else null. Never throws.
     * The first call downloads the guide concerned (a megabyte or two); after that answers come
     * from memory, and from the device's own copy after a restart.
     *
     * The first guide that knows both what is on and what follows is the one used. One that knows
     * only part (a guide that holds a single day runs dry towards midnight) gives way to a later
     * guide that knows more, and is used when none does.
     */
    suspend fun scheduleFor(channel: Channel): Schedule? {
        if (dir == null || !UserStore.guide.value) return null
        return withContext(Dispatchers.IO) {
            var partial: Schedule? = null
            for (source in sourcesFor(channel)) {
                val list = try {
                    fromFile(source, channel)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null // this guide could not be had: on to the next
                }
                val on = onNow(list, clock()) ?: continue
                if (on.now != null && on.next != null) return@withContext Schedule(list!!, source.credit)
                if (partial == null) partial = Schedule(list!!, source.credit)
            }
            partial
        }
    }

    private suspend fun fromFile(source: Source, channel: Channel): List<Programme>? {
        val h = hold(source)
        return h.lock.withLock {
            if (!h.restored) { h.restored = true; runCatching { restore(source.key, h) } }
            fun covers() = h.map?.get(channel.id)?.takeIf { onNow(it, clock()) != null }
            val age = clock() - h.checked
            // Asked again when it is old, and sooner when it has nothing for this channel: it may simply have fallen behind.
            if (h.map == null || age > FRESH_MS || (age > RECHECK_MS && covers() == null)) refresh(source, h)
            covers()
        }
    }

    private fun refresh(source: Source, h: Held) {
        if (h.tried > h.checked && clock() - h.tried < RECHECK_MS / 2) return // it failed a moment ago
        val theirs = oursFor(source)
        val ours = theirs.map { it.id to it.name }
        if (ours.isEmpty()) return // the channel list itself is not here yet
        val asked = theirs.count { it.list != null }
        h.tried = clock()
        val have = h.map != null && h.asked == asked
        fetcher(source.url, h.etag.takeIf { have }, h.modified.takeIf { have }).use { got ->
            when {
                got.code == 304 && have -> h.checked = clock()
                got.code in 200..299 && got.body != null -> {
                    h.map = read(got.body, ours, source.names, clock())
                    h.etag = got.etag
                    h.modified = got.modified
                    h.checked = clock()
                    h.asked = asked
                }
                else -> return // the copy in hand, if any, goes on being used
            }
        }
        runCatching { save(source.key, h) }
    }

    private fun download(url: String, etag: String?, modified: String?): Fetched {
        val request = Request.Builder().url(url).header("User-Agent", "AirwaveIPTV (Android)").apply {
            if (etag != null) header("If-None-Match", etag) else if (modified != null) header("If-Modified-Since", modified)
        }.build()
        val response = Repo.http.newCall(request).execute()
        return Fetched(response.code, if (response.isSuccessful) response.body.byteStream() else null, response.header("ETag"), response.header("Last-Modified"), response)
    }

    // What was read is kept on the device, so a restart within a few hours downloads nothing.

    private fun save(key: String, h: Held) {
        val folder = dir ?: return
        val map = h.map ?: return
        val channels = JSONObject()
        for ((id, list) in map) {
            val rows = JSONArray()
            for (p in list) rows.put(JSONArray().put(p.start).put(p.stop).put(p.title).put(p.sub).put(p.desc).put(p.category))
            channels.put(id, rows)
        }
        val whole = JSONObject().put("url", h.url).put("etag", h.etag ?: JSONObject.NULL).put("modified", h.modified ?: JSONObject.NULL).put("checked", h.checked).put("asked", h.asked).put("map", channels)
        val tmp = File(folder, "$key.tmp")
        tmp.writeText(whole.toString())
        val file = File(folder, "$key.json")
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun restore(key: String, h: Held) {
        val file = File(dir ?: return, "$key.json")
        if (!file.isFile) return
        val whole = JSONObject(file.readText())
        if (whole.optString("url") != h.url) return
        val channels = whole.getJSONObject("map")
        val map = HashMap<String, List<Programme>>(channels.length() * 2)
        val said = HashMap<String, String>()
        fun once(text: String) = if (text.isEmpty()) "" else said.getOrPut(text) { text }
        for (id in channels.keys()) {
            val rows = channels.getJSONArray(id)
            map[id] = List(rows.length()) { i -> rows.getJSONArray(i).let { r -> Programme(r.getLong(0), r.getLong(1), once(r.getString(2)), once(r.getString(3)), once(r.getString(4)), once(r.getString(5))) } }
        }
        h.map = map
        h.etag = (whole.opt("etag") as? String)
        h.modified = (whole.opt("modified") as? String)
        h.checked = whole.optLong("checked")
        h.asked = whole.optInt("asked")
    }
}
