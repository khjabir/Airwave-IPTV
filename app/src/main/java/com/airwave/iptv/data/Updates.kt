package com.airwave.iptv.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.airwave.iptv.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A newer build of the app than the one installed. */
data class Update(val version: String, val url: String, val bytes: Long)

/** Where a download of a new version has got to. */
sealed interface Install {
    data object Idle : Install
    data class Downloading(val percent: Int) : Install
    /** Android has the file and is asking whether to install it. */
    data object Confirm : Install
    data class Failed(val why: String) : Install
}

/**
 * An app installed from a file is never updated by a store, so Airwave looks for its own new
 * versions: once a day it reads the top folder of the project's GitHub repository (the same
 * AirwaveIPTV-x.y.apk the website offers) and its latest release, if it has any.
 *
 * Nothing is installed without asking twice: once here, and once by Android itself, which also
 * refuses any file that is not signed with the same key as the app already on the device.
 */
object Updates {
    val available = MutableStateFlow<Update?>(null)
    /** The offer is on screen. */
    val asking = MutableStateFlow(false)
    val install = MutableStateFlow<Install>(Install.Idle)
    val checking = MutableStateFlow(false)
    /** When the project was last asked, in epoch milliseconds; 0 for never. */
    val checkedAt = MutableStateFlow(0L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PREFS = "updates"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private val APK = Regex("""^AirwaveIPTV-(\d+(?:\.\d+)*)\.apk$""")

    fun installed(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"

    /** Looks for a newer version: at most once a day by itself, or now when asked [byHand]. */
    fun check(context: Context, byHand: Boolean = false) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val mine = installed(app)
        if (checkedAt.value == 0L) checkedAt.value = prefs.getLong("at", 0L)
        // What was found last time is still on offer after a restart.
        if (available.value == null) {
            val known = prefs.getString("version", null)
            val url = prefs.getString("url", null)
            if (known != null && url != null && isNewer(known, mine)) available.value = Update(known, url, prefs.getLong("bytes", 0L))
        }
        val fresh = System.currentTimeMillis() - checkedAt.value < DAY_MS
        if (checking.value || (fresh && !byHand)) {
            if (byHand && available.value != null) asking.value = true
            return
        }
        checking.value = true
        scope.launch {
            val repo = app.getString(R.string.repo)
            val found = listOfNotNull(
                fetch("https://api.github.com/repos/$repo/contents/")?.let { runCatching { newestInListing(it) }.getOrNull() },
                fetch("https://api.github.com/repos/$repo/releases/latest")?.let { runCatching { newestInRelease(it) }.getOrNull() },
            ).filter { isNewer(it.version, mine) }.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
            val now = System.currentTimeMillis()
            prefs.edit().putLong("at", now).apply {
                if (found != null) putString("version", found.version).putString("url", found.url).putLong("bytes", found.bytes)
                else remove("version").remove("url").remove("bytes")
            }.apply()
            checkedAt.value = now
            available.value = found
            if (found != null && (byHand || prefs.getString("skipped", null) != found.version)) asking.value = true
            checking.value = false
        }
    }

    /** "Not now": the offer is not repeated for this version, though Settings still shows it. */
    fun later(context: Context) {
        available.value?.let { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("skipped", it.version).apply() }
        asking.value = false
        if (install.value !is Install.Downloading) install.value = Install.Idle
    }

    /** Downloads the file straight into Android's installer, which then asks the viewer to confirm. */
    fun download(context: Context, update: Update) {
        if (install.value is Install.Downloading) return
        val app = context.applicationContext
        install.value = Install.Downloading(0)
        scope.launch {
            try {
                Repo.http.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
                    if (!response.isSuccessful) error("The download answered ${response.code}")
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0 } ?: update.bytes
                    val installer = app.packageManager.packageInstaller
                    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                        setAppPackageName(app.packageName)
                        if (total > 0) setSize(total)
                    }
                    val id = installer.createSession(params)
                    installer.openSession(id).use { session ->
                        session.openWrite("airwave.apk", 0, if (total > 0) total else -1).use { out ->
                            val input = body.byteStream()
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                done += n
                                if (total > 0) install.value = Install.Downloading((done * 100 / total).toInt().coerceIn(0, 100))
                            }
                            session.fsync(out)
                        }
                        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                        val result = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable)
                        session.commit(result.intentSender)
                    }
                }
                install.value = Install.Confirm
            } catch (e: Exception) {
                install.value = Install.Failed(e.message ?: "The download didn't finish")
            }
        }
    }

    private fun fetch(url: String): String? = runCatching {
        val request = Request.Builder().url(url).header("Accept", "application/vnd.github+json").header("User-Agent", "AirwaveIPTV").build()
        Repo.http.newCall(request).execute().use { if (it.isSuccessful) it.body.string() else null }
    }.getOrNull()

    /** The highest AirwaveIPTV-x.y.apk in a GitHub folder listing. */
    internal fun newestInListing(json: String): Update? {
        val files = JSONArray(json)
        var best: Update? = null
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i) ?: continue
            val version = APK.find(file.optString("name"))?.groupValues?.get(1) ?: continue
            val url = file.optString("download_url").takeIf { it.startsWith("https://") } ?: continue
            if (best == null || isNewer(version, best.version)) best = Update(version, url, file.optLong("size"))
        }
        return best
    }

    /** The APK attached to a GitHub release, with the version read from the file name or the tag. */
    internal fun newestInRelease(json: String): Update? {
        val release = JSONObject(json)
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk")) continue
            val url = asset.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: continue
            val version = APK.find(name)?.groupValues?.get(1) ?: Regex("""\d+(?:\.\d+)*""").find(release.optString("tag_name"))?.value ?: continue
            return Update(version, url, asset.optLong("size"))
        }
        return null
    }

    internal fun compareVersions(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }

    internal fun isNewer(a: String, than: String) = compareVersions(a, than) > 0
}

/** Hears back from Android's installer: it wants the viewer's yes, it finished, or it refused. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                val shown = confirm != null && runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                if (!shown) Updates.install.value = Install.Failed("Android couldn't show its install question")
            }
            PackageInstaller.STATUS_SUCCESS -> Updates.install.value = Install.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.install.value = Install.Idle // the viewer said no
            else -> Updates.install.value = Install.Failed(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.takeIf { it.isNotBlank() } ?: "Android refused the new version",
            )
        }
    }
}
