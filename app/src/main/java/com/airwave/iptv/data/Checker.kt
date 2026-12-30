package com.airwave.iptv.data

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.util.Collections
import kotlin.coroutines.coroutineContext

/**
 * Tries channels before anyone picks them.
 *
 * Whether a link works depends on where you are: some answer only in their own country, some not on
 * every network. So the channels most likely to be picked (favourites, what was watched lately, the
 * first of each Home row) are asked from this very connection, quietly, while the app sits on its
 * menus. One whose every link refuses is drawn faint; one that answers again is drawn normally.
 *
 * It asks for a link's playlist only, a few kilobytes, never the video. It keeps off mobile data
 * unless told to go ahead, and stops the moment something plays.
 */
object Checker {
    private const val AT_ONCE = 6
    private const val SETTLE_MS = 6_000L             // the start of the app belongs to the screen, not to this
    private const val AGAIN_MS = 6 * 60 * 60 * 1000L // a channel that answered is asked again after this long
    private const val FROM_EACH_ROW = 12
    private const val ROWS = 14
    const val MOST = 220
    private const val REPORT_EVERY = 24

    /** While a check runs, and for its result. */
    class Progress(val done: Int, val of: Int, val dead: Int, val running: Boolean, val byHand: Boolean, val offline: Boolean = false)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val askedAt = Collections.synchronizedMap(HashMap<String, Long>())
    private var prefs: SharedPreferences? = null
    internal var clock: () -> Long = System::currentTimeMillis
    internal var settle = SETTLE_MS
    /** Whether any link of a channel answers: true, false, or null when it can't be told. */
    internal var ask: (Channel) -> Boolean? = LinkProbe::answers
    /** Whether the internet itself is there. */
    internal var online: () -> Boolean = {
        runCatching { Repo.http.newCall(Request.Builder().url(Repo.PLAYLIST_URL).head().build()).execute().use { it.code < 500 } }.getOrDefault(false)
    }

    /** When each channel was last asked is kept, so opening the app twice in an evening checks once. */
    fun init(context: Context) {
        val p = context.getSharedPreferences("checker", Context.MODE_PRIVATE)
        prefs = p
        val now = clock()
        for (line in p.getString("asked", "").orEmpty().split('\n')) {
            val at = line.substringBefore('\t').toLongOrNull() ?: continue
            if (now - at < AGAIN_MS) askedAt[line.substringAfter('\t')] = at
        }
    }

    private fun save() {
        val lines = synchronized(askedAt) { askedAt.entries.joinToString("\n") { "${it.value}\t${it.key}" } }
        prefs?.edit()?.putString("asked", lines)?.apply()
    }

    /** Which channels are worth trying, likeliest first. */
    fun candidates(catalog: Catalog, favourites: List<String>, recents: List<String>): List<Channel> {
        val out = LinkedHashSet<Channel>()
        for (id in favourites + recents) catalog.channel(id)?.let(out::add)
        for (row in catalog.home.take(ROWS)) row.channels.take(FROM_EACH_ROW).let(out::addAll)
        return out.filter { it.streams.isNotEmpty() && !it.adult }.take(MOST)
    }

    /** The menus are in front: carry on with whatever has not been tried lately. */
    fun menusInFront(context: Context) {
        if (!UserStore.checksEarly.value || job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            delay(settle)
            if (!unmetered(app)) return@launch
            run(byHand = false)
        }
    }

    /** Something plays, or the app was left. */
    fun rest() {
        job?.cancel()
        job = null
        _progress.value?.let { if (it.running) _progress.value = null }
    }

    /** "Check now" in Settings: everything again, whatever the network. */
    fun checkNow() {
        job?.cancel()
        askedAt.clear()
        job = scope.launch { run(byHand = true) }
    }

    internal suspend fun run(byHand: Boolean) {
        val catalog = Repo.state.first { it.catalog != null }.catalog!!
        check(candidates(catalog, UserStore.favourites.value, UserStore.recents.value), byHand)
    }

    internal suspend fun check(all: List<Channel>, byHand: Boolean) {
        val now = clock()
        val todo = all.filter { now - (askedAt[it.id] ?: 0L) > AGAIN_MS }
        if (todo.isEmpty()) return
        val gate = Semaphore(AT_ONCE)
        val dead = Collections.synchronizedList(ArrayList<String>())
        val alive = Collections.synchronizedList(ArrayList<String>())
        var done = 0
        var unsure = 0
        fun publish(running: Boolean, offline: Boolean = false) { _progress.value = Progress(done, todo.size, dead.size, running, byHand, offline) }
        publish(true)
        try {
            for (batch in todo.chunked(REPORT_EVERY)) {
                coroutineContext.ensureActive()
                val before = dead.size to alive.size
                kotlinx.coroutines.coroutineScope {
                    for (channel in batch) launch {
                        gate.withPermit {
                            if (!isActive) return@launch
                            val answer = kotlinx.coroutines.runInterruptible { ask(channel) }
                            when (answer) { true -> alive += channel.id; false -> dead += channel.id; null -> {} }
                            synchronized(gate) { done++; if (answer == null) unsure++ }
                            if (byHand) publish(true)
                        }
                    }
                }
                val died = dead.subList(before.first, dead.size).toList()
                val lives = alive.subList(before.second, alive.size).toList()
                // When next to nothing answers, it may be this network that is down, not the channels.
                if (lives.size * 5 < batch.size && !kotlinx.coroutines.runInterruptible { online() }) { publish(false, offline = true); return }
                val at = clock()
                for (id in lives + died) askedAt[id] = at
                save()
                UserStore.noteChecked(died, lives)
                if (!byHand) { publish(true); delay(400) } // a breath between batches
            }
            publish(false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (_progress.value?.running == true) _progress.value = null
            throw e
        }
    }

    internal fun forget() { askedAt.clear(); _progress.value = null }

    fun unmetered(context: Context): Boolean = runCatching {
        val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val can = network.getNetworkCapabilities(network.activeNetwork)
        can != null && can.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)
}
