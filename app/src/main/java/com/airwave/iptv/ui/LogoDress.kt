package com.airwave.iptv.ui

/**
 * How a channel's logo is made to sit on a dark tile. Logos come in every shape: dark marks on
 * nothing, white marks on nothing, artwork on white paper, and finished pictures with a ground
 * of their own. A tile is never white, so:
 *
 *   Plain   shows well as it is: left alone.
 *   Ink     has dark parts that would vanish: those turn light, colours stay as they are.
 *   Paper   sits on a white sheet: the sheet goes, and what was dark on it turns light.
 *   Own     has a dark ground of its own: the tile takes that colour, so the artwork runs to the edge.
 *   Inset   a picture, or a bright ground: shown whole, as a small card on the tile.
 *
 * Nothing of Android is used here: pixels in, pixels out, so the rules can be checked as they are.
 * The web app follows the same rules, in web/tv/logo.js: change one, change the other. Both are
 * held to the same made-up logos and the same answers (app/src/test/resources/fixture/logos.json).
 */
object LogoDress {
    enum class Kind { Plain, Ink, Paper, Own, Inset }

    /** What read() found. [ground] is the logo's own ground where it has one: red, green, blue, 0 to 1. */
    class Verdict internal constructor(
        val kind: Kind,
        val ground: DoubleArray? = null,
        internal val fate: ByteArray? = null,
        internal val turning: ByteArray? = null,
        internal val survey: Survey? = null,
    )

    internal class Survey(
        val st: ByteArray, val shut: ByteArray, val size: Int, val gw: Int, val gh: Int,
        val count: IntArray, val dark: IntArray, val darkShut: IntArray, val lit: IntArray, val litShut: IntArray,
        val sum: DoubleArray, val under: IntArray,
    )

    const val GRID = 24          // the coarse grid a logo's ground is found on
    private const val FINE = 96  // the fine grid its dark shapes are told apart on: this many cells along the longer side

    private const val CLEAR: Byte = 0 // nothing there: see-through, or the paper itself
    private const val SHOWS: Byte = 1 // shows on a dark tile
    private const val LOST: Byte = 2  // would be lost on one
    private const val PALE: Byte = 3  // light and grey: white lettering

    private fun luma(r: Double, g: Double, b: Double) = 0.2126 * r + 0.7152 * g + 0.0722 * b

    /** How well a colour shows on a dark tile, 0 to 1: by its lightness, or for a strong colour by its strength. */
    fun shows(r: Double, g: Double, b: Double) = maxOf(luma(r, g, b), 0.45 * maxOf(r, g, b))

    private fun ease(a: Double, b: Double, x: Double): Double {
        val t = minOf(1.0, maxOf(0.0, (x - a) / (b - a)))
        return t * t * (3 - 2 * t)
    }

    /** What one dot of a logo is, from its colour (0 to 1). On paper, white is the paper and not lettering. */
    private fun stateOf(r: Double, g: Double, b: Double, a: Double, paper: Boolean): Byte {
        if (a < 0.5) return CLEAR
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (min > 0.72 && max - min < 0.12) return if (paper) CLEAR else PALE
        if (paper && 3 - r - g - b < 0.2) return CLEAR
        return if (shows(r, g, b) < 0.28) LOST else SHOWS
    }

    /**
     * For each dot, on how many of its four sides it is shut in: a dark dot by something that shows,
     * a dot that shows by something dark. Four means all round. A sliver does not shut anything in:
     * the soft edge between black lettering and white paper is a few grey pixels wide, and is not a
     * bright badge the lettering stands on. So what shows must run `least` pixels before it counts.
     */
    private fun shutIn(st: ByteArray, w: Int, h: Int): ByteArray {
        val sides = ByteArray(w * h)
        val least = maxOf(3, Math.round(maxOf(w, h) / 90.0).toInt())
        fun pass(start: Int, step: Int, count: Int) {
            var onLit = false // standing on something that shows
            var run = 0       // how far it has run
            var afterDark = false // the last thing passed was dark
            var i = start
            for (n in 0 until count) {
                when (st[i]) {
                    LOST -> { if (onLit) sides[i]++; run = 0; afterDark = true }
                    CLEAR -> { onLit = false; run = 0; afterDark = false }
                    else -> { if (afterDark) sides[i]++; if (++run >= least) onLit = true }
                }
                i += step
            }
        }
        for (y in 0 until h) { pass(y * w, 1, w); pass(y * w + w - 1, -1, w) }
        for (x in 0 until w) { pass(x, w, h); pass((h - 1) * w + x, -w, h) }
        return sides
    }

    /**
     * Looks at every pixel once: what each is and whether it is shut in, and the same counted up over
     * two grids. The coarse one, 24 by 24, is for finding a logo's own ground. The fine one, cells a
     * few pixels across, is for telling its dark shapes apart. [px] is ARGB, not premultiplied, row by row.
     */
    private fun survey(px: IntArray, w: Int, h: Int, paper: DoubleArray?): Survey {
        val n = w * h
        val st = ByteArray(n)
        val pr = if (paper != null) 1 / maxOf(paper[0], 0.5) else 1.0
        val pg = if (paper != null) 1 / maxOf(paper[1], 0.5) else 1.0
        val pb = if (paper != null) 1 / maxOf(paper[2], 0.5) else 1.0
        val onPaper = paper != null
        for (i in 0 until n) {
            val p = px[i]
            st[i] = stateOf(
                minOf(1.0, (p shr 16 and 0xFF) / 255.0 * pr), minOf(1.0, (p shr 8 and 0xFF) / 255.0 * pg), minOf(1.0, (p and 0xFF) / 255.0 * pb),
                (p ushr 24) / 255.0, onPaper,
            )
        }
        val shut = shutIn(st, w, h)
        val size = maxOf(1, Math.ceil(maxOf(w, h) / FINE.toDouble()).toInt())
        val gw = (w + size - 1) / size
        val gh = (h + size - 1) / size
        val cells = gw * gh
        val count = IntArray(cells); val dark = IntArray(cells); val darkShut = IntArray(cells); val lit = IntArray(cells); val litShut = IntArray(cells)
        val sum = DoubleArray(GRID * GRID * 4) // red, green and blue weighted by cover, and cover
        val under = IntArray(GRID * GRID)      // pixels per cell
        var i = 0
        for (y in 0 until h) {
            val row = (y / size) * gw
            val coarse = (y * GRID / h) * GRID
            for (x in 0 until w) {
                val c = row + x / size
                val s = st[i]
                count[c]++
                if (s == LOST) { dark[c]++; if (shut[i].toInt() == 4) darkShut[c]++ }
                else if (s != CLEAR) { lit[c]++; if (shut[i].toInt() == 4) litShut[c]++ }
                val k = coarse + x * GRID / w
                val p = px[i]
                val al = (p ushr 24).toDouble()
                under[k]++
                sum[k * 4] += (p shr 16 and 0xFF) * al; sum[k * 4 + 1] += (p shr 8 and 0xFF) * al; sum[k * 4 + 2] += (p and 0xFF) * al; sum[k * 4 + 3] += al
                i++
            }
        }
        return Survey(st, shut, size, gw, gh, count, dark, darkShut, lit, litShut, sum, under)
    }

    /** Gives every unsettled cell (2) the value of the nearest settled one. */
    private fun spread(grid: ByteArray, gw: Int, gh: Int, queue: IntArray): ByteArray {
        var head = 0
        var tail = 0
        for (c in 0 until gw * gh) if (grid[c].toInt() != 2) queue[tail++] = c
        while (head < tail) {
            val i = queue[head++]
            val x = i % gw
            val y = i / gw
            val v = grid[i]
            if (x > 0 && grid[i - 1].toInt() == 2) { grid[i - 1] = v; queue[tail++] = i - 1 }
            if (x < gw - 1 && grid[i + 1].toInt() == 2) { grid[i + 1] = v; queue[tail++] = i + 1 }
            if (y > 0 && grid[i - gw].toInt() == 2) { grid[i - gw] = v; queue[tail++] = i - gw }
            if (y < gh - 1 && grid[i + gw].toInt() == 2) { grid[i + gw] = v; queue[tail++] = i + gw }
        }
        if (tail == 0) grid.fill(1)
        return grid
    }

    private fun median(list: DoubleArray): Double {
        list.sort()
        val m = list.size shr 1
        return if (list.size % 2 == 1) list[m] else (list[m - 1] + list[m]) / 2
    }

    private val PLAIN = Verdict(Kind.Plain)

    /**
     * Says what kind of logo these pixels are. For Ink the verdict also carries what dress() needs:
     * which dark shapes turn light and which are badges to leave alone.
     */
    fun read(px: IntArray, w: Int, h: Int): Verdict {
        val g = GRID
        if (w < 2 || h < 2) return PLAIN
        val sv = survey(px, w, h, null)
        val gw = sv.gw; val gh = sv.gh
        val count = sv.count; val dark = sv.dark; val darkShut = sv.darkShut; val lit = sv.lit; val litShut = sv.litShut
        val sum = sv.sum; val under = sv.under
        fun cover(k: Int) = if (under[k] != 0) sum[k * 4 + 3] / 255 / under[k] else 0.0 // (a picture under 24 pixels a side leaves cells with nothing under them)
        fun tone(k: Int, j: Int) = if (sum[k * 4 + 3] != 0.0) sum[k * 4 + j] / sum[k * 4 + 3] / 255 else 0.0

        // A ground of its own: the same colour most of the way round the edge, and in the corners.
        val ring = ArrayList<Int>(4 * g)
        for (i in 0 until g) { ring.add(i); ring.add((g - 1) * g + i) }
        for (i in 1 until g - 1) { ring.add(i * g); ring.add(i * g + g - 1) }
        val bg = DoubleArray(3) { j -> median(DoubleArray(ring.size) { tone(ring[it], j) }) }
        fun near(k: Int) = cover(k) > 0.9 && Math.abs(tone(k, 0) - bg[0]) + Math.abs(tone(k, 1) - bg[1]) + Math.abs(tone(k, 2) - bg[2]) < 0.12
        val heldBy = ring.count { near(it) }.toDouble() / ring.size
        val corners = intArrayOf(0, g - 1, (g - 1) * g, g * g - 1).count { near(it) }
        if (corners >= 3 && heldBy >= 0.55 && luma(bg[0], bg[1], bg[2]) > 0.78 && maxOf(bg[0], bg[1], bg[2]) - minOf(bg[0], bg[1], bg[2]) < 0.1) return Verdict(Kind.Paper, bg)
        if (corners == 4 && heldBy >= 0.75) return Verdict(if (shows(bg[0], bg[1], bg[2]) <= 0.3) Kind.Own else Kind.Inset, bg)
        var solid = 0
        var under0 = 0
        for (k in 0 until g * g) { if (under[k] != 0) under0++; if (cover(k) > 0.9) solid++ }
        if (solid > 0.97 * under0) return Verdict(Kind.Inset) // a picture with no clear ground of its own

        // Each dark shape on its own. One with something light shut inside it is a badge: it can melt
        // into the tile and what it carries still reads. Any other is the lettering itself.
        val cells = gw * gh
        fun isDark(c: Int) = dark[c] >= 0.15 * count[c] && dark[c] >= lit[c]
        val fate = ByteArray(cells) { 2 } // 2: not settled, 3: in the shape being walked, 1: turns light, 0: left alone
        val queue = IntArray(cells)
        val rowMin = IntArray(gh); val rowMax = IntArray(gh); val colMin = IntArray(gw); val colMax = IntArray(gw)
        for (start in 0 until cells) {
            if (fate[start].toInt() != 2 || !isDark(start)) continue
            var head = 0
            var tail = 0
            rowMin.fill(gw); rowMax.fill(-1); colMin.fill(gh); colMax.fill(-1)
            queue[tail++] = start; fate[start] = 3
            while (head < tail) {
                val i = queue[head++]
                val x = i % gw
                val y = i / gw
                if (x < rowMin[y]) rowMin[y] = x
                if (x > rowMax[y]) rowMax[y] = x
                if (y < colMin[x]) colMin[x] = y
                if (y > colMax[x]) colMax[x] = y
                if (x > 0) { val j = i - 1; if (fate[j].toInt() == 2 && isDark(j)) { fate[j] = 3; queue[tail++] = j } }
                if (x < gw - 1) { val j = i + 1; if (fate[j].toInt() == 2 && isDark(j)) { fate[j] = 3; queue[tail++] = j } }
                if (y > 0) { val j = i - gw; if (fate[j].toInt() == 2 && isDark(j)) { fate[j] = 3; queue[tail++] = j } }
                if (y < gh - 1) { val j = i + gw; if (fate[j].toInt() == 2 && isDark(j)) { fate[j] = 3; queue[tail++] = j } }
            }
            var x0 = gw; var x1 = -1; var y0 = gh; var y1 = -1
            var inside = 0.0
            for (y in 0 until gh) {
                if (rowMax[y] < 0) continue
                if (y < y0) y0 = y
                if (y > y1) y1 = y
                if (rowMin[y] < x0) x0 = rowMin[y]
                if (rowMax[y] > x1) x1 = rowMax[y]
                for (x in rowMin[y]..rowMax[y]) if (y >= colMin[x] && y <= colMax[x]) inside += litShut[y * gw + x].toDouble() / count[y * gw + x]
            }
            val area = tail
            val slab = area.toDouble() / ((x1 - x0 + 1) * (y1 - y0 + 1)) >= 0.45
            val badge = inside >= maxOf(0.0017 * cells, 0.03 * area) && (slab || inside >= 0.25 * area)
            for (k in 0 until tail) fate[queue[k]] = if (badge) 0 else 1
        }
        spread(fate, gw, gh, queue) // a pixel at a shape's edge is treated as the shape is

        // Dark lettering shut in by something bright (black on a yellow badge) reads already and
        // stays. Where most of a cell's dark is like that, none of it counts as lost.
        val turning = ByteArray(cells) { 2 }
        var exposed = 0
        var there = 0
        for (c in 0 until cells) {
            there += dark[c] + lit[c]
            if (dark[c] == 0) continue
            turning[c] = if (fate[c].toInt() == 1 && darkShut[c] * 2 < dark[c]) 1 else 0
            if (turning[c].toInt() == 1) exposed += dark[c]
        }
        if (there < 16 || exposed < 0.08 * there) return PLAIN
        return Verdict(Kind.Ink, null, fate, spread(turning, gw, gh, queue), sv)
    }

    /**
     * Redraws a logo's pixels in place for a dark tile, by the verdict read() gave. What would be lost
     * turns light, white lettering standing on it turns dark, paper goes; colours stay, and a dark
     * colour is brightened. What ends up black becomes see-through instead, so the tile shows there.
     */
    fun dress(px: IntArray, w: Int, h: Int, verdict: Verdict): IntArray {
        val onPaper = verdict.kind == Kind.Paper
        val paper = if (onPaper) verdict.ground else null
        val sv = if (onPaper) survey(px, w, h, paper) else verdict.survey ?: return px
        val st = sv.st; val shut = sv.shut; val size = sv.size; val gw = sv.gw
        val fate = if (onPaper) null else verdict.fate // on paper there are no badges: all that is dark and in the open turns
        val turning = if (onPaper) null else verdict.turning
        val pr = if (paper != null) 1 / maxOf(paper[0], 0.5) else 1.0
        val pg = if (paper != null) 1 / maxOf(paper[1], 0.5) else 1.0
        val pb = if (paper != null) 1 / maxOf(paper[2], 0.5) else 1.0
        var i = 0
        for (y in 0 until h) {
            val row = (y / size) * gw
            for (x in 0 until w) {
                val p = px[i]
                val a = (p ushr 24) / 255.0
                if (a == 0.0) { i++; continue }
                var r = minOf(1.0, (p shr 16 and 0xFF) / 255.0 * pr)
                var g = minOf(1.0, (p shr 8 and 0xFF) / 255.0 * pg)
                var b = minOf(1.0, (p and 0xFF) / 255.0 * pb)
                val s = st[i]
                val c = row + x / size
                val turn = when (s) {
                    LOST -> shut[i] < 4 && (fate == null || fate[c].toInt() == 1)
                    PALE -> shut[i].toInt() == 4 && turning != null && turning[c].toInt() == 1
                    else -> onPaper && s == CLEAR && a >= 0.5
                }
                if (turn) {
                    val colour = ease(0.12, 0.35, maxOf(r, g, b) - minOf(r, g, b))
                    val f = 1 - colour
                    // Lightness turned over, hue kept: black to white, navy to pale blue.
                    val fr = minOf(1.0, maxOf(0.0, 1 + 0.574 * r - 1.430 * g - 0.144 * b))
                    val fg = minOf(1.0, maxOf(0.0, 1 - 0.426 * r - 0.430 * g - 0.144 * b))
                    val fb = minOf(1.0, maxOf(0.0, 1 - 0.426 * r - 1.430 * g + 0.856 * b))
                    r += (fr - r) * f; g += (fg - g) * f; b += (fb - b) * f
                    val lift = colour * (1 - ease(0.2, 0.4, shows(r, g, b)))
                    if (lift > 0) {
                        val k = 1 + lift * (0.8 / maxOf(r, g, b, 0.02) - 1)
                        r = minOf(1.0, r * k); g = minOf(1.0, g * k); b = minOf(1.0, b * k)
                    }
                }
                val v = maxOf(r, g, b)
                px[i] = if (v > 0.004) {
                    (Math.round(a * v * 255).toInt() shl 24) or (Math.round(r / v * 255).toInt() shl 16) or (Math.round(g / v * 255).toInt() shl 8) or Math.round(b / v * 255).toInt()
                } else 0
                i++
            }
        }
        return px
    }
}
