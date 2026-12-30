package com.airwave.iptv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the app is dressed. The words shown for each live with the screens, in ui/Theme.kt. */
enum class Look { Black, Glass, Backwater } // in the order Settings lists them; the first is what a fresh install wears

/** What to do when the viewer leaves the player on a phone. */
enum class Leave(val title: String, val detail: String) {
    Window("Small window", "The picture keeps playing in a corner"),
    Sound("Keep the sound", "Playback carries on with controls in the notification"),
    Stop("Stop", "Playback ends"),
}

/**
 * Everything the viewer has chosen, kept on the device: favourites, what was watched, what Home is
 * built around, what is hidden, and which channels did not play here lately.
 */
object UserStore {
    private const val MAX_RECENTS = 20
    /** A channel that failed is treated as broken for this long, then given another chance. */
    const val BROKEN_FOR_MS = 3 * 24 * 60 * 60 * 1000L
    /** One that only the background check found dead is given another chance sooner. */
    const val DEAD_FOR_MS = 24 * 60 * 60 * 1000L
    private lateinit var prefs: SharedPreferences
    /** The time, as a function so tests can move it. */
    internal var clock: () -> Long = System::currentTimeMillis

    private val _favourites = MutableStateFlow<List<String>>(emptyList())
    private val _recents = MutableStateFlow<List<String>>(emptyList())
    val favourites: StateFlow<List<String>> = _favourites
    val recents: StateFlow<List<String>> = _recents

    private var language: String? = CatalogBuilder.MALAYALAM
    private var country: String? = CatalogBuilder.INDIA
    private val _hiddenChannels = MutableStateFlow<Set<String>>(emptySet())
    private val _hiddenCategories = MutableStateFlow<Set<String>>(emptySet())
    val hiddenChannels: StateFlow<Set<String>> = _hiddenChannels
    val hiddenCategories: StateFlow<Set<String>> = _hiddenCategories

    private var failedAt: Map<String, Long> = emptyMap()
    private val _broken = MutableStateFlow<Set<String>>(emptySet())
    private val _hideBroken = MutableStateFlow(false)
    /** Channels that did not play on this device in the last few days. */
    val broken: StateFlow<Set<String>> = _broken
    val hideBroken: StateFlow<Boolean> = _hideBroken

    private val _leave = MutableStateFlow(Leave.Window)
    val leave: StateFlow<Leave> = _leave

    private val _look = MutableStateFlow(Look.Black)
    val look: StateFlow<Look> = _look
    /** Movement between screens and under the highlight. Off keeps only what is needed to follow along. */
    private val _motion = MutableStateFlow(true)
    val motion: StateFlow<Boolean> = _motion

    private val _guide = MutableStateFlow(true)
    /** Whether the player shows what is on now and next, where a public programme guide knows. */
    val guide: StateFlow<Boolean> = _guide

    private val _early = MutableStateFlow(true)
    /** Whether channels are tried in the background, so dead ones are faint before anyone picks them. */
    val checksEarly: StateFlow<Boolean> = _early
    private var deadAt: Map<String, Long> = emptyMap()

    private val _resume = MutableStateFlow(false)
    /** Open on the channel watched last instead of on Home. */
    val resumes: StateFlow<Boolean> = _resume

    private val _tongue = MutableStateFlow("")
    /** The language of the menus: a code from [Words.TONGUES], or "" for the device's own. */
    val tongue: StateFlow<String> = _tongue

    private val _lists = MutableStateFlow<List<OwnList>>(emptyList())
    /** Playlists the viewer added by their links. */
    val lists: StateFlow<List<OwnList>> = _lists

    private val _taste = MutableStateFlow(Taste())
    /** What the catalogue is built around. Changes whenever a choice that reshapes the lists changes. */
    val taste: StateFlow<Taste> = _taste

    private val _welcoming = MutableStateFlow(false)
    /** Whether the welcome step is due: on a first install, until its Start button is pressed. */
    val welcoming: StateFlow<Boolean> = _welcoming

    fun init(context: Context) {
        if (!::prefs.isInitialized) { reload(context); greet(context) }
    }

    /** Someone who has just installed the app is asked what Home should open on. Someone who updates it has a Home already. */
    fun greet(context: Context) {
        if (!prefs.contains(WELCOMED) && prefs.all.isEmpty() && justInstalled(context)) prefs.edit().putBoolean(WELCOMED, false).apply()
        _welcoming.value = !prefs.getBoolean(WELCOMED, true)
    }

    fun welcomed() {
        prefs.edit().putBoolean(WELCOMED, true).apply()
        _welcoming.value = false
    }

    private fun justInstalled(context: Context) = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }
    }.getOrDefault(false)

    /** Reads everything again from what is saved. The app does this once; tests do it to start clean. */
    fun reload(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("user", Context.MODE_PRIVATE)
        _favourites.value = load("favourites")
        _recents.value = load("recents")
        // Absent means "never chosen": the project's defaults. Empty means the viewer chose none.
        language = prefs.getString("homeLanguage", Taste().language)?.ifEmpty { null }
        country = prefs.getString("homeCountry", Taste().country)?.ifEmpty { null }
        _hiddenChannels.value = load("hiddenChannels").toSet()
        _hiddenCategories.value = load("hiddenCategories").map { if (it == NO_CATEGORY_SAVED) Taste.NO_CATEGORY else it }.toSet()
        _hideBroken.value = prefs.getBoolean("hideBroken", false)
        _leave.value = Leave.entries.firstOrNull { it.name == prefs.getString("leave", null) } ?: Leave.Window
        // Devices Android itself calls low on memory start with fewer animations.
        val modest = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice
        }.getOrDefault(false)
        _look.value = Look.entries.firstOrNull { it.name == prefs.getString("look", null) } ?: Look.Black
        _motion.value = prefs.getBoolean("motion", !modest)
        _guide.value = prefs.getBoolean("guide", true)
        _early.value = prefs.getBoolean("checksEarly", true)
        _resume.value = prefs.getBoolean("resume", false)
        _tongue.value = prefs.getString("tongue", "").orEmpty()
        _lists.value = load("lists").mapNotNull(OwnList::read)
        failedAt = loadTimes("failed", BROKEN_FOR_MS)
        deadAt = loadTimes("dead", DEAD_FOR_MS)
        _broken.value = failedAt.keys + deadAt.keys
        Pin.load(prefs)
        publishTaste()
    }

    // ----------------------------------------------- favourites and recents

    fun isFavourite(id: String) = id in _favourites.value

    /** Returns true when the channel is a favourite after the call. */
    fun toggleFavourite(id: String): Boolean {
        val now = !isFavourite(id)
        _favourites.value = if (now) listOf(id) + _favourites.value else _favourites.value - id
        save("favourites", _favourites.value)
        return now
    }

    /** Moves a favourite [by] places along the list (negative is towards the front). Returns its new place. */
    fun moveFavourite(id: String, by: Int): Int {
        val list = _favourites.value.toMutableList()
        val from = list.indexOf(id)
        if (from < 0) return -1
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to != from) {
            list.add(to, list.removeAt(from))
            _favourites.value = list
            save("favourites", list)
        }
        return to
    }

    fun addRecent(id: String) {
        if (_recents.value.firstOrNull() == id) return
        _recents.value = (listOf(id) + (_recents.value - id)).take(MAX_RECENTS)
        save("recents", _recents.value)
    }

    fun clearRecents() {
        _recents.value = emptyList()
        save("recents", emptyList())
    }

    // ------------------------------------------------- what Home is built on

    fun setHome(language: String?, country: String?) {
        this.language = language
        this.country = country
        prefs.edit().putString("homeLanguage", language.orEmpty()).putString("homeCountry", country.orEmpty()).apply()
        publishTaste()
    }

    val homeLanguage: String? get() = language
    val homeCountry: String? get() = country

    fun setChannelHidden(id: String, hidden: Boolean) {
        _hiddenChannels.value = if (hidden) _hiddenChannels.value + id else _hiddenChannels.value - id
        save("hiddenChannels", _hiddenChannels.value.toList())
        publishTaste()
    }

    fun setCategoryHidden(category: String, hidden: Boolean) {
        _hiddenCategories.value = if (hidden) _hiddenCategories.value + category else _hiddenCategories.value - category
        save("hiddenCategories", _hiddenCategories.value.map { if (it == Taste.NO_CATEGORY) NO_CATEGORY_SAVED else it })
        publishTaste()
    }

    // ------------------------------------------------ channels that failed

    /** Every link of this channel failed just now. */
    fun markFailed(id: String) {
        failedAt = failedAt + (id to clock())
        saveFailed()
    }

    /** It played, so whatever was wrong is over. */
    fun markWorking(id: String) {
        if (id !in failedAt && id !in deadAt) return
        failedAt = failedAt - id
        deadAt = deadAt - id
        saveFailed()
    }

    /**
     * What the background check found. A channel that answers loses only the mark an earlier check
     * gave it: one that failed while someone was watching keeps that mark until it plays.
     */
    fun noteChecked(dead: Collection<String>, alive: Collection<String>) {
        val now = clock()
        val next = (deadAt - alive.toSet()) + dead.associateWith { now }
        if (next == deadAt) return
        deadAt = next
        saveFailed()
    }

    fun forgetBroken() {
        failedAt = emptyMap()
        deadAt = emptyMap()
        saveFailed()
    }

    fun setChecksEarly(on: Boolean) {
        _early.value = on
        prefs.edit().putBoolean("checksEarly", on).apply()
        if (!on && deadAt.isNotEmpty()) { deadAt = emptyMap(); saveFailed() }
    }

    fun setResumes(on: Boolean) {
        _resume.value = on
        prefs.edit().putBoolean("resume", on).apply()
    }

    fun setTongue(code: String) {
        _tongue.value = code
        prefs.edit().putString("tongue", code).apply()
    }

    // ------------------------------------------------- the viewer's playlists

    /** Adds a playlist, or renames the one that already has this link. */
    fun addList(list: OwnList) {
        val had = _lists.value.any { it.id == list.id }
        _lists.value = if (had) _lists.value.map { if (it.id == list.id) list else it } else _lists.value + list
        save("lists", _lists.value.map(OwnList::line))
    }

    fun removeList(id: String) {
        _lists.value = _lists.value.filter { it.id != id }
        save("lists", _lists.value.map(OwnList::line))
    }

    // ------------------------------------------- arriving from another device

    /** Takes over another device's favourites: theirs first, in their order, then the ones only this device had. */
    fun mergeFavourites(theirs: List<String>) {
        _favourites.value = (theirs + _favourites.value).distinct()
        save("favourites", _favourites.value)
    }

    fun mergeHidden(channels: Collection<String>, categories: Collection<String>) {
        _hiddenChannels.value = _hiddenChannels.value + channels
        _hiddenCategories.value = _hiddenCategories.value + categories
        save("hiddenChannels", _hiddenChannels.value.toList())
        save("hiddenCategories", _hiddenCategories.value.map { if (it == Taste.NO_CATEGORY) NO_CATEGORY_SAVED else it })
        publishTaste()
    }

    fun setHideBroken(on: Boolean) {
        _hideBroken.value = on
        prefs.edit().putBoolean("hideBroken", on).apply()
        publishTaste()
    }

    fun setLook(look: Look) {
        _look.value = look
        prefs.edit().putString("look", look.name).apply()
    }

    fun setMotion(on: Boolean) {
        _motion.value = on
        prefs.edit().putBoolean("motion", on).apply()
    }

    fun setGuide(on: Boolean) {
        _guide.value = on
        prefs.edit().putBoolean("guide", on).apply()
    }

    fun setLeave(mode: Leave) {
        _leave.value = mode
        prefs.edit().putString("leave", mode.name).apply()
    }

    private fun loadTimes(key: String, lasts: Long): Map<String, Long> {
        val cutoff = clock() - lasts
        return load(key).mapNotNull { line ->
            val tab = line.indexOf('\t')
            val time = if (tab > 0) line.substring(0, tab).toLongOrNull() else null
            if (time != null && time > cutoff) line.substring(tab + 1) to time else null
        }.toMap()
    }

    private fun saveFailed() {
        _broken.value = failedAt.keys + deadAt.keys
        save("failed", failedAt.map { "${it.value}\t${it.key}" })
        save("dead", deadAt.map { "${it.value}\t${it.key}" })
        if (_hideBroken.value) publishTaste()
    }

    /** Broken channels are only left out when asked for, and never a favourite: those stay, dimmed. */
    private fun publishTaste() {
        val gone = if (_hideBroken.value) _broken.value - _favourites.value.toSet() else emptySet()
        _taste.value = Taste(language, country, _hiddenChannels.value + gone, _hiddenCategories.value)
    }

    private fun load(key: String): List<String> =
        prefs.getString(key, null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()

    private fun save(key: String, ids: List<String>) {
        prefs.edit().putString(key, ids.joinToString("\n")).apply()
    }

    private const val NO_CATEGORY_SAVED = "-"
    private const val WELCOMED = "welcomed"
}
