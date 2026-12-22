package com.airwave.iptv.player

import android.content.Context
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.LinkProbe
import com.airwave.iptv.data.Stream
import com.airwave.iptv.data.UserStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Status { Loading, Playing, Failed }

/**
 * Everything the player screen shows and everything the remote can do to it.
 *
 * A channel may carry several streams. They are tried in order, so a dead first link falls
 * through to a backup without the viewer doing anything; only when all fail is an error shown.
 */
@OptIn(UnstableApi::class)
@Stable
class PlayerSession(
    private val context: Context,
    val queue: List<Channel>,
    startIndex: Int,
    /** Decides which of a channel's links to try first. Sharpest working link by default. */
    private val ranker: suspend (Channel) -> List<Stream> = { LinkProbe.rank(it) },
) {

    var index by mutableIntStateOf(startIndex.coerceIn(0, queue.size - 1))
        private set
    val channel: Channel get() = queue[index]

    var status by mutableStateOf(Status.Loading)
        private set
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var hasPicture by mutableStateOf(true)
        private set
    var fill by mutableStateOf(false)
    var panelVisible by mutableStateOf(false)
        private set
    var bannerVisible by mutableStateOf(true)
        private set

    /** Changes on every key press or tap, so the screen can restart its hide timers. */
    var activity by mutableIntStateOf(0)
        private set

    private val scope = MainScope()
    private var loadJob: Job? = null
    private var watchdog: Job? = null
    private var links: List<Stream> = emptyList()
    private var streamIndex = 0
    private var forcedHls = false
    private var playedOnce = false
    private var retriedAfterPlaying = false
    private val defaultUserAgent = Util.getUserAgent(context, "AirwaveIPTV")

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    watchdog?.cancel()
                    status = Status.Playing
                    if (!playedOnce) {
                        playedOnce = true
                        UserStore.addRecent(channel.id)
                    }
                }
                Player.STATE_BUFFERING -> if (status != Status.Failed) status = Status.Loading
                Player.STATE_ENDED -> onFailure(null)
                else -> Unit
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            hasPicture = tracks.groups.isEmpty() || tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        }

        override fun onPlayerError(error: PlaybackException) = onFailure(error)
    }

    // ------------------------------------------------------------ lifecycle

    fun start() {
        if (player != null) return
        player = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
            playWhenReady = true
            addListener(listener)
        }
        load(0)
    }

    fun stop() {
        loadJob?.cancel()
        watchdog?.cancel()
        player?.run { removeListener(listener); release() }
        player = null
    }

    fun close() {
        stop()
        scope.cancel()
    }

    // -------------------------------------------------------------- actions

    fun zap(delta: Int) = select((index + delta).mod(queue.size), debounce = true)

    fun select(target: Int, debounce: Boolean = false) {
        if (target !in queue.indices) return
        index = target
        bannerVisible = true
        activity++
        // Holding Down flicks through channels; only the one you stop on is actually opened.
        load(if (debounce) 350 else 0)
    }

    fun retry() = load(0)

    fun showPanel() { panelVisible = true; activity++ }
    fun hidePanel() { panelVisible = false; bannerVisible = false }
    fun togglePanel() = if (panelVisible) hidePanel() else showPanel()
    fun hideBanner() { bannerVisible = false }
    fun touch() { activity++ }

    fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            p.seekToDefaultPosition() // live TV: resume at "now", not where it was paused
            p.prepare()
            p.play()
        }
    }

    /**
     * Remote keys, seen before the screen. Returns true when handled here.
     * With the panel open, arrows and OK are left to the on-screen controls.
     */
    fun onKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0
        if (down) activity++
        when (event.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_PAGE_UP -> { if (down) zap(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_PAGE_DOWN -> { if (down) zap(-1); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> { if (first) togglePlay(); return true }
        }
        if (panelVisible) {
            // Back puts the list away; a second Back leaves the channel.
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP) hidePanel()
                return true
            }
            return false
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) zap(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) zap(1); return true }
        }
        if (status == Status.Failed) return false // Try again / Next channel have the focus
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                if (event.action == KeyEvent.ACTION_UP) showPanel()
                return true
            }
        }
        return false
    }

    // ------------------------------------------------------------- playback

    private fun load(delayMs: Long) {
        loadJob?.cancel()
        watchdog?.cancel()
        status = Status.Loading
        hasPicture = true
        streamIndex = 0
        forcedHls = false
        playedOnce = false
        retriedAfterPlaying = false
        player?.stop()
        links = emptyList()
        loadJob = scope.launch {
            if (delayMs > 0) delay(delayMs)
            if (player == null) return@launch
            val target = channel
            links = try {
                ranker(target)
            } catch (e: CancellationException) {
                throw e // a newer channel was picked while this one was being checked
            } catch (e: Exception) {
                target.streams
            }
            if (target === channel) open()
        }
    }

    private fun open() {
        val p = player ?: return
        val stream = links.getOrNull(streamIndex) ?: run { status = Status.Failed; return }
        status = Status.Loading
        p.setMediaSource(sourceFor(stream))
        p.prepare()
        p.playWhenReady = true
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(START_TIMEOUT_MS)
            if (status == Status.Loading && !playedOnce) onFailure(null)
        }
    }

    private fun sourceFor(stream: Stream): MediaSource {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(stream.userAgent ?: defaultUserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(8_000)
        stream.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        val data = DefaultDataSource.Factory(context, http)
        val impatient = DefaultLoadErrorHandlingPolicy(1) // dead links should fail fast, not retry for half a minute
        val mime = mimeFor(stream.url, forcedHls)
        val item = MediaItem.Builder().setUri(stream.url).setMimeType(mime).build()
        return when (mime) {
            MimeTypes.APPLICATION_M3U8 -> HlsMediaSource.Factory(data).setLoadErrorHandlingPolicy(impatient).createMediaSource(item)
            MimeTypes.APPLICATION_MPD -> DashMediaSource.Factory(data).setLoadErrorHandlingPolicy(impatient).createMediaSource(item)
            else -> ProgressiveMediaSource.Factory(data).setLoadErrorHandlingPolicy(impatient).createMediaSource(item)
        }
    }

    /** Walks the fallbacks: resync a live stream, re-read an unlabelled address as HLS, then the backup streams. */
    private fun onFailure(error: PlaybackException?) {
        val p = player ?: return
        watchdog?.cancel()
        val stream = links.getOrNull(streamIndex)
        when {
            error?.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                p.seekToDefaultPosition(); p.prepare()
            }
            playedOnce && !retriedAfterPlaying -> {
                retriedAfterPlaying = true // it was working a moment ago: most likely a network hiccup
                open()
            }
            stream != null && !forcedHls && mimeFor(stream.url, false) == null && error != null && error.errorCode in PARSE_ERRORS -> {
                forcedHls = true
                open()
            }
            streamIndex + 1 < links.size -> {
                streamIndex++
                forcedHls = false
                playedOnce = false
                retriedAfterPlaying = false
                open()
            }
            else -> {
                p.stop()
                status = Status.Failed
            }
        }
    }

    companion object {
        private const val START_TIMEOUT_MS = 15_000L

        private val PARSE_ERRORS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        )

        /** The player guesses the format from the address; help it where the address hides the extension. */
        fun mimeFor(url: String, forceHls: Boolean): String? {
            val path = url.substringBefore('?').lowercase()
            return when {
                forceHls -> MimeTypes.APPLICATION_M3U8
                path.contains(".m3u8") || path.endsWith(".m3u") -> MimeTypes.APPLICATION_M3U8
                path.contains(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }
    }
}
