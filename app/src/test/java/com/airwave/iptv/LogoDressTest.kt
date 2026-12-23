package com.airwave.iptv

import android.app.Application
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airwave.iptv.ui.LogoDress
import com.airwave.iptv.ui.LogoDressing
import com.airwave.iptv.ui.LogoTones
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * How logos are made to sit on dark tiles. The made-up logos in fixture/logos.json are painted
 * here exactly as the web tests paint them (web/test/logo.test.mjs), and must come out the same,
 * down to the pixel: the two apps follow one set of rules.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class LogoDressTest {
    private class Scene(val name: String, val w: Int, val h: Int, val px: IntArray, val answer: JSONObject)

    private fun argb(c: JSONArray, from: Int) = (c.getInt(from + 3) shl 24) or (c.getInt(from) shl 16) or (c.getInt(from + 1) shl 8) or c.getInt(from + 2)

    private val scenes: List<Scene> by lazy {
        val all = JSONObject(TestData.fixture("logos.json").readText()).getJSONArray("scenes")
        (0 until all.length()).map { n ->
            val s = all.getJSONObject(n)
            val w = s.getInt("w"); val h = s.getInt("h")
            val px = IntArray(w * h) { argb(s.getJSONArray("base"), 0) }
            val rects = s.getJSONArray("rects")
            for (k in 0 until rects.length()) {
                val r = rects.getJSONArray(k)
                val colour = argb(r, 4)
                for (y in r.getInt(1) until r.getInt(1) + r.getInt(3)) for (x in r.getInt(0) until r.getInt(0) + r.getInt(2)) if (x in 0 until w && y in 0 until h) px[y * w + x] = colour
            }
            Scene(s.getString("name"), w, h, px, s.getJSONObject("answer"))
        }
    }
    private fun scene(name: String) = scenes.first { it.name == name }.let { Scene(it.name, it.w, it.h, it.px.copyOf(), it.answer) }

    /** Every byte weighed by its place, in the order the web app holds them: red, green, blue, cover. */
    private fun sum(px: IntArray): Long {
        var sum = 0L
        var i = 0
        for (p in px) for (byte in intArrayOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF, p ushr 24)) { sum = (sum + byte.toLong() * ((i % 251) + 1)) % 1000000007L; i++ }
        return sum
    }

    @Test fun `every made-up logo comes out exactly as it does in the web app`() {
        assertTrue(scenes.size >= 13)
        for (s in scenes.map { scene(it.name) }) {
            val verdict = LogoDress.read(s.px, s.w, s.h)
            if (verdict.kind == LogoDress.Kind.Ink || verdict.kind == LogoDress.Kind.Paper) LogoDress.dress(s.px, s.w, s.h, verdict)
            assertEquals("${s.name}: kind", s.answer.getString("kind"), verdict.kind.name.lowercase())
            val ground = s.answer.optJSONArray("ground")
            if (ground == null) assertNull("${s.name}: no ground of its own", verdict.ground)
            else assertEquals("${s.name}: ground", (0..2).map { ground.getInt(it) }, verdict.ground!!.map { Math.round(it * 255).toInt() })
            var light = 0; var dark = 0; var clear = 0
            for (p in s.px) { if (p ushr 24 < 40) clear++ else if (maxOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF) > 200) light++ else dark++ }
            assertEquals("${s.name}: light, dark and clear pixels", listOf(s.answer.getInt("light"), s.answer.getInt("dark"), s.answer.getInt("clear")), listOf(light, dark, clear))
            assertEquals("${s.name}: every pixel", s.answer.getLong("sum"), sum(s.px))
        }
    }

    private fun bitmapOf(s: Scene) = Bitmap.createBitmap(s.w, s.h, Bitmap.Config.ARGB_8888).also { it.setPixels(s.px, 0, s.w, 0, 0, s.w, s.h) }
    private fun loaded(name: String): Bitmap = runBlocking { LogoDressing.transform(bitmapOf(scene(name)), coil3.size.Size.ORIGINAL) }

    @Test fun `a logo is redrawn as it loads only when it needs to be`() {
        val black = bitmapOf(scene("ink"))
        val redrawn = runBlocking { LogoDressing.transform(black, coil3.size.Size.ORIGINAL) }
        assertNotSame("black lettering comes back as a new picture", black, redrawn)
        assertTrue("light where the lettering is", (redrawn.getPixel(28, 48) shr 16 and 0xFF) > 240 && redrawn.getPixel(28, 48) ushr 24 > 230)
        assertTrue("and see-through around it", redrawn.getPixel(2, 2) ushr 24 == 0)
        val white = bitmapOf(scene("white"))
        assertSame("white lettering is handed back untouched", white, runBlocking { LogoDressing.transform(white, coil3.size.Size.ORIGINAL) })
        val paper = loaded("paper")
        assertEquals("paper is gone from the corner", 0, paper.getPixel(1, 1) ushr 24)
        assertTrue("its red block is still red", (paper.getPixel(200, 48) shr 16 and 0xFF) > 200 && (paper.getPixel(200, 48) and 0xFF) < 80)
    }

    @Test fun `no logo is given a white tile`() {
        // Whatever arrives, the tile is the look's own dark one, or the logo's own dark ground.
        val navy = LogoTones.toneOf(loaded("own"))
        assertEquals("a dark ground of its own is carried to the tile's edge", 0xFF101C54.toInt(), navy.ground)
        assertFalse(navy.inset)
        val yellow = LogoTones.toneOf(loaded("card"))
        assertTrue("a bright ground stays a small card on the dark tile", yellow.inset && yellow.ground == null)
        assertEquals("sized to itself, so its corners can be rounded", 2.5f, yellow.aspect, 0.01f)
        val picture = LogoTones.toneOf(loaded("picture"))
        assertTrue("so does a picture", picture.inset && picture.ground == null)
        for (name in listOf("ink", "white", "paper", "badge", "mixed", "shut", "navy", "fringe", "ring")) {
            val tone = LogoTones.toneOf(loaded(name))
            assertTrue("$name sits on the look's own tile", tone.ground == null && !tone.inset)
        }
    }
}
