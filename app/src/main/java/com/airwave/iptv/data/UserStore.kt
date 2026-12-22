package com.airwave.iptv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Favourites and recently watched channels, kept on the device as lists of channel ids. */
object UserStore {
    private const val MAX_RECENTS = 20
    private lateinit var prefs: SharedPreferences

    private val _favourites = MutableStateFlow<List<String>>(emptyList())
    private val _recents = MutableStateFlow<List<String>>(emptyList())
    val favourites: StateFlow<List<String>> = _favourites
    val recents: StateFlow<List<String>> = _recents

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("user", Context.MODE_PRIVATE)
        _favourites.value = load("favourites")
        _recents.value = load("recents")
    }

    fun isFavourite(id: String) = id in _favourites.value

    /** Returns true when the channel is a favourite after the call. */
    fun toggleFavourite(id: String): Boolean {
        val now = !isFavourite(id)
        _favourites.value = if (now) listOf(id) + _favourites.value else _favourites.value - id
        save("favourites", _favourites.value)
        return now
    }

    fun addRecent(id: String) {
        if (_recents.value.firstOrNull() == id) return
        _recents.value = (listOf(id) + (_recents.value - id)).take(MAX_RECENTS)
        save("recents", _recents.value)
    }

    private fun load(key: String): List<String> =
        prefs.getString(key, null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()

    private fun save(key: String, ids: List<String>) {
        prefs.edit().putString(key, ids.joinToString("\n")).apply()
    }
}
