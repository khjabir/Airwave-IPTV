package com.airwave.iptv.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Stream
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage

/** Read by Google's Cast library when it starts: Airwave uses the plain player every Chromecast has built in. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(true)
        .setCastMediaOptions(CastMediaOptions.Builder().setNotificationOptions(null).build()) // the player screen is the remote control
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * Casting to a Chromecast, or to a TV with Chromecast built in, through Google's Cast library.
 *
 * This is the only part of the app that needs Google Play services, so it keeps to itself: [create]
 * returns null where they are missing (the menu then never offers casting), the library is first
 * touched when the "Cast to a TV" list is opened, and every call into it may fail without taking
 * the player down.
 *
 * The TV fetches the stream itself, as a web page would. Links that need this app's own headers
 * are left out before they get here (see [PlayerSession]).
 */
class Caster private constructor(private val context: Context) : ScreenFinder {

    override var screens by mutableStateOf<List<RemoteScreen>>(emptyList())
        private set

    private val cast: CastContext? by lazy { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    private val router: MediaRouter? by lazy { runCatching { MediaRouter.getInstance(context) }.getOrNull() }
    private val selector: MediaRouteSelector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
    }
    private val known = HashMap<String, CastScreen>()
    private var looking = false
    private var listening = false
    /** The screen a channel was last sent to. */
    private var current: CastScreen? = null

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) { current?.connected() }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) { current?.connected() }
        override fun onSessionStartFailed(session: CastSession, error: Int) { current?.report(RemoteState.Gone) }
        override fun onSessionResumeFailed(session: CastSession, error: Int) { current?.report(RemoteState.Gone) }
        override fun onSessionEnded(session: CastSession, error: Int) { current?.report(RemoteState.Gone) }
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionEnding(session: CastSession) = Unit
    }

    override fun look(on: Boolean) {
        if (on == looking) return
        looking = on
        val router = router ?: return
        if (cast == null) return
        runCatching {
            if (on) {
                router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                refresh()
            } else {
                router.removeCallback(routes)
            }
        }
    }

    private fun refresh() {
        val router = router ?: return
        screens = runCatching {
            router.routes.filter { it.isEnabled && !it.isDefault && it.matchesSelector(selector) }
                .map { route -> known.getOrPut(route.id) { CastScreen(route) } }
        }.getOrDefault(emptyList())
    }

    private fun listen() {
        if (listening) return
        listening = runCatching { cast?.sessionManager?.addSessionManagerListener(sessions, CastSession::class.java) }.isSuccess
    }

    /** Stops casting and lets go of the library's callbacks. The screen that made this calls it when it closes. */
    fun close() {
        current?.stop()
        current = null
        runCatching { router?.removeCallback(routes) }
        if (listening) runCatching { cast?.sessionManager?.removeSessionManagerListener(sessions, CastSession::class.java) }
        listening = false
        looking = false
    }

    private inner class CastScreen(private val route: MediaRouter.RouteInfo) : RemoteScreen {
        override val name: String get() = route.name
        private var onState: ((RemoteState) -> Unit)? = null
        private var waiting: (() -> Unit)? = null
        private var client: RemoteMediaClient? = null
        private var muted = false

        private val media = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() {
                val c = client ?: return
                when (c.playerState) {
                    MediaStatus.PLAYER_STATE_PLAYING -> report(RemoteState.Playing)
                    MediaStatus.PLAYER_STATE_PAUSED -> report(RemoteState.Paused)
                    MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> report(RemoteState.Loading)
                    MediaStatus.PLAYER_STATE_IDLE -> when (c.idleReason) {
                        MediaStatus.IDLE_REASON_ERROR, MediaStatus.IDLE_REASON_FINISHED -> report(RemoteState.Failed)
                        else -> Unit // between two channels
                    }
                }
            }
        }

        fun report(state: RemoteState) {
            if (state == RemoteState.Gone) { waiting = null; forget() }
            onState?.invoke(state)
        }

        /** The TV answered: send it what was waiting. */
        fun connected() {
            val send = waiting ?: return
            waiting = null
            send()
        }

        override fun play(channel: Channel, stream: Stream, mime: String?, onState: (RemoteState) -> Unit) {
            this.onState = onState
            current = this
            listen()
            val send = { send(channel, stream, mime) }
            val session = runCatching { cast?.sessionManager?.currentCastSession }.getOrNull()
            if (session != null && session.isConnected && route.isSelected) {
                send()
            } else {
                waiting = send
                onState(RemoteState.Loading)
                val started = runCatching { router?.selectRoute(route) }.isSuccess
                if (!started) report(RemoteState.Gone)
            }
        }

        private fun send(channel: Channel, stream: Stream, mime: String?) {
            val session = runCatching { cast?.sessionManager?.currentCastSession }.getOrNull() ?: return report(RemoteState.Gone)
            val c = session.remoteMediaClient ?: return report(RemoteState.Failed)
            if (client !== c) {
                forget()
                c.registerCallback(media)
                client = c
            }
            val about = MediaMetadata(MediaMetadata.MEDIA_TYPE_GENERIC).apply {
                putString(MediaMetadata.KEY_TITLE, channel.name)
                channel.logo?.let { addImage(WebImage(Uri.parse(it))) }
            }
            // Most links without a telling ending are HLS, which is also what a Chromecast plays best.
            val info = MediaInfo.Builder(stream.url)
                .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
                .setContentType(mime ?: "application/x-mpegURL")
                .setMetadata(about)
                .build()
            runCatching {
                session.isMute = muted
                c.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
                    .setResultCallback { result -> if (!result.status.isSuccess) report(RemoteState.Failed) }
            }.onFailure { report(RemoteState.Failed) }
        }

        override fun setPaused(paused: Boolean) {
            runCatching { client?.let { if (paused) it.pause() else it.play() } }
        }

        override fun setMuted(muted: Boolean) {
            this.muted = muted
            runCatching { cast?.sessionManager?.currentCastSession?.isMute = muted }
        }

        override fun stop() {
            onState = null
            waiting = null
            forget()
            if (current === this) current = null
            runCatching { cast?.sessionManager?.endCurrentSession(true) }
        }

        private fun forget() {
            runCatching { client?.unregisterCallback(media) }
            client = null
        }
    }

    companion object {
        /** A caster for this device, or null where Google Play services are missing or out of date. */
        fun create(context: Context): Caster? = runCatching {
            val state = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
            if (state == ConnectionResult.SUCCESS) Caster(context.applicationContext) else null
        }.getOrNull()
    }
}
