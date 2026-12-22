package com.airwave.iptv

import com.airwave.iptv.data.Channel

/** The list the player zaps through: whichever row or grid the channel was picked from. */
object PlayQueue {
    var channels: List<Channel> = emptyList()
        private set
    var index: Int = 0

    fun set(list: List<Channel>, start: Int) {
        channels = list
        index = start.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    }
}
