package com.airwave.iptv.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.airwave.iptv.R

/**
 * The player whose sound may outlive its screen, and the service that keeps it alive.
 *
 * The player screen calls [hold] while it is still visible (Android refuses to start this kind of
 * service once an app is out of sight) and [release] when the sound should end with the screen.
 */
object Playback {
    var session: PlayerSession? = null
        private set
    internal var service: PlaybackService? = null

    fun hold(context: Context, s: PlayerSession) {
        session = s
        val running = service
        if (running != null) running.adopt() else runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
    }

    fun holds(s: PlayerSession) = session === s

    fun release(context: Context, s: PlayerSession) {
        if (session !== s) return
        session = null
        service?.adopt()
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    /** The screen was closed by Android while the sound carried on: from here the session looks after itself. */
    fun orphan(context: Context, s: PlayerSession) {
        val app = context.applicationContext
        val end = { if (session === s) { release(app, s); s.close() } }
        s.onSleep = end
        s.onStopRequested = end
        s.onRemoteGone = end
    }

    /** Ends background sound, whoever started it. */
    fun end(context: Context) {
        val s = session ?: return
        release(context.applicationContext, s)
        s.close()
    }
}

/**
 * Keeps the sound going when the player is out of sight, and puts its controls in the notification
 * shade and on the lock screen. It owns nothing: the channel and the player belong to the
 * [PlayerSession] the screen was using, borrowed through [Playback].
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).setChannelName(R.string.playback_channel).build().apply { setSmallIcon(R.drawable.ic_stat_airwave) },
        )
        Playback.service = this
        adopt()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        adopt()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = Playback.session?.mediaSession

    /** Shows the controls for whatever [Playback] holds now, and lets go of anything older. */
    fun adopt() {
        val now = Playback.session?.mediaSession
        for (old in sessions.toList()) if (old !== now) removeSession(old)
        if (now != null && !isSessionAdded(now)) addSession(now)
    }

    /** Swiping the app away ends the sound with it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Playback.end(this)
        stopSelf()
    }

    override fun onDestroy() {
        if (Playback.service === this) Playback.service = null
        for (old in sessions.toList()) removeSession(old) // the sessions belong to their players, not to this service
        super.onDestroy()
    }
}
