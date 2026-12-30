package com.airwave.iptv.ui

import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.ChannelGroup
import com.airwave.iptv.data.Taste
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.tr

// Lists are built with English titles, which also serve as their keys. These are the titles as shown.

/** The heading of a row, a category, a language or a country. */
fun titleOf(group: ChannelGroup): String {
    val key = group.key
    return when {
        key.startsWith("country:") -> Words.country(key.substringAfter(':'))
        key.startsWith("own:") -> group.title // named by the viewer or by the playlist
        key.startsWith("lang:") || key.startsWith("home:lang:") || key == "home:lang" -> Words.language(group.title)
        key == "home:lang-news" -> tr("{0} news", Words.language(group.title.removeSuffix(" news")))
        key == "home:lang-devotional" -> tr("{0} devotional", Words.language(group.title.removeSuffix(" devotional")))
        else -> tr(group.title)
    }
}

/** The words beside a Home row's heading: "from India", "around the world". [country] is the one Home is built on. */
fun sectionOf(group: ChannelGroup, country: String?): String? = when {
    group.section == null -> null
    group.key.startsWith("own:") -> group.section
    group.section == CatalogBuilder.SECTION_WORLD -> tr(CatalogBuilder.SECTION_WORLD)
    else -> tr("from {0}", Words.country(country.orEmpty()))
}

fun sectionOf(group: ChannelGroup, catalog: Catalog) = sectionOf(group, catalog.taste.country)

fun categoryLabel(category: String) = when (category) {
    Taste.NO_CATEGORY -> tr(CatalogBuilder.UNCATEGORISED)
    Channel.ADULT -> tr(CatalogBuilder.ADULT_TITLE)
    else -> tr(CatalogBuilder.categoryTitle(category))
}

fun formatCount(n: Int): String = if (n == 1) tr("1 channel") else tr("{0} channels", "%,d".format(n))
