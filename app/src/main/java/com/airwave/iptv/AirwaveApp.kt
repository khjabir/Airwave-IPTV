package com.airwave.iptv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.UserStore
import java.util.concurrent.TimeUnit

class AirwaveApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        UserStore.init(this)
        Repo.init(this)
        Guide.init(this, getString(R.string.guide_url))
        TvHome.start(this)
    }

    /** Logos: small, many, from slow hosts. Keep them on disk and give up quickly on dead ones. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val client = Repo.http.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", "AirwaveIPTV (Android)").build())
            }
            .build()
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { client }))
                add(SvgDecoder.Factory())
            }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("logos")).maxSizeBytes(64L * 1024 * 1024).build() }
            .allowHardware(false) // plates read a few pixels of each logo to pick their colour
            .crossfade(140)
            .build()
    }
}
