package com.airwave.iptv.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The merged channel list in a compact binary file, so the app opens straight into channels
 * instead of re-reading ten megabytes of playlists. Safe to delete: it is rebuilt from the network.
 */
object CatalogCache {
    private const val MAGIC = 0x41495257
    private const val VERSION = 2

    fun write(file: File, channels: List<Channel>, updatedAt: Long) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { o ->
            o.writeInt(MAGIC); o.writeInt(VERSION); o.writeLong(updatedAt); o.writeInt(channels.size)
            for (c in channels) {
                o.writeUTF(c.id); o.writeUTF(c.name); o.writeUTF(c.logo.orEmpty()); o.writeUTF(c.country)
                o.writeByte((if (c.geoBlocked) 1 else 0) or (if (c.partTime) 2 else 0))
                o.writeByte(c.categories.size); for (s in c.categories) o.writeUTF(s)
                o.writeByte(c.languages.size); for (s in c.languages) o.writeUTF(s)
                o.writeByte(c.streams.size)
                for (s in c.streams) { o.writeUTF(s.url); o.writeUTF(s.userAgent.orEmpty()); o.writeUTF(s.referrer.orEmpty()) }
            }
        }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Returns null when the file is missing, from another app version, or damaged. */
    fun read(file: File): Pair<List<Channel>, Long>? {
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readInt() != MAGIC || i.readInt() != VERSION) return null
                val updatedAt = i.readLong()
                val n = i.readInt()
                if (n < 0 || n > 500_000) return null
                val names = HashMap<String, String>()
                fun shared(s: String) = names.getOrPut(s) { s }
                val out = ArrayList<Channel>(n)
                repeat(n) {
                    val id = i.readUTF(); val name = i.readUTF(); val logo = i.readUTF(); val country = shared(i.readUTF())
                    val flags = i.readUnsignedByte()
                    val categories = List(i.readUnsignedByte()) { shared(i.readUTF()) }
                    val languages = List(i.readUnsignedByte()) { shared(i.readUTF()) }
                    val streams = List(i.readUnsignedByte()) {
                        val url = i.readUTF(); val ua = i.readUTF(); val ref = i.readUTF()
                        Stream(url, ua.ifEmpty { null }, ref.ifEmpty { null })
                    }
                    out += Channel(id, name, logo.ifEmpty { null }, country, categories, languages, flags and 1 != 0, flags and 2 != 0, streams)
                }
                out to updatedAt
            }
        } catch (e: Exception) {
            null
        }
    }
}
