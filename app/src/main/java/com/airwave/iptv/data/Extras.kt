package com.airwave.iptv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One entry of extra_channels.json: an amendment to a listed channel, or a channel of your own. */
class ExtraChannel(
    val id: String?,
    val name: String?,
    val logo: String?,
    val country: String?,
    val categories: List<String>,
    val languages: List<String>,
    val streams: List<Stream>,
    val youtube: String?,
)

/**
 * Your own additions on top of the iptv-org list: extra links for a channel, a Watch on YouTube
 * button, whole new channels, and channels to hide. Edited in app/src/main/assets/extra_channels.json.
 */
class Extras(
    val channels: List<ExtraChannel>,
    val hidden: Set<String>,
    /** Channel ids iptv-org marks as for adults. They go to the Adult category, whatever else they are filed under. */
    val adult: Set<String> = emptySet(),
) {

    companion object {
        val NONE = Extras(emptyList(), emptySet())
        private const val BUNDLED = "extra_channels.json"

        /** A downloaded copy wins over the one built into the app. A broken file means no extras, never a broken app. */
        fun load(context: Context, downloaded: File?): Extras {
            if (downloaded != null && downloaded.isFile) {
                try {
                    return parse(downloaded.readText())
                } catch (_: Exception) {
                    // fall back to the bundled copy
                }
            }
            return try {
                parse(context.assets.open(BUNDLED).bufferedReader().use { it.readText() })
            } catch (_: Exception) {
                NONE
            }
        }

        fun parse(json: String): Extras {
            val root = JSONObject(json)
            val channels = root.optJSONArray("channels").objects().map { o ->
                ExtraChannel(
                    id = o.text("id"),
                    name = o.text("name"),
                    logo = o.text("logo"),
                    country = o.text("country")?.uppercase(),
                    categories = o.optJSONArray("categories").strings(),
                    languages = o.optJSONArray("languages").strings(),
                    streams = o.optJSONArray("streams").streams(),
                    youtube = o.text("youtube"),
                )
            }
            return Extras(channels, root.optJSONArray("hidden").strings().toSet(), root.optJSONArray("adult").strings().toSet())
        }

        private fun JSONObject.text(key: String): String? = optString(key, "").trim().ifEmpty { null }

        private fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it, "").trim().ifEmpty { null } }

        /** A stream is either just an address, or an object with the headers its host wants. */
        private fun JSONArray?.streams(): List<Stream> {
            if (this == null) return emptyList()
            return (0 until length()).mapNotNull { i ->
                when (val item = opt(i)) {
                    is String -> item.trim().takeIf { it.isNotEmpty() }?.let { Stream(it) }
                    is JSONObject -> item.text("url")?.let { Stream(it, item.text("userAgent"), item.text("referrer")) }
                    else -> null
                }
            }
        }
    }
}
