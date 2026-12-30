package com.airwave.iptv.ui

import com.airwave.iptv.data.tr
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Hands a channel's official YouTube stream to YouTube itself. Some broadcasters publish their best
 * picture only there, and YouTube allows playback only in its own player, so the app opens it rather
 * than trying to play it.
 */
fun openYouTube(context: Context, url: String) {
    val uri = Uri.parse(url)
    // The TV app and the phone app have different names; fall back to whatever can open a web address.
    for (app in listOf("com.google.android.youtube.tv", "com.google.android.youtube", null)) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    Toast.makeText(context, tr("Nothing on this device can open YouTube"), Toast.LENGTH_SHORT).show()
}
