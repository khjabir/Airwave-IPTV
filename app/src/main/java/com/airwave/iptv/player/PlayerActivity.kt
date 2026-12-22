package com.airwave.iptv.player

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import com.airwave.iptv.PlayQueue
import com.airwave.iptv.ui.AirwaveTheme
import com.airwave.iptv.ui.isTelevision
import java.lang.ref.WeakReference

class PlayerActivity : ComponentActivity() {
    private var session: PlayerSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlayQueue.channels.isEmpty()) { // the app was restarted behind us; there is nothing to resume
            finish()
            return
        }
        // A player left floating in a small window gives way to the channel just picked.
        showing?.get()?.takeIf { it !== this }?.finish()
        showing = WeakReference(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val s = PlayerSession(applicationContext, PlayQueue.channels, PlayQueue.index)
        s.onSleep = ::finish
        session = s
        val pip: (() -> Unit)? = if (canFloat()) ::float else null
        setContent { AirwaveTheme { PlayerScreen(s, onExit = ::finish, onPip = pip) } }
    }

    override fun onStart() {
        super.onStart()
        session?.start()
    }

    override fun onStop() {
        super.onStop()
        session?.let { PlayQueue.index = it.index }
        session?.stop()
    }

    override fun onDestroy() {
        if (showing?.get() === this) showing = null
        session?.close()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (session?.onKey(event) == true) return true
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_MEDIA_STOP) {
            if (event.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------ small floating window

    /** Phones and tablets on Android 8 or newer; televisions keep the picture full screen. */
    private fun canFloat() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
        !isTelevision(this, resources.configuration)

    private fun float() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val s = session ?: return
        if (s.status == Status.Failed) return
        val size = s.player?.videoSize
        val w = size?.width ?: 0
        val h = size?.height ?: 0
        // Android only accepts shapes between roughly 1:2.39 and 2.39:1.
        val shape = if (w > 0 && h > 0 && w * 100 in h * 42..h * 239) Rational(w, h) else Rational(16, 9)
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(shape).build()) }
    }

    /** Home while a channel is playing: keep watching in the corner instead of stopping. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val s = session ?: return
        if (canFloat() && s.status == Status.Playing && !s.paused && !s.locked) float()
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
