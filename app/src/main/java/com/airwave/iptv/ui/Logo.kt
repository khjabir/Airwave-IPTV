package com.airwave.iptv.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import com.airwave.iptv.data.Channel

/**
 * What a tile needs to know about its logo once it has arrived. The logo itself has by then been
 * made fit for a dark tile ([LogoDressing], by the rules in [LogoDress]); what is left to settle
 * is the tile: whether the logo has a dark ground of its own to carry to the tile's edge, or is a
 * picture to show as a small card.
 */
class LogoTone(val ground: Int?, val inset: Boolean, val aspect: Float)

/**
 * Redraws a logo for a dark tile as it is loaded, away from the main thread: dark lettering
 * turned light, white paper taken away. Coil keeps the result, so each logo is redrawn once.
 */
object LogoDressing : Transformation() {
    override val cacheKey = "airwave-logo-dress-1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w < 2 || h < 2 || w.toLong() * h > 1_200_000) return input // (logos are decoded at the size of their tile, so this is never near)
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        val verdict = LogoDress.read(px, w, h)
        if (verdict.kind != LogoDress.Kind.Ink && verdict.kind != LogoDress.Kind.Paper) return input
        LogoDress.dress(px, w, h, verdict)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, w, 0, 0, w, h) }
    }
}

object LogoTones {
    private val Plain = LogoTone(null, false, 1f)
    private val cache = LruCache<String, LogoTone>(6000)
    private val vivid = LruCache<String, Int>(6000)

    fun peek(url: String?): LogoTone? = url?.let { cache.get(it) }

    /** The logo's own strongest colour, once the logo has been seen; null for a grey one. */
    fun vivid(url: String?): Int? = url?.let { vivid.get(it) }?.takeIf { it != 0 }

    fun remember(url: String, bitmap: Bitmap): LogoTone {
        val tone = runCatching { toneOf(bitmap) }.getOrDefault(Plain)
        cache.put(url, tone)
        vivid.put(url, runCatching { vividOf(bitmap) }.getOrDefault(0))
        return tone
    }

    /**
     * The colour a logo is mostly made of, grey aside: the fullest of twelve slices of the colour
     * wheel, averaged. Read from the same few pixels the plate is chosen by, once per logo.
     * 0 when the logo has no colour to speak of.
     */
    fun vividOf(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return 0
        val weight = FloatArray(12)
        val red = FloatArray(12); val green = FloatArray(12); val blue = FloatArray(12)
        val hsv = FloatArray(3)
        val steps = 12
        for (gy in 0 until steps) for (gx in 0 until steps) {
            val p = bitmap.getPixel(((gx + 0.5f) * w / steps).toInt(), ((gy + 0.5f) * h / steps).toInt())
            val a = (p ushr 24) / 255f
            if (a < 0.5f) continue
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.35f || hsv[2] < 0.3f) continue
            val slice = (hsv[0] / 30f).toInt() % 12
            val by = a * hsv[1] * hsv[2]
            weight[slice] += by
            red[slice] += by * (p shr 16 and 0xFF); green[slice] += by * (p shr 8 and 0xFF); blue[slice] += by * (p and 0xFF)
        }
        val best = weight.indices.maxBy { weight[it] }
        if (weight[best] < 1.5f) return 0 // a speck of colour in a grey logo is not its colour
        val by = weight[best]
        return android.graphics.Color.rgb((red[best] / by).toInt(), (green[best] / by).toInt(), (blue[best] / by).toInt())
    }

    /**
     * The tile for a logo already made fit for one. Read from a few pixels round its edge: the
     * same colour all the way round, corners included, is a ground of its own. A dark one is
     * carried to the tile's edge; a bright one, or a picture with no see-through part, stays a card.
     */
    fun toneOf(bitmap: Bitmap): LogoTone {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return Plain
        val aspect = w.toFloat() / h
        val g = LogoDress.GRID
        fun at(gx: Int, gy: Int) = bitmap.getPixel(((gx + 0.5f) * w / g).toInt().coerceIn(0, w - 1), ((gy + 0.5f) * h / g).toInt().coerceIn(0, h - 1))
        val ring = ArrayList<Int>(4 * g)
        for (i in 0 until g) { ring.add(at(i, 0)); ring.add(at(i, g - 1)) }
        for (i in 1 until g - 1) { ring.add(at(0, i)); ring.add(at(g - 1, i)) }
        fun middle(shift: Int): Int { val v = ring.map { it shr shift and 0xFF }.sorted(); return (v[v.size / 2 - 1] + v[v.size / 2]) / 2 }
        val r = middle(16); val gr = middle(8); val b = middle(0)
        fun near(p: Int) = p ushr 24 > 230 && Math.abs((p shr 16 and 0xFF) - r) + Math.abs((p shr 8 and 0xFF) - gr) + Math.abs((p and 0xFF) - b) < 31
        val corners = listOf(at(0, 0), at(g - 1, 0), at(0, g - 1), at(g - 1, g - 1)).count { near(it) }
        if (corners == 4 && ring.count { near(it) } >= 0.75 * ring.size) {
            val dark = LogoDress.shows(r / 255.0, gr / 255.0, b / 255.0) <= 0.3
            return if (dark) LogoTone(android.graphics.Color.rgb(r, gr, b), false, aspect) else LogoTone(null, true, aspect)
        }
        for (gy in 0 until 12) for (gx in 0 until 12) {
            if (bitmap.getPixel(((gx + 0.5f) * w / 12).toInt(), ((gy + 0.5f) * h / 12).toInt()) ushr 24 < 230) return LogoTone(null, false, aspect)
        }
        return LogoTone(null, true, aspect) // a picture with no see-through part
    }
}

private val InitialTints = longArrayOf(0xFF1F4A4D, 0xFF3B4A2A, 0xFF4A2F3F, 0xFF5A3A22, 0xFF2D3F5C, 0xFF21494C)

private fun initialTint(name: String) = InitialTints[(name.hashCode() and 0x7FFFFFFF) % InitialTints.size]

/**
 * The light a channel lends the page in the Glass look: its logo's own colour, or the colour of
 * its initials plate, brought to an even strength so no channel floods the screen and none vanishes.
 * Unspecified when the logo is grey or has not arrived yet; the page then keeps its own light.
 */
fun lightOf(channel: Channel): Color {
    val from = LogoTones.vivid(channel.logo) ?: if (channel.logo == null) initialTint(channel.name).toInt() else return Color.Unspecified
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(from, hsv)
    hsv[1] = hsv[1].coerceIn(0.55f, 0.85f)
    hsv[2] = 0.82f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
fun LogoPlate(channel: Channel, modifier: Modifier = Modifier) {
    val url = channel.logo
    var tone by remember(url) { mutableStateOf(LogoTones.peek(url)) }
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        BoxWithConstraints(modifier.background(Color(initialTint(channel.name))).sheen(), contentAlignment = Alignment.Center) {
            Txt(initials(channel.name), style = Type.heading.copy(fontSize = (maxHeight.value * 0.36f).sp), color = Palette.Cotton.copy(alpha = 0.92f), maxLines = 1)
        }
    } else {
        // The tile is dark in every look. A logo with a dark ground of its own lends it to the whole tile.
        val plate = tone?.ground?.let(::Color) ?: Palette.tones.plate
        val context = LocalPlatformContext.current
        val request = remember(url) { ImageRequest.Builder(context).data(url).transformations(LogoDressing).build() }
        BoxWithConstraints(modifier.background(plate).sheen(), contentAlignment = Alignment.Center) {
            val wide = maxWidth * 0.74f
            val high = maxHeight * 0.72f
            val card = tone?.takeIf { it.inset }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                // A picture with its own ground sits on the tile as a small card with rounded corners, so it is sized to itself.
                modifier = if (card != null) Modifier.sizeIn(maxWidth = wide, maxHeight = high).aspectRatio(card.aspect, matchHeightConstraintsFirst = card.aspect < wide / high).clip(RoundedCornerShape(4.dp))
                else Modifier.fillMaxSize().padding(horizontal = (maxWidth - wide) / 2, vertical = (maxHeight - high) / 2),
                onSuccess = { state ->
                    if (tone == null) {
                        val bitmap = (state.result.image as? BitmapImage)?.bitmap
                        tone = if (bitmap != null) LogoTones.remember(url, bitmap) else LogoTone(null, false, 1f)
                    }
                },
                onError = { failed = true },
            )
        }
    }
}

private val Sheen = Brush.verticalGradient(0f to Color(0x24FFFFFF), 0.55f to Color.Transparent)

/** Glass only: light catching the upper half of a plate. One gradient, drawn with the plate. */
private fun Modifier.sheen(): Modifier = if (Palette.tones.edge == null) this else drawBehind { drawRect(Sheen) }

/** "Mazhavil Manorama" -> "MM", "24 News" -> "24". */
fun initials(name: String): String {
    val words = name.split(' ', '-', '.', '_').filter { it.isNotBlank() }
    if (words.isEmpty()) return "?"
    val first = words[0]
    if (first[0].isDigit()) return first.takeWhile { it.isDigit() }.take(3)
    return if (words.size == 1) first.take(2).uppercase() else "${first[0]}${words[1][0]}".uppercase()
}
