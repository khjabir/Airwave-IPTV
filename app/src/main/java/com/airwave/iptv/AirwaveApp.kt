package com.airwave.iptv

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.airwave.iptv.data.Pin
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
import com.airwave.iptv.data.Checker
import com.airwave.iptv.data.Guide
import com.airwave.iptv.data.Reminders
import com.airwave.iptv.data.Words
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.UserStore
import java.util.concurrent.TimeUnit

/** Behind a PIN, the adult list closes when the whole app is left, however it was left. */
private object LockOnLeaving : Application.ActivityLifecycleCallbacks {
    private var showing = 0
    override fun onActivityStarted(a: Activity) { showing++ }
    override fun onActivityStopped(a: Activity) { if (--showing <= 0) { showing = 0; if (Pin.isSet.value) AdultGate.open = false } }
    override fun onActivityCreated(a: Activity, s: Bundle?) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}

class AirwaveApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        UserStore.init(this)
        Words.use(this, UserStore.tongue.value)
        Repo.init(this)
        Guide.init(this, getString(R.string.guide_url))
        Checker.init(this)
        Reminders.init(this)
        TvHome.start(this)
        registerActivityLifecycleCallbacks(LockOnLeaving)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        Words.use(this, UserStore.tongue.value) // the device's language may have changed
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
