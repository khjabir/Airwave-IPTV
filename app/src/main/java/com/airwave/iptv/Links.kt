package com.airwave.iptv

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/** Something asked of the app from outside it: a card on the TV's home screen, a voice assistant. */
sealed interface Ask {
    /** Play this channel. */
    data class Watch(val id: String) : Ask
    /** Play, or at least find, what these words name. */
    data class Find(val words: String) : Ask
}

object Asks {
    /** Waits here until the main screen has a channel list to answer it with. */
    val pending = MutableStateFlow<Ask?>(null)

    const val SCHEME = "airwave"
    fun watchUri(id: String): Uri = Uri.parse("$SCHEME://watch/${Uri.encode(id)}")
    val openUri: Uri = Uri.parse("$SCHEME://open")

    fun read(intent: Intent?): Ask? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == SCHEME && it.host == "watch" }?.lastPathSegment?.takeIf { it.isNotBlank() }?.let(Ask::Watch)
        PLAY_FROM_SEARCH, Intent.ACTION_SEARCH -> intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let(Ask::Find)
        else -> null
    }

    const val PLAY_FROM_SEARCH = "android.media.action.MEDIA_PLAY_FROM_SEARCH"
}

/**
 * The door for requests from outside. It has no screen of its own: it notes what was asked and
 * brings the main screen forward, closing a player that may be open on top of it.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Asks.read(intent)?.let { Asks.pending.value = it }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}

private val LEAD = listOf("play ", "watch ", "open ", "put on ", "tune to ", "tune in to ", "switch to ", "go to ", "show me ", "show ")
private val TAIL = listOf(" on airwave iptv", " on airwave", " in airwave iptv", " in airwave", " on tv", " please")

/** What was said with the command words taken off: "Play Asianet News on Airwave" becomes "asianet news". */
fun spokenName(said: String): String {
    var s = said.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?')
    var changed = true
    while (changed) {
        changed = false
        for (lead in LEAD) if (s.startsWith(lead)) { s = s.removePrefix(lead).trim(); changed = true }
        for (tail in TAIL) if (s.endsWith(tail)) { s = s.removeSuffix(tail).trim(); changed = true }
    }
    return s.removePrefix("the ").removeSuffix(" channel").trim()
}

/**
 * The channel a spoken name means, with the list to zap through, when one clearly fits: a channel
 * of exactly that name, or the only one the words match. Otherwise null, and Search shows the candidates.
 */
fun Catalog.spoken(name: String): Pair<List<Channel>, Int>? {
    val hits = search(name)
    if (hits.isEmpty()) return null
    val exact = hits.indexOfFirst { it.searchKey == name }
    return when {
        exact >= 0 -> hits to exact
        hits.size == 1 -> hits to 0
        else -> null
    }
}
