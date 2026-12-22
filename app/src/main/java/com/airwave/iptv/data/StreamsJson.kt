package com.airwave.iptv.data

import android.util.JsonReader
import android.util.JsonToken
import java.io.Reader

/** One record of iptv-org's streams.json. */
class StreamRecord(
    val channel: String?,
    val feed: String?,
    val title: String,
    val url: String,
    val userAgent: String?,
    val referrer: String?,
    val geoBlocked: Boolean,
    val partTime: Boolean,
)

object StreamsJson {

    /** Reads the array one record at a time; fields we don't know are skipped, not fatal. */
    inline fun parse(source: Reader, onRecord: (StreamRecord) -> Unit) {
        JsonReader(source).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var channel: String? = null
                var feed: String? = null
                var title = ""
                var url = ""
                var ua: String? = null
                var ref: String? = null
                var geo = false
                var part = false
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "channel" -> channel = r.stringOrNull()
                        "feed" -> feed = r.stringOrNull()
                        "title" -> title = r.stringOrNull().orEmpty()
                        "url" -> url = r.stringOrNull().orEmpty()
                        "user_agent" -> ua = r.stringOrNull()
                        "referrer" -> ref = r.stringOrNull()
                        "labels" -> if (r.peek() == JsonToken.BEGIN_ARRAY) {
                            r.beginArray()
                            while (r.hasNext()) {
                                val label = r.stringOrNull().orEmpty()
                                if (label.equals("Geo-blocked", true)) geo = true
                                if (label.equals("Not 24/7", true)) part = true
                            }
                            r.endArray()
                        } else r.skipValue()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (url.isNotEmpty()) {
                    onRecord(StreamRecord(channel, feed, title, url, ua?.takeIf { it.isNotBlank() }, ref?.takeIf { it.isNotBlank() }, geo, part))
                }
            }
            r.endArray()
        }
    }

    fun JsonReader.stringOrNull(): String? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        else -> { skipValue(); null }
    }
}
