package com.airwave.iptv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * The countries and languages the welcome step offers. They come from a small file made from the channel
 * list (web/tv/shared/places.json, by scripts/make-places.mjs), so choosing works at once, while the list
 * itself is still on its way. The web app reads the same file.
 */
class Places(
    /** As the list names them, in English. */
    val languages: List<String>,
    /** ISO code to the languages of that country's channels, the most common first. */
    private val spoken: Map<String, List<String>>,
    /** What people type for a country instead of its name: AE to "UAE". */
    private val also: Map<String, String> = emptyMap(),
) {
    val countries: Collection<String> get() = spoken.keys

    fun shortNames(country: String): List<String> = listOfNotNull(country, also[country])

    /** The countries to show first: the one chosen, the one Airwave starts with, and the one this device is set to. */
    fun likelyCountries(chosen: String?, device: String? = Locale.getDefault().country): List<String> =
        listOfNotNull(chosen, Taste().country, device).filter { it in spoken }.distinct()

    /** The languages to show first: the one chosen, then those of [country]'s channels, the one Airwave starts with and this device's own. */
    fun likelyLanguages(chosen: String?, country: String?, device: String? = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)): List<String> {
        val known = languages.toHashSet()
        return (listOf(chosen) + spoken[country].orEmpty().take(8) + Taste().language + device).filterNotNull().filter { it in known }.distinct()
    }

    companion object {
        fun read(json: String): Places {
            val root = JSONObject(json)
            fun JSONArray.strings() = List(length()) { getString(it) }
            val countries = root.getJSONObject("countries")
            val also = root.getJSONObject("also")
            return Places(root.getJSONArray("languages").strings(), countries.keys().asSequence().associateWith { countries.getJSONArray(it).strings() }, also.keys().asSequence().associateWith(also::getString))
        }

        fun load(context: Context): Places = read(context.assets.open("places.json").bufferedReader().use { it.readText() })
    }
}
