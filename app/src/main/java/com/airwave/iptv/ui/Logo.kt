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
import coil3.BitmapImage
import coil3.compose.AsyncImage
import com.airwave.iptv.data.Channel

/**
 * Channel logos come in every shape: dark marks on nothing, white marks on nothing, and
 * finished artwork with its own background. Each is given the plate it reads best on.
 */
object LogoTones {
    val LightPlate = 0xFFF1ECDF.toInt()
    val DarkPlate = 0xFF17373A.toInt()
    private val cache = LruCache<String, Int>(6000)
    private val vivid = LruCache<String, Int>(6000)

    fun peek(url: String?): Int? = url?.let { cache.get(it) }

    /** The logo's own strongest colour, once the logo has been seen; null for a grey one. */
    fun vivid(url: String?): Int? = url?.let { vivid.get(it) }?.takeIf { it != 0 }

    fun remember(url: String, bitmap: Bitmap): Int {
        val tone = runCatching { toneOf(bitmap) }.getOrDefault(DarkPlate)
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

    fun toneOf(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return DarkPlate
        val corners = intArrayOf(bitmap.getPixel(1, 1), bitmap.getPixel(w - 2, 1), bitmap.getPixel(1, h - 2), bitmap.getPixel(w - 2, h - 2))
        if (corners.all { it ushr 24 > 245 } && corners.all { near(it, corners[0]) }) {
            return corners[0] or (0xFF shl 24) // finished artwork: carry its own background to the plate edge
        }
        var sum = 0.0
        var weight = 0.0
        val steps = 12
        for (gy in 0 until steps) for (gx in 0 until steps) {
            val p = bitmap.getPixel(((gx + 0.5f) * w / steps).toInt(), ((gy + 0.5f) * h / steps).toInt())
            val a = (p ushr 24) / 255.0
            if (a > 0.3) {
                sum += a * luminance(p)
                weight += a
            }
        }
        if (weight < 1.0) return DarkPlate
        return if (sum / weight < 0.45) LightPlate else DarkPlate
    }

    private fun luminance(p: Int) = (0.2126 * (p shr 16 and 0xFF) + 0.7152 * (p shr 8 and 0xFF) + 0.0722 * (p and 0xFF)) / 255.0

    private fun near(a: Int, b: Int): Boolean {
        val d = Math.abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + Math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + Math.abs((a and 0xFF) - (b and 0xFF))
        return d < 24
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
        // The dark plate is the look's own; a logo's carried background and the pale plate stay as they are.
        val plate = tone?.takeIf { it != LogoTones.DarkPlate }?.let(::Color) ?: Palette.tones.plate
        BoxWithConstraints(modifier.background(plate).sheen(), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = maxWidth * 0.13f, vertical = maxHeight * 0.14f),
                onSuccess = { state ->
                    if (tone == null) {
                        val bitmap = (state.result.image as? BitmapImage)?.bitmap
                        tone = if (bitmap != null) LogoTones.remember(url, bitmap) else LogoTones.DarkPlate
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
