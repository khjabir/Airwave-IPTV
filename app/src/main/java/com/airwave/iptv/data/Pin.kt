package com.airwave.iptv.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Four digits in front of the adult category. Only a salted hash is kept, and guessing is slowed
 * down. It keeps children out; it is not a safe, and someone who can clear the app's data can
 * clear the PIN with it (which also empties Favourites, so it does not go unnoticed).
 */
object Pin {
    const val LENGTH = 4
    private const val FREE_TRIES = 5
    private const val WAIT_MS = 30_000L
    private const val ROUNDS = 5_000

    private var prefs: SharedPreferences? = null
    private var wrong = 0
    private var waitUntil = 0L
    internal var clock: () -> Long = System::currentTimeMillis

    private val _isSet = MutableStateFlow(false)
    val isSet: StateFlow<Boolean> = _isSet

    internal fun load(from: SharedPreferences) {
        prefs = from
        _isSet.value = from.getString("pin", null) != null
        wrong = from.getInt("pinWrong", 0)
        waitUntil = from.getLong("pinWait", 0)
    }

    /** Seconds until another try is allowed; 0 when one is. */
    fun secondsToWait(): Int {
        val left = waitUntil - clock()
        // (a clock set back must not lock anyone out for longer than a wait lasts)
        return if (left <= 0 || left > WAIT_MS * 20) 0 else ((left + 999) / 1000).toInt()
    }

    fun set(digits: String) {
        require(digits.length == LENGTH && digits.all { it in '0'..'9' })
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        prefs?.edit()?.putString("pin", "${hex(salt)}:${hash(salt, digits)}")?.putInt("pinWrong", 0)?.putLong("pinWait", 0)?.apply()
        wrong = 0; waitUntil = 0
        _isSet.value = true
    }

    /** Whether these are the digits. Five wrong ones in a row are followed by a wait, and longer waits after that. */
    fun check(digits: String): Boolean {
        val saved = prefs?.getString("pin", null) ?: return true
        if (secondsToWait() > 0) return false
        val (salt, want) = saved.split(':')
        val right = MessageDigest.isEqual(hash(unhex(salt), digits).toByteArray(), want.toByteArray())
        if (right) { wrong = 0; waitUntil = 0 }
        else {
            wrong++
            if (wrong >= FREE_TRIES) waitUntil = clock() + WAIT_MS * minOf(wrong - FREE_TRIES + 1, 10)
        }
        prefs?.edit()?.putInt("pinWrong", wrong)?.putLong("pinWait", waitUntil)?.apply()
        return right
    }

    fun remove() {
        prefs?.edit()?.remove("pin")?.remove("pinWrong")?.remove("pinWait")?.apply()
        wrong = 0; waitUntil = 0
        _isSet.value = false
    }

    private fun hash(salt: ByteArray, digits: String): String {
        val sha = MessageDigest.getInstance("SHA-256")
        var h = sha.digest(salt + digits.toByteArray())
        repeat(ROUNDS) { sha.update(salt); h = sha.digest(h) }
        return hex(h)
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
