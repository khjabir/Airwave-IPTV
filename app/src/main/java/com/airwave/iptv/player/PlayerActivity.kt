package com.airwave.iptv.player

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.airwave.iptv.PlayQueue
import com.airwave.iptv.ui.AirwaveTheme

class PlayerActivity : ComponentActivity() {
    private var session: PlayerSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlayQueue.channels.isEmpty()) { // the app was restarted behind us; there is nothing to resume
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val s = PlayerSession(applicationContext, PlayQueue.channels, PlayQueue.index)
        session = s
        setContent { AirwaveTheme { PlayerScreen(s, onExit = ::finish) } }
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
        session?.close()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (session?.onKey(event) == true) return true
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
