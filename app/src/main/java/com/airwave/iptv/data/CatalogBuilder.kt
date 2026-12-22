package com.airwave.iptv.data

import java.util.Locale

/**
 * Turns the raw iptv-org lists into the catalogue the screens show.
 * [merge] joins the three downloads into channels; [organize] decides what goes where,
 * and is the one place to edit if you want a different home screen.
 */
object CatalogBuilder {

    const val MALAYALAM = "Malayalam"
    const val INDIA = "IN"
    private const val ENGLISH = "English"
    private const val MAX_BACKUPS = 4

    const val SECTION_INDIA = "from India"
    const val SECTION_WORLD = "around the world"

    // ---------------------------------------------------------------- merge

    fun merge(
        main: List<M3uEntry>,
        languagesByUrl: Map<String, List<String>>,
        records: List<StreamRecord>,
    ): List<Channel> {
        val backups = HashMap<String, MutableList<StreamRecord>>()
        val unlinked = LinkedHashMap<String, MutableList<StreamRecord>>()
        for (r in records) {
            val ch = r.channel
            if (ch.isNullOrEmpty()) {
                val name = M3uParser.cleanName(r.title)
                if (name.isNotEmpty()) unlinked.getOrPut(name.lowercase(Locale.ROOT)) { ArrayList(1) }.add(r)
            } else {
                val key = if (r.feed.isNullOrEmpty()) ch else "$ch@${r.feed}"
                backups.getOrPut(key) { ArrayList(1) }.add(r)
            }
        }

        val out = ArrayList<Channel>(main.size + unlinked.size)
        val seenIds = HashSet<String>(main.size * 2)
        val seenUrls = HashSet<String>(main.size * 2)
        val names = HashMap<String, String>()
        fun shared(s: String) = names.getOrPut(s) { s }

        for (e in main) {
            val categories = e.group.split(';').map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("Undefined", true) }
            if (categories.any { it.equals("XXX", true) }) continue
            val id = e.id.ifEmpty { "u:${e.url}" }
            if (!seenIds.add(id)) continue
            val streams = ArrayList<Stream>(2)
            streams += Stream(e.url, e.userAgent, e.referrer)
            seenUrls += e.url
            backups[e.id]?.let { list ->
                for (r in list) {
                    if (streams.size > MAX_BACKUPS) break
                    if (r.url != e.url && streams.none { it.url == r.url }) {
                        streams += Stream(r.url, r.userAgent, r.referrer)
                        seenUrls += r.url
                    }
                }
            }
            out += Channel(
                id = id,
                name = e.name,
                logo = e.logo,
                country = countryOf(e.id),
                categories = categories.map(::shared),
                languages = languagesByUrl[e.url].orEmpty().map(::shared),
                geoBlocked = e.geoBlocked,
                partTime = e.partTime,
                streams = streams,
            )
        }

        // Streams the list hasn't matched to a known channel yet: still playable, so still listed.
        for ((key, list) in unlinked) {
            val fresh = list.filter { seenUrls.add(it.url) }
            if (fresh.isEmpty()) continue
            val id = "t:$key"
            if (!seenIds.add(id)) continue
            out += Channel(
                id = id,
                name = M3uParser.cleanName(fresh[0].title),
                logo = null,
                country = "",
                categories = emptyList(),
                languages = emptyList(),
                geoBlocked = fresh[0].geoBlocked,
                partTime = fresh[0].partTime,
                streams = fresh.take(MAX_BACKUPS + 1).map { Stream(it.url, it.userAgent, it.referrer) },
            )
        }
        return out
    }

    // --------------------------------------------------------------- extras

    /** Lays extra_channels.json over the list: hides, amends, then appends channels the list doesn't have. */
    fun applyExtras(channels: List<Channel>, extras: Extras): List<Channel> {
        if (extras.channels.isEmpty() && extras.hidden.isEmpty()) return channels
        // An entry may name a channel with or without its feed: "ReporterTV.in" covers "ReporterTV.in@SD".
        val byId = HashMap<String, MutableList<Int>>()
        extras.channels.forEachIndexed { i, e -> if (e.id != null) byId.getOrPut(e.id) { ArrayList(1) }.add(i) }
        val used = BooleanArray(extras.channels.size)
        val out = ArrayList<Channel>(channels.size + extras.channels.size)
        for (c in channels) {
            val base = c.id.substringBefore('@')
            if (c.id in extras.hidden || base in extras.hidden) continue
            var result = c
            for (key in if (base == c.id) listOf(c.id) else listOf(c.id, base)) {
                byId[key]?.forEach { i -> used[i] = true; result = result.amended(extras.channels[i]) }
            }
            out += result
        }
        extras.channels.forEachIndexed { i, e ->
            if (!used[i] && e.name != null && (e.streams.isNotEmpty() || e.youtube != null)) {
                out += Channel(
                    id = e.id ?: "x:${e.name.lowercase(Locale.ROOT)}",
                    name = e.name, logo = e.logo, country = e.country.orEmpty(),
                    categories = e.categories, languages = e.languages.map(::languageName),
                    geoBlocked = false, partTime = false, streams = e.streams, youtube = e.youtube,
                )
            }
        }
        return out
    }

    /** "Asianet.in@HD" -> "IN". iptv-org writes the United Kingdom as "uk". */
    fun countryOf(id: String): String {
        val base = id.substringBefore('@')
        val dot = base.lastIndexOf('.')
        if (dot < 0 || base.length - dot - 1 != 2) return ""
        val cc = base.substring(dot + 1).uppercase(Locale.ROOT)
        if (!cc.all { it in 'A'..'Z' }) return ""
        return if (cc == "UK") "GB" else cc
    }

    /** The list uses catalogue spellings ("Panjabi", "Oriya (macrolanguage)"); show the everyday ones. */
    fun languageName(raw: String): String {
        val plain = raw.substringBefore(" (").trim()
        return when (plain) {
            "Panjabi" -> "Punjabi"
            "Oriya" -> "Odia"
            else -> plain
        }
    }

    fun countryName(code: String): String {
        if (code.isEmpty()) return "Other"
        val name = runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH) }.getOrDefault(code)
        return if (name.isNullOrEmpty() || name == code) code else name
    }

    fun flag(code: String): String? {
        if (code.length != 2) return null
        val base = 0x1F1E6 - 'A'.code
        return String(Character.toChars(base + code[0].code)) + String(Character.toChars(base + code[1].code))
    }

    // ------------------------------------------------------------- organize

    /** Lower is closer to "movies, music and entertainment first". */
    private val FOCUS_RANK = mapOf(
        "Movies" to 0, "Music" to 1, "Entertainment" to 2, "Comedy" to 3, "Series" to 3,
        "General" to 4, "Lifestyle" to 5, "Family" to 5, "Kids" to 5, "Classic" to 5, "Animation" to 5,
        "Culture" to 6, "Cooking" to 6, "Travel" to 6, "Documentary" to 6, "Sports" to 7,
        "Education" to 8, "Science" to 8, "Outdoor" to 8, "Auto" to 8, "Relax" to 8,
        "Business" to 10, "News" to 11, "Religious" to 12, "Weather" to 13,
        "Shop" to 13, "Legislative" to 13, "Public" to 13, "Interactive" to 13,
    )
    private const val RANK_NONE = 9

    /** Categories in the order they appear on Home and in Browse. Anything new is appended. */
    private val CATEGORY_ORDER = listOf(
        "Movies", "Music", "Entertainment", "Series", "Comedy", "Kids", "Animation", "Family",
        "Documentary", "Sports", "Lifestyle", "Cooking", "Travel", "Classic", "Culture", "Outdoor",
        "Auto", "Science", "Education", "Relax", "Business", "News", "General", "Weather",
        "Religious", "Shop", "Legislative", "Public", "Interactive",
    )

    private val CATEGORY_TITLES = mapOf(
        "Documentary" to "Documentaries", "Classic" to "Classics", "Outdoor" to "Outdoors",
        "Auto" to "Motoring", "Relax" to "Relaxation", "General" to "General interest",
        "Religious" to "Devotional", "Shop" to "Shopping", "Legislative" to "Parliament and government",
        "Public" to "Public access",
    )
    const val UNCATEGORISED = "Uncategorised"

    fun categoryTitle(category: String) = CATEGORY_TITLES[category] ?: category

    /** Well-known Malayalam channels shown first in the Malayalam row; everything else follows. */
    private val MALAYALAM_FIRST = listOf(
        "asianet", "mazhavil manorama", "sun surya", "surya", "flowers", "zee keralam",
        "kairali", "amrita", "kappa", "jeevan", "jaihind", "dd malayalam", "safari", "kerala vision",
    )

    private val ENTERTAINMENT_SET = setOf(
        "Entertainment", "General", "Comedy", "Series", "Lifestyle", "Family", "Classic",
        "Culture", "Kids", "Cooking", "Travel", "Documentary", "Animation",
    )

    private fun focusRank(c: Channel): Int {
        if (c.categories.isEmpty()) return RANK_NONE
        var best = Int.MAX_VALUE
        for (cat in c.categories) best = minOf(best, FOCUS_RANK[cat] ?: RANK_NONE)
        return best
    }

    private fun Channel.isMalayalam() = languages.contains(MALAYALAM)
    private fun Channel.isIndian() = country == INDIA
    private fun Channel.isNews() = categories.contains("News")
    private fun Channel.isDevotional() = categories.contains("Religious")

    private val byName = compareBy<Channel> { it.searchKey }
    private val byFocus = compareBy<Channel> { focusRank(it) }.then(byName)
    private val indiaThenFocus = compareBy<Channel> { if (it.isIndian()) 0 else 1 }.then(byFocus)

    /** Malayalam, then the rest of India, then English, then everyone else. Used wherever a list mixes countries. */
    private val closeToHome = compareBy<Channel> {
        when {
            it.isMalayalam() -> 0
            it.isIndian() -> 1
            it.languages.contains(ENGLISH) -> 2
            else -> 3
        }
    }.then(byName)

    private val malayalamOrder = compareBy<Channel> { c ->
        val i = MALAYALAM_FIRST.indexOfFirst { c.searchKey.startsWith(it) }
        if (i < 0 || c.isNews() || c.isDevotional()) MALAYALAM_FIRST.size else i
    }.then(byFocus)

    fun organize(all: List<Channel>, updatedAt: Long): Catalog {
        val channels = all.sortedWith(byName)
        val indian = channels.filter { it.isIndian() }
        val malayalam = channels.filter { it.isMalayalam() }

        val home = ArrayList<ChannelGroup>()
        fun row(key: String, title: String, list: List<Channel>, section: String? = null, preview: Int = 24) {
            if (list.isNotEmpty()) home += ChannelGroup("home:$key", title, list, section = section, preview = preview)
        }

        // 1. Malayalam, entertainment first.
        row("ml", "Malayalam", malayalam.filter { !it.isNews() && !it.isDevotional() }.sortedWith(malayalamOrder), preview = 60)
        row("ml-news", "Malayalam news", malayalam.filter { it.isNews() }.sortedWith(byName))
        row("ml-devotional", "Malayalam devotional", malayalam.filter { it.isDevotional() && !it.isNews() }.sortedWith(byName))

        // 2. The rest of India.
        row("in-movies", "Movies", indian.filter { "Movies" in it.categories }.sortedWith(closeToHome), SECTION_INDIA)
        row("in-music", "Music", indian.filter { "Music" in it.categories }.sortedWith(closeToHome), SECTION_INDIA)
        row("in-entertainment", "Entertainment", indian.filter { c -> c.categories.any { it in ENTERTAINMENT_SET } }.sortedWith(closeToHome), SECTION_INDIA)
        val indianLanguages = indian.flatMap { it.languages }.groupingBy { it }.eachCount()
            .filter { it.value >= 10 && it.key != MALAYALAM && it.key != ENGLISH }
            .entries.sortedByDescending { it.value }.map { it.key }
        for (language in indianLanguages) {
            row("lang:$language", language, channels.filter { language in it.languages }.sortedWith(indiaThenFocus))
        }
        row("in-news", "News", indian.filter { it.isNews() }.sortedWith(closeToHome), SECTION_INDIA)
        row("in-devotional", "Devotional", indian.filter { it.isDevotional() }.sortedWith(closeToHome), SECTION_INDIA)
        row("in-all", "Every channel", indian.sortedWith(byFocus), SECTION_INDIA)

        // 3. Everything else, by category.
        val categoryNames = channels.flatMap { it.categories }.toSet()
        val orderedCategories = CATEGORY_ORDER.filter { it in categoryNames } + (categoryNames - CATEGORY_ORDER.toSet()).sorted()
        val abroad = channels.filter { !it.isIndian() }
        for (category in orderedCategories) {
            row("cat:$category", categoryTitle(category), abroad.filter { category in it.categories }.sortedWith(closeToHome), SECTION_WORLD)
        }
        row("uncategorised", UNCATEGORISED, abroad.filter { it.categories.isEmpty() }.sortedWith(closeToHome), SECTION_WORLD)

        // Browse: every category, language and country, each with Malayalam and Indian channels first.
        val categories = ArrayList<ChannelGroup>()
        for (category in orderedCategories) {
            categories += ChannelGroup("cat:$category", categoryTitle(category), channels.filter { category in it.categories }.sortedWith(closeToHome))
        }
        channels.filter { it.categories.isEmpty() }.takeIf { it.isNotEmpty() }?.let {
            categories += ChannelGroup("cat:", UNCATEGORISED, it.sortedWith(closeToHome))
        }

        val byLanguage = HashMap<String, MutableList<Channel>>()
        for (c in channels) for (l in c.languages) byLanguage.getOrPut(l) { ArrayList() }.add(c)
        val languageOrder = compareBy<String> { if (it == MALAYALAM) 0 else if ((indianLanguages.indexOf(it)) >= 0) 1 else 2 }
            .thenBy { indianLanguages.indexOf(it) }.thenByDescending { byLanguage.getValue(it).size }.thenBy { it }
        val languages = byLanguage.keys.sortedWith(languageOrder).map { l ->
            ChannelGroup("lang:$l", l, byLanguage.getValue(l).sortedWith(indiaThenFocus))
        }

        val byCountry = HashMap<String, MutableList<Channel>>()
        for (c in channels) byCountry.getOrPut(c.country) { ArrayList() }.add(c)
        val countries = byCountry.entries
            .map { (code, list) -> ChannelGroup("country:$code", countryName(code), list.sortedWith(byFocus), badge = flag(code)) }
            .sortedWith(compareBy<ChannelGroup> { if (it.key == "country:$INDIA") 0 else if (it.key == "country:") 2 else 1 }.thenBy { it.title })

        return Catalog(channels, home, categories, languages, countries, updatedAt)
    }
}
