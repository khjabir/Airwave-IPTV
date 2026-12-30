package com.airwave.iptv.data

import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicIntegerArray

/**
 * Puts a channel's links in the order worth trying: sharpest picture first, dead links last.
 *
 * The list often carries several links per channel and does not say reliably which is best,
 * or which still works. So just before playing, each link's playlist (a small text file) is
 * fetched in parallel and read for the picture sizes it offers. This costs a fraction of a
 * second once; the answer is remembered for a while. Playback does not wait for slow links
 * once an HD one has answered.
 */
object LinkProbe {
    const val DEAD = 0
    const val SLOW = 1
    /** Answers, but does not say its picture size. Assumed to be ordinary standard definition. */
    const val UNKNOWN = 600

    /** Longest any single link is given to answer. */
    private const val BUDGET_MS = 2_200L
    /** If an HD link has answered by now, start playing and stop waiting for the stragglers. */
    private const val SOON_MS = 900L
    private const val HD = 720
    private const val REMEMBER_MS = 20 * 60 * 1000L
    private const val PENDING = -1

    private class Remembered(val at: Long, val urls: List<String>)
    private val remembered = LruCache<String, Remembered>(300)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client: OkHttpClient by lazy {
        Repo.http.newBuilder()
            .callTimeout(BUDGET_MS, TimeUnit.MILLISECONDS)
            .connectTimeout(BUDGET_MS, TimeUnit.MILLISECONDS)
            .readTimeout(BUDGET_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    suspend fun rank(channel: Channel): List<Stream> {
        val streams = channel.streams
        if (streams.size < 2) return streams
        val now = System.currentTimeMillis()
        remembered.get(channel.id)?.takeIf { now - it.at < REMEMBER_MS }?.let { saved ->
            val byUrl = streams.associateBy { it.url }
            val again = saved.urls.mapNotNull { byUrl[it] }
            if (again.size == streams.size) return again
        }
        val scores = AtomicIntegerArray(IntArray(streams.size) { PENDING })
        fun snapshot() = List(streams.size) { i -> scores.get(i).let { if (it == PENDING) SLOW else it } }
        val checks = streams.mapIndexed { i, stream -> scope.launch { scores.set(i, score(stream)) } }
        // Runs to the end even if playback has already started, so next time the full answer is on hand.
        val all = scope.launch {
            checks.joinAll()
            val final = snapshot()
            // A moment with no network should not be remembered as "every link is dead".
            if (final.any { it > SLOW }) remembered.put(channel.id, Remembered(System.currentTimeMillis(), order(streams, final).map { it.url }))
        }
        withTimeoutOrNull(SOON_MS) { all.join() }
        if (!all.isCompleted && snapshot().none { it >= HD }) withTimeoutOrNull(BUDGET_MS - SOON_MS + 200) { all.join() }
        return order(streams, snapshot())
    }

    /** Highest score first; equal scores keep the list's own order. */
    fun order(streams: List<Stream>, scores: List<Int>): List<Stream> =
        streams.indices.sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it }).map { streams[it] }

    /** Longer than before playing: nobody is waiting, and a slow link must not be taken for a dead one. */
    private val patient: OkHttpClient by lazy {
        Repo.http.newBuilder().callTimeout(9, TimeUnit.SECONDS).connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    }

    /**
     * Whether a channel can play here as far as its playlists tell: true when one of its links
     * answers, false when every one refuses, null when some were merely slow.
     */
    fun answers(channel: Channel): Boolean? {
        var slow = false
        for (stream in channel.streams) when (score(stream, patient)) { DEAD -> {}; SLOW -> slow = true; else -> return true }
        return if (slow) null else false
    }

    private fun score(stream: Stream, client: OkHttpClient = this.client): Int = try {
        val request = Request.Builder().url(stream.url).apply {
            stream.userAgent?.let { header("User-Agent", it) }
            stream.referrer?.let { header("Referer", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            val type = response.header("Content-Type").orEmpty().lowercase()
            when {
                !response.isSuccessful -> DEAD
                // A raw video or audio feed: alive, but there is no playlist to read.
                type.startsWith("video/") || type.startsWith("audio/") && !type.contains("mpegurl") -> UNKNOWN
                else -> {
                    val source = response.body.source()
                    source.request(64 * 1024)
                    scoreOf(source.buffer.snapshot().utf8())
                }
            }
        }
    } catch (e: InterruptedIOException) {
        SLOW
    } catch (e: Exception) {
        DEAD
    }

    private val HLS_SIZE = Regex("""RESOLUTION=\d+x(\d+)""")
    private val DASH_SIZE = Regex("""\bheight="(\d+)"""")

    /** Reads a playlist's text: its tallest picture, [UNKNOWN] if it doesn't say, [DEAD] if it is an error page. */
    fun scoreOf(text: String): Int {
        val heights = when {
            text.contains("#EXTM3U") -> HLS_SIZE.findAll(text)
            text.contains("<MPD") -> DASH_SIZE.findAll(text)
            text.contains("<html", ignoreCase = true) -> return DEAD
            else -> return UNKNOWN
        }.mapNotNull { it.groupValues[1].toIntOrNull() }
        return heights.maxOrNull()?.coerceAtLeast(SLOW + 1) ?: UNKNOWN
    }
}
