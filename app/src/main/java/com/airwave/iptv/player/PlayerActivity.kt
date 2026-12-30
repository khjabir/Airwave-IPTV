package com.airwave.iptv.player

import com.airwave.iptv.data.tr
import com.airwave.iptv.R
import com.airwave.iptv.ui.leaving
import com.airwave.iptv.ui.arriveWith
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.snapshotFlow
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.airwave.iptv.PlayQueue
import com.airwave.iptv.data.Checker
import com.airwave.iptv.data.Leave
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.dueTakes
import com.airwave.iptv.ui.isTelevision
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

class PlayerActivity : ComponentActivity() {
    private var session: PlayerSession? = null
    private var caster: Caster? = null
    /** "Listen in the background" was chosen: this one time, leaving keeps the sound whatever Settings says. */
    private var soundOnce = false
    private val phone by lazy { !isTelevision(this, resources.configuration) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlayQueue.channels.isEmpty()) { // the app was restarted behind us; there is nothing to resume
            finish()
            return
        }
        arriveWith(R.anim.fade_in)
        // A player left floating in a small window gives way to the channel just picked.
        showing?.get()?.takeIf { it !== this }?.let { it.session?.stop(); it.finish() }
        showing = WeakReference(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Android may close this screen while the sound carries on. Coming back, pick that sound up again.
        val kept = Playback.session?.takeIf { savedInstanceState != null && it.background }
        if (kept == null) Playback.end(this)
        val s = kept ?: PlayerSession(applicationContext, PlayQueue.channels, PlayQueue.index)
        s.sessionActivity = PendingIntent.getActivity(
            this, 0, Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        s.onSleep = ::finish
        s.onStopRequested = ::finish
        s.onRemoteGone = {
            Toast.makeText(this, tr("Casting ended"), Toast.LENGTH_SHORT).show()
            finish()
        }
        session = s
        if (phone) caster = Caster.create(applicationContext)
        setContent {
            AirwaveTheme {
                PlayerScreen(
                    s, onExit = ::finish,
                    onPip = if (canFloat()) ::float else null,
                    onBackground = if (phone) ::listenInBackground else null,
                    finder = caster,
                )
            }
        }
        // On Android 12 and newer the system slides the picture into its corner by itself, if it knows in time.
        if (canFloat() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) lifecycleScope.launch {
            snapshotFlow { listOf(s.status, s.paused, s.locked, s.videoHeight, s.remote) }.collect { tellPip() }
        }
    }

    override fun onStart() {
        super.onStart()
        val s = session ?: return
        Checker.rest() // the connection belongs to the picture now
        soundOnce = false
        s.start()
        s.toBackground(false)
        if (keepsSound()) Playback.hold(this, s) else Playback.release(this, s)
        tellPip()
    }

    override fun onStop() {
        super.onStop()
        val s = session ?: return
        PlayQueue.index = s.index
        if (s.remote != null && !isFinishing) return // the TV carries on by itself
        val listening = !isFinishing && Playback.holds(s) && s.status != Status.Failed && !s.paused
        if (listening) {
            s.toBackground(true)
        } else {
            Playback.release(this, s)
            s.stop()
        }
    }

    override fun onDestroy() {
        if (showing?.get() === this) showing = null
        session?.let { s ->
            if (!isFinishing && s.background && Playback.holds(s)) {
                Playback.orphan(this, s)
            } else {
                Playback.release(this, s)
                s.close()
            }
        }
        caster?.close()
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        leaving()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (dueTakes(this, event)) return true
        if (session?.onKey(event) == true) return true
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_MEDIA_STOP) {
            if (event.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------ leaving the app

    /** Settings, "Leaving the player": keep the sound. Phones and tablets only. */
    private fun keepsSound() = phone && (soundOnce || UserStore.leave.value == Leave.Sound)

    private fun listenInBackground() {
        val s = session ?: return
        soundOnce = true
        s.closeMenu()
        Playback.hold(this, s)
        tellPip()
        // A moment for the notification to appear while the app is still in view, then out of the way.
        window.decorView.postDelayed({ if (!isFinishing) moveTaskToBack(true) }, 300)
    }

    // ------------------------------------------------ small floating window

    /** Phones and tablets on Android 8 or newer; televisions keep the picture full screen. */
    private fun canFloat() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && phone

    /** Home while a channel is playing: keep watching in the corner, if that is what Settings asks for. */
    private fun floatsOnLeave(): Boolean {
        val s = session ?: return false
        return canFloat() && !soundOnce && UserStore.leave.value == Leave.Window &&
            s.remote == null && s.status == Status.Playing && !s.paused && !s.locked
    }

    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val size = session?.player?.videoSize
        val w = size?.width ?: 0
        val h = size?.height ?: 0
        // Android only accepts shapes between roughly 1:2.39 and 2.39:1.
        val shape = if (w > 0 && h > 0 && w * 100 in h * 42..h * 239) Rational(w, h) else Rational(16, 9)
        val params = PictureInPictureParams.Builder().setAspectRatio(shape)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setAutoEnterEnabled(floatsOnLeave()).setSeamlessResizeEnabled(true)
        return params.build()
    }

    private fun tellPip() {
        if (!canFloat()) return
        pipParams()?.let { runCatching { setPictureInPictureParams(it) } }
    }

    private fun float() {
        val s = session ?: return
        if (s.status == Status.Failed || s.remote != null) return
        pipParams()?.let { runCatching { enterPictureInPictureMode(it) } }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Newer Android versions were already told in tellPip().
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && floatsOnLeave()) float()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        session?.inPip = isInPictureInPictureMode
        // Leaving the small window while not on screen means its X was pressed, not that it was enlarged.
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finish()
    }

    private companion object {
        var showing: WeakReference<PlayerActivity>? = null
    }
}
