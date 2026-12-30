package com.airwave.iptv.data

import java.io.BufferedReader

/** One #EXTINF entry of an iptv-org playlist. */
class M3uEntry(
    val id: String,
    val name: String,
    val logo: String?,
    val group: String,
    val url: String,
    val userAgent: String?,
    val referrer: String?,
    val geoBlocked: Boolean,
    val partTime: Boolean,
)

object M3uParser {

    /**
     * Streams the playlist line by line so a multi-megabyte file never sits in memory twice.
     * Unknown lines and malformed entries are skipped: the list is community-edited.
     */
    inline fun parse(reader: BufferedReader, onEntry: (M3uEntry) -> Unit) {
        var attrs: HashMap<String, String>? = null
        var rawName = ""
        var ua: String? = null
        var ref: String? = null
        while (true) {
            val line = reader.readLine()?.trim() ?: break
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF")) {
                val map = HashMap<String, String>(8)
                rawName = readInfo(line, map)
                attrs = map
                ua = map["http-user-agent"] ?: map["user-agent"]
                ref = map["http-referrer"] ?: map["referrer"]
            } else if (line.startsWith("#EXTVLCOPT:")) {
                val eq = line.indexOf('=')
                if (eq > 0) {
                    val key = line.substring(11, eq)
                    val value = line.substring(eq + 1)
                    if (key == "http-user-agent") ua = value else if (key == "http-referrer") ref = value
                }
            } else if (line.startsWith("#EXTGRP:")) {
                attrs?.let { if (it["group-title"].isNullOrEmpty()) it["group-title"] = line.substring(8).trim() }
            } else if (line[0] != '#') {
                val a = attrs
                if (a != null) {
                    val name = cleanName(rawName)
                    if (name.isNotEmpty()) {
                        onEntry(
                            M3uEntry(
                                id = a["tvg-id"].orEmpty(),
                                name = name,
                                logo = a["tvg-logo"]?.takeIf { it.startsWith("http") },
                                group = a["group-title"].orEmpty(),
                                url = line,
                                userAgent = ua?.takeIf { it.isNotBlank() },
                                referrer = ref?.takeIf { it.isNotBlank() },
                                geoBlocked = rawName.contains("[Geo-blocked]", ignoreCase = true),
                                partTime = rawName.contains("[Not 24/7]", ignoreCase = true),
                            )
                        )
                    }
                }
                attrs = null; ua = null; ref = null
            }
        }
    }

    /** Fills [out] with the key="value" pairs of an #EXTINF line and returns the display name. */
    fun readInfo(line: String, out: MutableMap<String, String>): String {
        var i = line.indexOf(' ')
        val plain = line.indexOf(',')
        if (i < 0 || plain in 0 until i) return line.substringAfter(',', "").trim() // "#EXTINF:-1,Name": nothing but a name
        val n = line.length
        while (i < n) {
            while (i < n && line[i] == ' ') i++
            if (i >= n) break
            if (line[i] == ',') return line.substring(i + 1).trim()
            val eq = line.indexOf('=', i)
            val comma = line.indexOf(',', i)
            if (eq < 0 || (comma in 0 until eq)) {
                return if (comma >= 0) line.substring(comma + 1).trim() else ""
            }
            val key = line.substring(i, eq)
            if (eq + 1 < n && line[eq + 1] == '"') {
                val end = line.indexOf('"', eq + 2)
                if (end < 0) return ""
                out[key] = line.substring(eq + 2, end)
                i = end + 1
            } else {
                var end = eq + 1
                while (end < n && line[end] != ' ' && line[end] != ',') end++
                out[key] = line.substring(eq + 1, end)
                i = end
            }
        }
        return ""
    }

    private val QUALITY = Regex("""\s*\(\d{3,4}[pi]\)\s*$""")
    private val LABEL = Regex("""\s*\[[^\]]*]\s*$""")

    /** "Asianet HD (1080p) [Geo-blocked]" -> "Asianet HD". */
    fun cleanName(raw: String): String {
        var s = raw.trim()
        while (true) {
            val next = LABEL.replace(s, "")
            if (next == s) break
            s = next
        }
        return QUALITY.replace(s, "").trim()
    }
}
