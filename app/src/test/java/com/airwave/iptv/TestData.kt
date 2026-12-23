package com.airwave.iptv

import android.graphics.BitmapFactory
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.transformations
import com.airwave.iptv.data.Catalog
import com.airwave.iptv.data.CatalogBuilder
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Extras
import com.airwave.iptv.data.Repo
import java.io.File
import java.io.IOException
import java.security.MessageDigest

object TestData {
    /** A folder holding a real index.m3u, index.language.m3u and streams.json, when one was passed in. */
    val realDir: File? = System.getProperty("iptv.data")?.let(::File)?.takeIf { File(it, "index.m3u").isFile }

    fun fixture(name: String) = File(javaClass.classLoader!!.getResource("fixture/$name")!!.toURI())

    fun fixtureChannels(): List<Channel> = Repo.buildFrom(fixture("index.m3u"), fixture("languages.m3u"), fixture("streams.json"))

    fun realChannels(): List<Channel>? = realDir?.let { dir ->
        Repo.buildFrom(File(dir, "index.m3u"), File(dir, "index.language.m3u").takeIf { it.isFile }, File(dir, "streams.json").takeIf { it.isFile })
    }

    /**
     * The catalogue the screens are shown with. On the real list, the app's own bundled extras are
     * applied as the app applies them, so a screenshot never shows a channel the app leaves out.
     */
    fun catalog(): Catalog {
        val real = realChannels()?.let { all ->
            File("src/main/assets/extra_channels.json").takeIf { it.isFile }?.let { CatalogBuilder.applyExtras(all, Extras.parse(it.readText())) } ?: all
        }
        return CatalogBuilder.organize(real ?: fixtureChannels(), System.currentTimeMillis() - 2 * 3_600_000L)
    }

    /** Serves logos from a local folder (files named by the SHA-1 of their address) so screenshots need no network. */
    @OptIn(DelicateCoilApi::class)
    fun installLocalLogos(context: PlatformContext) {
        val dir = System.getProperty("iptv.logos")?.let(::File)?.takeIf { it.isDirectory }
        val local = object : Interceptor {
            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                val url = chain.request.data as? String
                val file = if (dir != null && url != null) File(dir, sha1(url)) else null
                var bitmap = file?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }
                // As the app's own loader would: the logo is made fit for a dark tile on its way in.
                if (bitmap != null) for (step in chain.request.transformations) bitmap = step.transform(bitmap!!, coil3.size.Size.ORIGINAL)
                return if (bitmap != null) SuccessResult(bitmap.asImage(), chain.request, DataSource.DISK)
                else ErrorResult(null, chain.request, IOException("no local logo"))
            }
        }
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(local) }.build())
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
