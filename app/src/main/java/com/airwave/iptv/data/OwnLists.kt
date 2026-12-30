package com.airwave.iptv.data

import java.io.BufferedReader
import java.security.MessageDigest
import java.util.Locale

/** A playlist the viewer added by its link. */
class OwnList(val name: String, val url: String) {
    /** Made from the link, so the same playlist has the same id on every device, and favourites from it travel. */
    val id: String = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(4).joinToString("") { "%02x".format(it) }
    fun line() = "$name\t$url"
    override fun equals(other: Any?) = other is OwnList && other.url == url && other.name == name
    override fun hashCode() = url.hashCode()

    companion object {
        fun read(line: String): OwnList? {
            val tab = line.indexOf('\t')
            return if (tab < 0) null else OwnList(line.substring(0, tab), line.substring(tab + 1))
        }

        /** What was typed as a proper link, or null when it cannot be one. */
        fun link(typed: String): String? {
            val text = typed.trim().replace(" ", "")
            val whole = if (text.contains("://")) text else "https://$text"
            val scheme = whole.substringBefore("://").lowercase(Locale.ROOT)
            val rest = whole.substringAfter("://")
            val host = rest.substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':')
            if (scheme != "http" && scheme != "https") return null
            if (host.isEmpty() || (!host.contains('.') && host != "localhost")) return null
            return "$scheme://$rest"
        }

        /** Whether a link leads to a device in the house rather than out to the internet. */
        fun atHome(url: String): Boolean {
            val host = url.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':')
            return host == "localhost" || host.endsWith(".local") || Regex("""(10|127|192\.168|169\.254|172\.(1[6-9]|2\d|3[01]))\.[\d.]+""").matches(host)
        }

        /** A name for a list nobody named: its file, or failing that its site. */
        fun nameFrom(url: String): String {
            val path = url.substringAfter("://").substringBefore('?').trimEnd('/')
            val file = path.substringAfterLast('/', "").substringBeforeLast('.')
            val plain = file.lowercase(Locale.ROOT)
            return if (file.isNotEmpty() && plain !in setOf("index", "get", "playlist", "list", "raw", "m3u", "m3u8")) file.replace('_', ' ').replace('-', ' ')
            else path.substringBefore('/').substringAfterLast('@').substringBefore(':').removePrefix("www.")
        }
    }
}

/** What became of a playlist when it was last read. */
class OwnResult(val count: Int, val at: Long, val problem: String? = null)

/**
 * Turns a playlist of the viewer's own into channels. Its channels get rows, groups and search of
 * their own and stay out of the public list's categories, whatever they are filed under.
 */
object OwnLists {
    /** Some playlists hold tens of thousands of films. This is as much of one as is worth listing on a TV box. */
    const val MOST = 15_000
    private const val MOST_LINKS = 5

    fun parse(list: OwnList, reader: BufferedReader): List<Channel> {
        class Making(val id: String, val name: String, val logo: String?, val group: String, val country: String, val streams: ArrayList<Stream>)
        val made = LinkedHashMap<String, Making>()
        var count = 0
        M3uParser.parse(reader) { e ->
            if (count < MOST && !unwanted(e.name)) {
                val stream = streamOf(e)
                if (stream != null) {
                    // The same name in the same group is the same channel with another link.
                    val key = Guide.strictKey(e.name).ifEmpty { e.name.lowercase(Locale.ROOT) } + "\n" + e.group.lowercase(Locale.ROOT)
                    val had = made[key]
                    if (had == null) {
                        count++
                        made[key] = Making("my:${list.id}:${e.group.take(40)}:${e.name}", e.name, e.logo, e.group, CatalogBuilder.countryOf(e.id), arrayListOf(stream))
                    } else if (had.streams.size < MOST_LINKS && had.streams.none { it.url == stream.url }) had.streams += stream
                }
            }
        }
        val names = HashMap<String, String>()
        return made.values.map { m ->
            val group = names.getOrPut(m.group) { m.group.split(';', '|').firstOrNull { it.isNotBlank() }?.trim().orEmpty() }
            val adult = forAdults(m.group) || forAdults(m.name)
            Channel(
                id = m.id, name = m.name, logo = m.logo, country = m.country,
                categories = if (adult) listOf(Channel.ADULT) else if (group.isEmpty()) emptyList() else listOf(group),
                languages = emptyList(), geoBlocked = false, partTime = false, streams = m.streams, list = list.id,
            )
        }
    }

    /** "http://host/live.ts|User-Agent=VLC&Referer=http://site/": headers written behind the link, as Kodi does. */
    private fun streamOf(e: M3uEntry): Stream? {
        val bar = e.url.indexOf('|')
        val url = if (bar < 0) e.url else e.url.substring(0, bar)
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        var agent = e.userAgent
        var from = e.referrer
        if (bar >= 0) for (pair in e.url.substring(bar + 1).split('&')) {
            val value = runCatching { java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            if (value.isNotEmpty()) when (pair.substringBefore('=').lowercase(Locale.ROOT)) { "user-agent" -> agent = value; "referer", "referrer" -> from = value }
        }
        return Stream(url, agent, from)
    }

    private val ADULT_WORDS = Regex("""(?i)(?:^|[^a-z0-9])(?:xxx|porn\w*|adults?(?: only)?|18 ?\+|\+ ?18|for adults?)(?:$|[^a-z0-9])""")
    private val NOT_THAT_ADULT = Regex("""(?i)adult (?:swim|education|contemporary|hits)""")
    /** Whether a group or a name says its channels are for viewers aged 18 or over: they go to the adult category, behind its warning. */
    fun forAdults(text: String) = ADULT_WORDS.containsMatchIn(text) && !NOT_THAT_ADULT.containsMatchIn(text)

    /** This project leaves one channel out, wherever it comes from (see "hidden" in extra_channels.json). */
    fun unwanted(name: String): Boolean {
        val key = Guide.strictKey(name)
        return key.startsWith("janamtv") || key.startsWith("janamnews") || key == "janam" || key == "janamhd" || key == "janamsd"
    }
}
