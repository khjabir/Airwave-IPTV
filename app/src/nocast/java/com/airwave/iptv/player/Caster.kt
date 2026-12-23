package com.airwave.iptv.player

import android.content.Context

/**
 * Stands in for casting in a build made with -Pairwave.cast=false, which leaves Google's Cast
 * library out of the app. [create] always answers "this device can't cast", so the player never
 * shows the menu entry.
 */
class Caster private constructor() : ScreenFinder {
    override val screens: List<RemoteScreen> get() = emptyList()
    override fun look(on: Boolean) = Unit
    fun close() = Unit

    companion object {
        @Suppress("UNUSED_PARAMETER")
        fun create(context: Context): Caster? = null
    }
}
