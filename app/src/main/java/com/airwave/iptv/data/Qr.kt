package com.airwave.iptv.data

/**
 * A QR code for a short text (up to 106 bytes), enough for the address a phone's camera should open.
 * Byte mode, error correction level L, versions 1 to 5: one block each, which keeps this small.
 */
object Qr {
    private val DATA = intArrayOf(19, 34, 55, 80, 108)
    private val CHECK = intArrayOf(7, 10, 15, 20, 26)

    /** Rows of dark (true) and light modules, without the quiet border around them. */
    fun of(text: String): Array<BooleanArray> {
        val bytes = text.toByteArray()
        val version = DATA.indexOfFirst { bytes.size + 2 <= it }.also { require(it >= 0) { "too long for a QR code here" } } + 1
        val words = message(bytes, DATA[version - 1])
        val all = words + remainder(words, CHECK[version - 1])
        var best: Array<BooleanArray>? = null
        var least = Int.MAX_VALUE
        for (mask in 0..7) {
            val m = draw(version, all, mask)
            val p = penalty(m)
            if (p < least) { least = p; best = m }
        }
        return best!!
    }

    private fun message(bytes: ByteArray, room: Int): IntArray {
        val bits = ArrayList<Boolean>(room * 8)
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += (value shr i) and 1 == 1 }
        put(4, 4); put(bytes.size, 8)
        for (b in bytes) put(b.toInt() and 0xff, 8)
        put(0, minOf(4, room * 8 - bits.size))
        while (bits.size % 8 != 0) bits += false
        val out = IntArray(room)
        for (i in 0 until bits.size / 8) { var v = 0; for (j in 0 until 8) v = v shl 1 or (if (bits[i * 8 + j]) 1 else 0); out[i] = v }
        for ((n, i) in (bits.size / 8 until room).withIndex()) out[i] = if (n % 2 == 0) 0xec else 0x11
        return out
    }

    private fun times(a: Int, b: Int): Int { // in the field QR codes calculate in
        var x = a; var y = b; var r = 0
        while (y > 0) { if (y and 1 == 1) r = r xor x; x = x shl 1; if (x and 0x100 != 0) x = x xor 0x11d; y = y shr 1 }
        return r
    }

    private fun remainder(data: IntArray, degree: Int): IntArray {
        val divisor = IntArray(degree); divisor[degree - 1] = 1
        var root = 1
        repeat(degree) {
            for (j in 0 until degree) { divisor[j] = times(divisor[j], root); if (j + 1 < degree) divisor[j] = divisor[j] xor divisor[j + 1] }
            root = times(root, 2)
        }
        val out = IntArray(degree)
        for (d in data) {
            val factor = d xor out[0]
            for (j in 0 until degree - 1) out[j] = out[j + 1]
            out[degree - 1] = 0
            for (j in 0 until degree) out[j] = out[j] xor times(divisor[j], factor)
        }
        return out
    }

    private fun draw(version: Int, words: IntArray, mask: Int): Array<BooleanArray> {
        val n = 17 + 4 * version
        val dark = Array(n) { BooleanArray(n) }
        val fixed = Array(n) { BooleanArray(n) }
        fun set(x: Int, y: Int, on: Boolean) { if (x in 0 until n && y in 0 until n) { dark[y][x] = on; fixed[y][x] = true } }
        for (i in 0 until n) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4)) for (dy in -4..4) for (dx in -4..4) {
            val ring = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)); set(cx + dx, cy + dy, ring != 2 && ring != 4)
        }
        if (version > 1) { val c = n - 7; for (dy in -2..2) for (dx in -2..2) set(c + dx, c + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1) }
        // Which level (L) and mask this is, written twice.
        var rest = 1 shl 3 or mask
        repeat(10) { rest = (rest shl 1) xor ((rest shr 9) * 0x537) }
        val format = ((1 shl 3 or mask) shl 10 or rest) xor 0x5412
        fun bit(i: Int) = (format shr i) and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(n - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, n - 15 + i, bit(i))
        set(8, n - 8, true)

        var i = 0
        var right = n - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (v in 0 until n) for (j in 0..1) {
                val x = right - j
                val up = (right + 1) and 2 == 0
                val y = if (up) n - 1 - v else v
                if (fixed[y][x]) continue
                val on = i < words.size * 8 && (words[i shr 3] shr (7 - (i and 7))) and 1 == 1
                i++
                val flip = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                dark[y][x] = on != flip
            }
            right -= 2
        }
        return dark
    }

    /** How hard a pattern would be to read: long runs, blocks, and one colour outweighing the other. */
    private fun penalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var p = 0
        for (axis in 0..1) for (a in 0 until n) {
            var run = 0
            var last = false
            for (b in 0 until n) {
                val v = if (axis == 0) m[a][b] else m[b][a]
                if (b > 0 && v == last) { run++; if (run == 5) p += 3 else if (run > 5) p++ } else { run = 1; last = v }
            }
        }
        for (y in 0 until n - 1) for (x in 0 until n - 1) if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) p += 3
        val share = m.sumOf { row -> row.count { it } } * 100 / (n * n)
        return p + kotlin.math.abs(share - 50) / 5 * 10
    }
}
