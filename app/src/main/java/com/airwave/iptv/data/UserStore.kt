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

    private val _taste = MutableStateFlow(Taste())
    /** What the catalogue is built around. Changes whenever a choice that reshapes the lists changes. */
    val taste: StateFlow<Taste> = _taste

    fun init(context: Context) {
        if (!::prefs.isInitialized) reload(context)
    }

    /** Reads everything again from what is saved. The app does this once; tests do it to start clean. */
    fun reload(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("user", Context.MODE_PRIVATE)
        _favourites.value = load("favourites")
        _recents.value = load("recents")
        // Absent means "never chosen": the project's defaults. Empty means the viewer chose none.
        language = prefs.getString("homeLanguage", CatalogBuilder.MALAYALAM)?.ifEmpty { null }
        country = prefs.getString("homeCountry", CatalogBuilder.INDIA)?.ifEmpty { null }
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
        val cutoff = clock() - BROKEN_FOR_MS
        failedAt = load("failed").mapNotNull { line ->
            val tab = line.indexOf('\t')
            val time = if (tab > 0) line.substring(0, tab).toLongOrNull() else null
            if (time != null && time > cutoff) line.substring(tab + 1) to time else null
        }.toMap()
        _broken.value = failedAt.keys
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
        if (id !in failedAt) return
        failedAt = failedAt - id
        saveFailed()
    }

    fun forgetBroken() {
        failedAt = emptyMap()
        saveFailed()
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

    private fun saveFailed() {
        _broken.value = failedAt.keys
        save("failed", failedAt.map { "${it.value}\t${it.key}" })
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
}
