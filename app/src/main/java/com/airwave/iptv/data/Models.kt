package com.airwave.iptv.data

import androidx.compose.runtime.Immutable
import java.util.Locale

/** One playable address for a channel, with the headers its host expects. */
@Immutable
class Stream(
    val url: String,
    val userAgent: String? = null,
    val referrer: String? = null,
)

@Immutable
class Channel(
    /** iptv-org id, e.g. "Asianet.in@HD". Stable across list updates, so favourites survive. */
    val id: String,
    val name: String,
    val logo: String?,
    /** ISO country code in upper case, or "" when unknown. */
    val country: String,
    val categories: List<String>,
    val languages: List<String>,
    val geoBlocked: Boolean,
    val partTime: Boolean,
    /** First entry is the list's preferred stream; the rest are backups tried when it fails. */
    val streams: List<Stream>,
    /** The broadcaster's own live stream on YouTube, when extra_channels.json gives one. */
    val youtube: String? = null,
) {
    val searchKey: String = name.lowercase(Locale.ROOT)

    /** This channel with an extra_channels.json entry laid over it. The entry's links go first. */
    fun amended(extra: ExtraChannel) = Channel(
        id = id,
        name = extra.name ?: name,
        logo = extra.logo ?: logo,
        country = extra.country ?: country,
        categories = extra.categories.ifEmpty { categories },
        languages = extra.languages.ifEmpty { languages },
        geoBlocked = geoBlocked,
        partTime = partTime,
        streams = (extra.streams + streams).distinctBy { it.url },
        youtube = extra.youtube ?: youtube,
    )

    override fun equals(other: Any?) = other is Channel && other.id == id
    override fun hashCode() = id.hashCode()
}

/** A titled list of channels: a home row, a category, a language or a country. */
@Immutable
class ChannelGroup(
    val key: String,
    val title: String,
    val channels: List<Channel>,
    /** Flag for countries; null otherwise. */
    val badge: String? = null,
    /** Home only: the heading this row sits under ("India", "Around the world"). */
    val section: String? = null,
    /** Home only: how many channels the row shows before "See all". */
    val preview: Int = 24,
)

@Immutable
class Catalog(
    val channels: List<Channel>,
    val home: List<ChannelGroup>,
    val categories: List<ChannelGroup>,
    val languages: List<ChannelGroup>,
    val countries: List<ChannelGroup>,
    val updatedAt: Long,
) {
    private val byId: Map<String, Channel> = channels.associateBy { it.id }
    private val groups: Map<String, ChannelGroup> =
        (home + categories + languages + countries).associateBy { it.key }

    fun channel(id: String): Channel? = byId[id]

    fun group(key: String): ChannelGroup? = when (key) {
        ALL -> ChannelGroup(ALL, "All channels", channels)
        else -> groups[key]
    }

    fun search(query: String, limit: Int = 300): List<Channel> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        // Best first: names that start with the text, then names with a word that does, then the rest.
        val starts = ArrayList<Channel>()
        val words = ArrayList<Channel>()
        val contains = ArrayList<Channel>()
        for (c in channels) {
            val i = c.searchKey.indexOf(q)
            when {
                i == 0 -> starts += c
                i > 0 && c.searchKey.contains(" $q") -> words += c
                i > 0 -> contains += c
            }
            if (starts.size >= limit) break
        }
        return (starts + words + contains).take(limit)
    }

    companion object {
        const val ALL = "all"
    }
}
