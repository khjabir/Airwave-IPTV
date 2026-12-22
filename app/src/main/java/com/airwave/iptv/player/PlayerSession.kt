package com.airwave.iptv.player

import android.content.Context
import android.os.SystemClock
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
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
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
import java.util.Locale

enum class Status { Loading, Playing, Failed }

/** How the picture sits in the screen. */
enum class Aspect(val title: String, val detail: String) {
    Fit("Fit", "The whole picture, with bars if needed"),
    Fill("Fill", "Fills the screen and crops the edges"),
    Stretch("Stretch", "Fills the screen and changes the shape"),
}

/** The pages of the options menu. */
enum class Menu { Main, Picture, Quality, Audio, Subtitles, Sleep }

/** One language a stream offers, for sound or for subtitles. */
class TrackChoice(val label: String, internal val group: Tracks.Group)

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
    var panelVisible by mutableStateOf(false)
        private set
    var bannerVisible by mutableStateOf(true)
        private set

    var paused by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var aspect by mutableStateOf(rememberedAspect)
        private set
    /** Touch lock on phones: nothing on screen reacts until it is unlocked. */
    var locked by mutableStateOf(false)
        private set
    /** While locked: the Unlock button is on screen for a few seconds after a tap or Back. */
    var unlockOffered by mutableStateOf(false)
        private set
    var inPip by mutableStateOf(false)
    var menu by mutableStateOf<Menu?>(null)
        private set
    /** The list of choices last opened, so coming back to the menu lands on the line that led there. */
    var menuFrom: Menu? = null
        private set

    /** Height of the picture on screen now, 0 when unknown. */
    var videoHeight by mutableIntStateOf(0)
        private set
    /** Picture heights the stream offers, sharpest first. Empty when there is nothing to choose. */
    var qualities by mutableStateOf<List<Int>>(emptyList())
        private set
    /** The height the viewer pinned, or null to let the player follow the connection. */
    var quality by mutableStateOf<Int?>(null)
        private set
    var audioTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    var audio by mutableIntStateOf(0)
        private set
    var subtitleTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    /** Index into [subtitleTracks], or null when subtitles are off. */
    var subtitle by mutableStateOf<Int?>(null)
        private set

    /** When the sleep timer stops playback, on the [SystemClock.elapsedRealtime] clock. */
    var sleepAt by mutableStateOf<Long?>(null)
        private set
    /** Called when the sleep timer runs out. */
    var onSleep: (() -> Unit)? = null

    /** The channel watched before this one, for the remote's Last key. */
    var previous by mutableStateOf<Int?>(null)
        private set
    /** Digits typed on the remote so far. */
    var typed by mutableStateOf("")
        private set
    /** A short message such as "Sound off", shown for a moment. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** Changes on every key press or tap, so the screen can restart its hide timers. */
    var activity by mutableIntStateOf(0)
        private set

    private val scope = MainScope()
    private var loadJob: Job? = null
    private var watchdog: Job? = null
    private var sleepJob: Job? = null
    private var typeJob: Job? = null
    private var noticeJob: Job? = null
    private var unlockJob: Job? = null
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

        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { paused = !playWhenReady }

        override fun onVideoSizeChanged(videoSize: VideoSize) { videoHeight = videoSize.height }

        override fun onPlayerError(error: PlaybackException) = onFailure(error)
    }

    // ------------------------------------------------------------ lifecycle

    fun start() {
        if (player != null) return
        player = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
            playWhenReady = true
            volume = if (muted) 0f else 1f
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
        if (target != index) previous = index
        index = target
        bannerVisible = true
        activity++
        // Holding Down flicks through channels; only the one you stop on is actually opened.
        load(if (debounce) 350 else 0)
    }

    fun retry() = load(0)

    fun showPanel() { menu = null; panelVisible = true; activity++ }
    fun hidePanel() { panelVisible = false; bannerVisible = false }
    fun togglePanel() = if (panelVisible) hidePanel() else showPanel()
    fun showBanner() { bannerVisible = true; activity++ }
    fun hideBanner() { bannerVisible = false }
    fun touch() { activity++ }

    fun pause() { player?.pause(); activity++ }

    fun play() {
        val p = player ?: return
        activity++
        if (p.playWhenReady) return
        p.seekToDefaultPosition() // live TV: resume at "now", not where it was paused
        p.prepare()
        p.play()
    }

    fun togglePlay() = if (paused) play() else pause()

    fun toggleMute() {
        muted = !muted
        player?.volume = if (muted) 0f else 1f
        say(if (muted) "Sound off" else "Sound on")
    }

    fun choose(value: Aspect) { aspect = value; rememberedAspect = value; activity++ }
    fun cycleAspect() { choose(Aspect.entries[(aspect.ordinal + 1) % Aspect.entries.size]); say("Picture: ${aspect.title}") }

    /** Back to the channel watched before this one. */
    fun recall() { previous?.let { select(it) } }

    fun lock() { locked = true; panelVisible = false; menu = null; offerUnlock() }
    fun unlock() { locked = false; unlockOffered = false; unlockJob?.cancel(); activity++ }
    fun offerUnlock() {
        if (!locked) return
        unlockOffered = true
        unlockJob?.cancel()
        unlockJob = scope.launch { delay(UNLOCK_MS); unlockOffered = false }
    }

    // ----------------------------------------------------------------- menu

    fun openMenu(page: Menu = Menu.Main) {
        if (page != Menu.Main) menuFrom = page else if (menu == null) menuFrom = null
        panelVisible = false; menu = page; activity++
    }
    fun closeMenu() { menu = null }
    /** Back inside the menu: a list of choices returns to the menu, the menu closes. */
    fun menuBack() { menu = if (menu == Menu.Main || menu == null) null else Menu.Main; activity++ }

    /** Pins the picture to one height, or hands the choice back to the player with null. */
    fun chooseQuality(height: Int?) {
        val p = player ?: return
        val params = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (height != null) {
            var best: Pair<Tracks.Group, Int>? = null
            for (g in p.currentTracks.groups) if (g.type == C.TRACK_TYPE_VIDEO) {
                for (i in 0 until g.length) {
                    if (!g.isTrackSupported(i) || g.getTrackFormat(i).height != height) continue
                    val now = best
                    if (now == null || g.getTrackFormat(i).bitrate > now.first.getTrackFormat(now.second).bitrate) best = g to i
                }
            }
            val pick = best ?: return
            params.setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second))
        }
        p.trackSelectionParameters = params.build()
        quality = height
        activity++
    }

    fun chooseAudio(i: Int) {
        val p = player ?: return
        val choice = audioTracks.getOrNull(i) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, (0 until choice.group.length).toList())).build()
        audio = i
        activity++
    }

    fun chooseSubtitle(i: Int?) {
        val p = player ?: return
        val params = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, i == null)
        subtitleTracks.getOrNull(i ?: -1)?.let { params.setOverrideForType(TrackSelectionOverride(it.group.mediaTrackGroup, 0)) }
        p.trackSelectionParameters = params.build()
        subtitle = i
        activity++
    }

    private fun cycleSubtitles() {
        if (subtitleTracks.isEmpty()) return say("This channel has no subtitles")
        val next = when (val now = subtitle) { null -> 0; subtitleTracks.lastIndex -> null; else -> now + 1 }
        chooseSubtitle(next)
        say(if (next == null) "Subtitles off" else "Subtitles: ${subtitleTracks[next].label}")
    }

    private fun cycleAudio() {
        if (audioTracks.size < 2) return say("This channel has one sound track")
        chooseAudio((audio + 1) % audioTracks.size)
        say("Sound: ${audioTracks[audio].label}")
    }

    /** Stops playback after [minutes], or cancels the timer with null. */
    fun sleepIn(minutes: Int?) {
        sleepJob?.cancel()
        sleepAt = minutes?.let { SystemClock.elapsedRealtime() + it * 60_000L }
        if (minutes != null) sleepJob = scope.launch {
            delay(minutes * 60_000L)
            sleepAt = null
            player?.pause()
            onSleep?.invoke()
        }
        activity++
    }

    /** Whole minutes left on the sleep timer, rounded up; null when it is off. */
    fun sleepMinutesLeft(): Int? = sleepAt?.let { ((it - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1) }

    // --------------------------------------------------- numbers on a remote

    /** The channel the typed number points at, if there is one. */
    val typedChannel: Channel? get() = typed.toIntOrNull()?.let { queue.getOrNull(it - 1) }

    /** Channels are numbered by their place in the list being watched: 1 is the first. */
    fun type(digit: Int) {
        if (queue.size < 2) return
        val next = (typed + digit).trimStart('0').take(4)
        typed = next
        typeJob?.cancel()
        activity++
        val n = next.toIntOrNull() ?: return
        // No longer number can follow, so there is nothing to wait for.
        if (n * 10 > queue.size) commitTyped() else typeJob = scope.launch { delay(TYPE_MS); commitTyped() }
    }

    fun commitTyped() {
        typeJob?.cancel()
        val n = typed.toIntOrNull()
        typed = ""
        if (n == null) return
        if (n in 1..queue.size) select(n - 1) else say("No channel $n in this list")
    }

    fun say(text: String) {
        notice = text
        activity++
        noticeJob?.cancel()
        noticeJob = scope.launch { delay(NOTICE_MS); notice = null }
    }

    /** Works out what the stream offers: picture sizes, sound languages, subtitles. */
    internal fun readTracks(tracks: Tracks) {
        hasPicture = tracks.groups.isEmpty() || tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        val heights = ArrayList<Int>()
        val sound = ArrayList<TrackChoice>()
        val text = ArrayList<TrackChoice>()
        for (g in tracks.groups) when (g.type) {
            C.TRACK_TYPE_VIDEO -> for (i in 0 until g.length) if (g.isTrackSupported(i)) g.getTrackFormat(i).height.takeIf { it > 0 }?.let(heights::add)
            C.TRACK_TYPE_AUDIO -> if (g.isSupported) sound += TrackChoice(labelOf(g, "Sound ${sound.size + 1}"), g)
            C.TRACK_TYPE_TEXT -> if (g.isSupported) text += TrackChoice(labelOf(g, "Subtitles ${text.size + 1}"), g)
        }
        qualities = heights.distinct().sortedDescending().takeIf { it.size > 1 } ?: emptyList()
        if (quality != null && quality !in qualities) quality = null
        audioTracks = if (sound.size > 1) sound else emptyList()
        audio = audioTracks.indexOfFirst { it.group.isSelected }.coerceAtLeast(0)
        subtitleTracks = text
        subtitle = text.indexOfFirst { it.group.isSelected }.takeIf { it >= 0 }
    }

    private fun labelOf(group: Tracks.Group, fallback: String): String {
        val format = group.getTrackFormat(0)
        val language = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotBlank() }
        return language?.replaceFirstChar { it.titlecase() } ?: format.label?.takeIf { it.isNotBlank() } ?: fallback
    }

    /**
     * Remote keys, seen before the screen. Returns true when handled here.
     * With the panel or the menu open, arrows and OK are left to the on-screen controls.
     */
    fun onKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        val first = down && event.repeatCount == 0
        val code = event.keyCode
        val back = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE
        if (locked) { // only Back gets through, and it points at the way out instead of leaving
            if (back && up) offerUnlock()
            return back
        }
        if (down) activity++
        digitOf(code)?.let { if (first) type(it); return true }
        when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_PAGE_UP -> { if (down) zap(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_PAGE_DOWN -> { if (down) zap(-1); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { if (first) togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (first) play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (first) pause(); return true }
            KeyEvent.KEYCODE_LAST_CHANNEL -> { if (first) recall(); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { if (first) cycleSubtitles(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> { if (first) cycleAudio(); return true }
            KeyEvent.KEYCODE_TV_ZOOM_MODE, KeyEvent.KEYCODE_ZOOM_IN, KeyEvent.KEYCODE_ZOOM_OUT -> { if (first) cycleAspect(); return true }
            KeyEvent.KEYCODE_M -> { if (first) toggleMute(); return true }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> { if (up) { if (menu == null) openMenu() else closeMenu() }; return true }
            KeyEvent.KEYCODE_INFO -> { if (first) showBanner(); return true }
        }
        if (typed.isNotEmpty()) { // OK jumps now, Back forgets the number
            if (back) { if (up) { typeJob?.cancel(); typed = "" }; return true }
            if (isSelect(code)) { if (up) commitTyped(); return true }
        }
        if (menu != null) {
            if (back) { if (up) menuBack(); return true }
            return false
        }
        if (panelVisible) {
            // Back puts the list away; a second Back leaves the channel.
            if (back) { if (up) hidePanel(); return true }
            return false
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) zap(-1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) zap(1); return true }
        }
        if (status == Status.Failed) return false // Try again / Next channel have the focus
        if (isSelect(code) || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (up) showPanel()
            return true
        }
        return false
    }

    private fun isSelect(code: Int) =
        code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    private fun digitOf(code: Int): Int? = when (code) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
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
        videoHeight = 0
        qualities = emptyList(); quality = null
        audioTracks = emptyList(); subtitleTracks = emptyList(); subtitle = null
        player?.run {
            stop()
            playWhenReady = true // a pause belongs to the channel it was pressed on
            // What was pinned belonged to the last channel's stream.
            trackSelectionParameters = trackSelectionParameters.buildUpon().clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        }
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
            if (status == Status.Loading && !playedOnce && !paused) onFailure(null)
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
        private const val TYPE_MS = 1_600L
        private const val NOTICE_MS = 2_200L
        private const val UNLOCK_MS = 3_000L

        /** The picture shape is a taste, not a per-channel thing: it carries over to the next channel. */
        private var rememberedAspect = Aspect.Fit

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
