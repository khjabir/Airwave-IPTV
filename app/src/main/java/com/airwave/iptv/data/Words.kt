package com.airwave.iptv.data

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/**
 * The app's words in other languages.
 *
 * The code is written in English, and every sentence shown goes through [tr]. A language is one file,
 * web/tv/lang/<code>.json, that lists the English next to its translation; the website, the web app and
 * this app all read the same file. A sentence with no translation yet simply stays in English, so a
 * new language can be added a few lines at a time.
 */
object Words {
    class Tongue(val code: String, val name: String)
    /** What Settings offers. To add one, put its file in web/tv/lang and its name here and in web/tv/words.js. */
    val TONGUES = listOf(Tongue("en", "English"), Tongue("ml", "മലയാളം"))

    /** The language in use: a code from [TONGUES]. */
    var code by mutableStateOf("en")
        private set
    private var table by mutableStateOf<Map<String, String>>(emptyMap())
    val locale: Locale get() = if (code == "en") Locale.ENGLISH else Locale.forLanguageTag(code)

    /** [choice]: a code, or "" to follow the device's own language where there is a translation for it. */
    fun use(context: Context, choice: String) {
        val wanted = choice.ifEmpty { Resources.getSystem().configuration.locales.get(0)?.language ?: "en" }
        val next = TONGUES.firstOrNull { it.code == wanted }?.code ?: "en"
        if (next == code && (next == "en" || table.isNotEmpty())) return
        table = if (next == "en") emptyMap() else runCatching {
            read(context.assets.open("$next.json").bufferedReader().use { it.readText() })
        }.getOrDefault(emptyMap())
        code = next
    }

    fun read(json: String): Map<String, String> {
        val root = JSONObject(json)
        val out = HashMap<String, String>(root.length() * 2)
        for (key in root.keys()) root.optString(key).takeIf { it.isNotEmpty() }?.let { out[key] = it }
        return out
    }

    fun say(text: String, with: Array<out Any>): String {
        val said = table[text] ?: text
        if (with.isEmpty()) return said
        var out = said
        for (i in with.indices) out = out.replace("{$i}", with[i].toString())
        return out
    }

    // Languages and countries need no table: Android knows their names in every language it speaks.

    private val codesByName: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (c in Locale.getISOLanguages()) out.putIfAbsent(Locale.forLanguageTag(c).getDisplayLanguage(Locale.ENGLISH), c)
        out["Odia"] = "or"; out["Punjabi"] = "pa"
        out
    }

    /** "Malayalam", as the list names it, in the app's language. */
    fun language(name: String): String {
        if (code == "en") return name
        table[name]?.let { return it }
        val iso = codesByName[name] ?: return name
        return Locale.forLanguageTag(iso).getDisplayLanguage(locale).ifEmpty { name }
    }

    /** An ISO country code as a name in the app's language. */
    fun country(iso: String): String {
        if (iso.isEmpty()) return tr("Other")
        val name = runCatching { Locale.Builder().setRegion(iso).build().getDisplayCountry(locale) }.getOrDefault(iso)
        return if (name.isNullOrEmpty()) iso else name
    }
}

/** [text] in the app's language, with {0}, {1} and so on replaced by what follows. */
fun tr(text: String, vararg with: Any): String = Words.say(text, with)
