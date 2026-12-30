package com.airwave.iptv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RepoState(
    /** Null only until the first list has been loaded or downloaded. */
    val catalog: Catalog? = null,
    val refreshing: Boolean = false,
    /** Set when the last update failed; the previous list stays in use. */
    val error: String? = null,
    /** Every category in the list, hidden ones included, for Settings. */
    val categories: List<String> = emptyList(),
    /** How the viewer's own playlists fared, by [OwnList.id]. A list that is not here yet is still on its way. */
    val lists: Map<String, OwnResult> = emptyMap(),
)

/**
 * Keeps the channel list in step with iptv-org.
 *
 * On start it shows the list saved on the device, then asks iptv-org whether anything changed
 * (at most every [STALE_AFTER_MS]). The server answers "unchanged" cheaply, so this costs almost
 * nothing on days without edits and picks up new or repaired links on the days there are some.
 */
object Repo {
    /** The published lists. Change these to point the app at a different playlist. */
    const val PLAYLIST_URL = "https://iptv-org.github.io/iptv/index.m3u"
    const val LANGUAGES_URL = "https://iptv-org.github.io/iptv/index.language.m3u"
    const val STREAMS_URL = "https://iptv-org.github.io/api/streams.json"

    /**
     * Optional. The address of your own extra_channels.json (for example the raw file in your GitHub
     * repository). When set, the app follows it like the lists above, so you can add a link or hide a
     * channel without rebuilding the app. Left empty, the copy built into the app is used.
     */
    const val EXTRAS_URL = ""

    private const val STALE_AFTER_MS = 6 * 60 * 60 * 1000L
    /** A list checked this recently is the latest there is: one more channel that will not play is no reason to ask again. */
    private const val FRESH_ENOUGH_MS = 10 * 60 * 1000L
    private const val MIN_CHANNELS = 300

    private val _state = MutableStateFlow(RepoState())
    val state: StateFlow<RepoState> = _state

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context
    private var started = false
    private var extras = Extras.NONE
    /** The list as downloaded, before extras are laid over it. */
    private var listed: List<Channel> = emptyList()
    private var listedAt = 0L
    private var own: Map<OwnList, List<Channel>> = emptyMap()

    fun init(context: Context) {
        if (started) return
        started = true
        dir = File(context.filesDir, "lists").apply { mkdirs() }
        prefs = context.getSharedPreferences("lists", Context.MODE_PRIVATE)
        appContext = context.applicationContext
        scope.launch {
            extras = Extras.load(appContext, File(dir, "extras.json"))
            lock.withLock { readOwnFromDevice() }
            CatalogCache.read(File(dir, "catalog.bin"))?.let { (channels, at) ->
                if (channels.size >= MIN_CHANNELS) publish(channels, at)
            }
            update(force = false)
        }
        // Choosing another home language, hiding a category and the like reshape the lists at once.
        scope.launch {
            UserStore.taste.drop(1).collect { lock.withLock { if (listed.isNotEmpty()) publish(listed, listedAt) } }
        }
        scope.launch {
            UserStore.lists.drop(1).collect { lock.withLock { updateOwn(force = false) } }
        }
    }

    private fun publish(channels: List<Channel>, at: Long) {
        listed = channels
        listedAt = at
        val complete = CatalogBuilder.applyExtras(channels, extras)
        _state.update { it.copy(catalog = CatalogBuilder.organize(complete, at, UserStore.taste.value, own.toList()), categories = CatalogBuilder.categoriesIn(complete)) }
    }

    /** Called whenever the app comes to the front: checks only if the last check is old. */
    fun refreshIfStale() {
        if (started) scope.launch { update(force = false) }
    }

    /** Checks iptv-org now. Safe to call from anywhere; overlapping calls run one after another. */
    fun refresh() {
        scope.launch { update(force = true) }
    }

    /** What [latest] found: the channel as the list has it now, and whether the list really is the latest. */
    class Latest(val channel: Channel?, val checked: Boolean)

    /**
     * For a channel that will not play. The list on the device can be hours old, and links are
     * repaired upstream every day: this makes sure the list is the latest (asking iptv-org now,
     * unless it was asked in the last few minutes) and gives the channel as it stands there.
     * The player then tries whatever link it has not tried yet.
     */
    suspend fun latest(channel: Channel): Latest {
        if (!started) return Latest(null, false)
        return withContext(Dispatchers.IO) {
            val fresh = { System.currentTimeMillis() - prefs.getLong("checked", 0) < FRESH_ENOUGH_MS }
            if (!fresh()) update(force = true) // (an unchanged list answers in a few hundred bytes)
            Latest(asListedNow(channel, _state.value.catalog), fresh())
        }
    }

    /**
     * The same channel in a newer list. Channels are followed by their iptv-org id. One the list
     * gives no id is known by its address, which is the very thing that changes when a link is
     * repaired, so such a channel is found again by its name and country, if exactly one has them.
     */
    fun asListedNow(channel: Channel, catalog: Catalog?): Channel? {
        if (catalog == null) return null
        catalog.channel(channel.id)?.let { return it }
        if (!channel.id.startsWith("u:")) return null
        return (catalog.channels + catalog.adult).filter { it.name.equals(channel.name, ignoreCase = true) && it.country == channel.country }.singleOrNull()
    }

    private suspend fun update(force: Boolean): Unit = lock.withLock {
        val have = _state.value.catalog != null
        val now = System.currentTimeMillis()
        updateOwn(force)
        if (!force && have && now - prefs.getLong("checked", 0) < STALE_AFTER_MS) return@withLock
        _state.update { it.copy(refreshing = true, error = null) }
        try {
            val playlistChanged = fetch(PLAYLIST_URL, "index.m3u")
            // The two extras add languages and backup streams. The app works without them.
            val languagesChanged = runCatching { fetch(LANGUAGES_URL, "languages.m3u") }.getOrDefault(false)
            val streamsChanged = runCatching { fetch(STREAMS_URL, "streams.json") }.getOrDefault(false)
            val extrasChanged = EXTRAS_URL.isNotEmpty() && runCatching { fetch(EXTRAS_URL, "extras.json", minBytes = 2) }.getOrDefault(false)
            if (extrasChanged) extras = Extras.load(appContext, File(dir, "extras.json"))
            if (!have || playlistChanged || languagesChanged || streamsChanged) {
                val channels = buildFromFiles()
                if (channels.size < MIN_CHANNELS) throw IOException("The downloaded list looks incomplete")
                CatalogCache.write(File(dir, "catalog.bin"), channels, now)
                publish(channels, now)
            } else {
                publish(listed, now)
                CatalogCache.write(File(dir, "catalog.bin"), listed, now)
            }
            prefs.edit().putLong("checked", now).apply()
            _state.update { it.copy(refreshing = false, error = null) }
        } catch (e: Exception) {
            _state.update {
                it.copy(refreshing = false, error = "Couldn't reach the channel list. Check the internet connection and try again.")
            }
        }
    }

    // ------------------------------------------------- the viewer's playlists

    private fun fileOf(list: OwnList) = "own-${list.id}.m3u"

    private fun readOwn(list: OwnList): List<Channel>? = File(dir, fileOf(list)).takeIf { it.isFile }
        ?.let { f -> runCatching { f.bufferedReader().use { OwnLists.parse(list, it) } }.getOrNull() }

    private fun readOwnFromDevice() {
        val found = LinkedHashMap<OwnList, List<Channel>>()
        val results = HashMap<String, OwnResult>()
        for (list in UserStore.lists.value) readOwn(list)?.let {
            found[list] = it
            results[list.id] = OwnResult(it.size, prefs.getLong("ownAt:${list.id}", 0))
        }
        own = found
        _state.update { it.copy(lists = results) }
    }

    /** Fetches the viewer's playlists that are new or old enough to ask for again, and drops the files of removed ones. */
    private fun updateOwn(force: Boolean) {
        val lists = UserStore.lists.value
        val now = System.currentTimeMillis()
        val found = LinkedHashMap<OwnList, List<Channel>>()
        val results = HashMap(_state.value.lists)
        var changed = lists != own.keys.toList()
        for (list in lists) {
            val have = own.entries.firstOrNull { it.key.id == list.id }?.value ?: readOwn(list)
            val at = prefs.getLong("ownAt:${list.id}", 0)
            if (have != null && !force && now - at < STALE_AFTER_MS) { found[list] = have; results[list.id] = OwnResult(have.size, at); continue }
            try {
                val new = fetch(list.url, fileOf(list), minBytes = 8)
                val channels = if (new || have == null) readOwn(list).orEmpty() else have
                if (channels.isEmpty()) throw IOException("no channels")
                prefs.edit().putLong("ownAt:${list.id}", now).apply()
                found[list] = channels
                results[list.id] = OwnResult(channels.size, now)
                if (new) changed = true
            } catch (e: Exception) {
                // A playlist read before goes on being used; a new one that can't be read says why.
                if (have != null) found[list] = have else File(dir, fileOf(list)).delete()
                if (e.message == "no channels") prefs.edit().remove("etag:${fileOf(list)}").apply()
                results[list.id] = OwnResult(have?.size ?: 0, at, if (e.message == "no channels") "This link gave no channels. It should lead to an M3U playlist." else "This link couldn't be read. Check it, and the internet connection.")
            }
            _state.update { it.copy(lists = HashMap(results)) }
        }
        val keep = lists.mapTo(HashSet()) { it.id }
        for (gone in results.keys - keep) {
            File(dir, "own-$gone.m3u").delete()
            prefs.edit().remove("ownAt:$gone").remove("etag:own-$gone.m3u").apply()
        }
        results.keys.retainAll(keep)
        own = found
        _state.update { it.copy(lists = results) }
        if (changed && listed.isNotEmpty()) publish(listed, listedAt)
    }

    /** Downloads [url] into [name] unless the server says our copy is current. Returns true when the file changed. */
    private fun fetch(url: String, name: String, minBytes: Int = 1024): Boolean {
        val file = File(dir, name)
        val etag = prefs.getString("etag:$name", null)
        val request = Request.Builder().url(url).apply {
            if (etag != null && file.isFile) header("If-None-Match", etag)
        }.build()
        http.newCall(request).execute().use { response ->
            if (response.code == 304) return false
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $name")
            val body = response.body
            val tmp = File(dir, "$name.tmp")
            tmp.outputStream().use { out -> body.byteStream().copyTo(out, 1 shl 16) }
            if (tmp.length() < minBytes) { tmp.delete(); throw IOException("$name is too small to be real") }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            prefs.edit().putString("etag:$name", response.header("ETag")).apply()
            return true
        }
    }

    private fun buildFromFiles(): List<Channel> = buildFrom(
        File(dir, "index.m3u"),
        File(dir, "languages.m3u").takeIf { it.isFile },
        File(dir, "streams.json").takeIf { it.isFile },
    )

    /** Pure function of the three downloaded files; also what the tests run against real data. */
    fun buildFrom(playlist: File, languageIndex: File?, streamsJson: File?): List<Channel> {
        val main = ArrayList<M3uEntry>(16_000)
        playlist.bufferedReader().use { r -> M3uParser.parse(r) { main += it } }

        val languages = HashMap<String, MutableList<String>>()
        if (languageIndex != null) try {
            languageIndex.bufferedReader().use { r ->
                M3uParser.parse(r) { e ->
                    if (e.group.isNotEmpty() && !e.group.equals("Undefined", true)) {
                        val name = CatalogBuilder.languageName(e.group)
                        val list = languages.getOrPut(e.url) { ArrayList(1) }
                        if (name !in list) list += name
                    }
                }
            }
        } catch (_: Exception) {
            languages.clear() // carry on without languages rather than with half of them
        }

        val records = ArrayList<StreamRecord>(24_000)
        if (streamsJson != null) runCatching {
            streamsJson.bufferedReader().use { r -> StreamsJson.parse(r) { records += it } }
        }.onFailure { records.clear() }

        return CatalogBuilder.merge(main, languages, records)
    }
}
