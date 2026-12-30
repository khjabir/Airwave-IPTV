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
    /** The id of the viewer's own playlist this came from; null for the public list. */
    val list: String? = null,
) {
    val searchKey: String = name.lowercase(Locale.ROOT)

    /** For viewers aged 18 or over. Listed only in the Adult category, behind its warning. */
    val adult: Boolean = categories.any { it.equals(ADULT, ignoreCase = true) }

    /** This channel marked as adult, whatever its categories said. */
    fun asAdult() = if (adult) this else Channel(id, name, logo, country, listOf(ADULT), languages, geoBlocked, partTime, streams, youtube, list)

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
        list = list,
    )

    override fun equals(other: Any?) = other is Channel && other.id == id
    override fun hashCode() = id.hashCode()

    companion object {
        /** iptv-org's name for the adult category. */
        const val ADULT = "XXX"
    }
}

/**
 * What this viewer wants the catalogue built around: the language and country Home opens on,
 * and what to leave out. The defaults are the project's own: Malayalam and India.
 */
data class Taste(
    /** A language name as the list spells it ("Malayalam"), or null for no language rows. */
    val language: String? = CatalogBuilder.MALAYALAM,
    /** An ISO country code ("IN"), or null for no country rows. */
    val country: String? = CatalogBuilder.INDIA,
    val hiddenChannels: Set<String> = emptySet(),
    /** Category names as the list spells them; [NO_CATEGORY] stands for channels without one. */
    val hiddenCategories: Set<String> = emptySet(),
) {
    companion object {
        const val NO_CATEGORY = ""
    }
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
    /** For viewers aged 18 or over: opening it asks first. */
    val adult: Boolean = false,
)

@Immutable
class Catalog(
    val channels: List<Channel>,
    val home: List<ChannelGroup>,
    val categories: List<ChannelGroup>,
    val languages: List<ChannelGroup>,
    val countries: List<ChannelGroup>,
    val updatedAt: Long,
    /** Adult channels. Kept apart: they are in no row, no search and no other list. */
    val adult: List<Channel> = emptyList(),
    val taste: Taste = Taste(),
    /** The viewer's own playlists: each one whole, then its groups. */
    val own: List<ChannelGroup> = emptyList(),
) {
    private val byId: Map<String, Channel> = (channels + adult).associateBy { it.id }
    private val groups: Map<String, ChannelGroup> =
        (own + home + categories + languages + countries).associateBy { it.key }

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
