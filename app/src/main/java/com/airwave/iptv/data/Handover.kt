package com.airwave.iptv.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One device's choices as text, to be read by another: favourites, own playlists, what is hidden, what
 * Home is built on, the look and the menu language. Never the PIN, and nothing about what was watched.
 * The web app writes and reads the same text (web/tv/setup.js).
 */
object Setup {
    private const val KIND = "airwave-setup"

    fun write(): String = JSONObject()
        .put("kind", KIND).put("v", 1)
        .put("favourites", JSONArray(UserStore.favourites.value))
        .put("lists", JSONArray().apply { for (l in UserStore.lists.value) put(JSONObject().put("name", l.name).put("url", l.url)) })
        .put("hiddenChannels", JSONArray(UserStore.hiddenChannels.value.toList()))
        .put("hiddenCategories", JSONArray(UserStore.hiddenCategories.value.toList()))
        .put("language", UserStore.homeLanguage.orEmpty()).put("country", UserStore.homeCountry.orEmpty())
        .put("look", UserStore.look.value.name.lowercase()).put("words", UserStore.tongue.value)
        .toString()

    class Taken(val favourites: Int, val lists: Int)

    /** Takes over what [text] says. Nothing already here is lost: favourites and lists are added to. Null when it is not a setup. */
    fun apply(context: Context, text: String): Taken? {
        val o = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
        if (o.optString("kind") != KIND) return null
        fun strings(key: String): List<String> = o.optJSONArray(key)?.let { a -> (0 until minOf(a.length(), 5_000)).mapNotNull { a.opt(it) as? String }.filter { it.length < 600 && '\n' !in it } }.orEmpty()
        val favourites = strings("favourites").filter { it.isNotEmpty() }
        if (favourites.isNotEmpty()) UserStore.mergeFavourites(favourites)
        var lists = 0
        o.optJSONArray("lists")?.let { a ->
            for (i in 0 until minOf(a.length(), 30)) {
                val l = a.optJSONObject(i) ?: continue
                val url = OwnList.link(l.optString("url")) ?: continue
                UserStore.addList(OwnList(clean(l.optString("name")).ifEmpty { OwnList.nameFrom(url) }, url)); lists++
            }
        }
        UserStore.mergeHidden(strings("hiddenChannels"), strings("hiddenCategories"))
        if (o.has("language") && o.has("country")) UserStore.setHome(clean(o.optString("language")).ifEmpty { null }, clean(o.optString("country")).ifEmpty { null })
        Look.entries.firstOrNull { it.name.equals(o.optString("look"), true) }?.let(UserStore::setLook)
        if (o.has("words")) { UserStore.setTongue(clean(o.optString("words"))); Words.use(context, UserStore.tongue.value) }
        return Taken(favourites.size, lists)
    }

    fun clean(text: String) = text.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(60)
}

/**
 * The receiving end of "Copy to another device": while its page is open, this device answers on the
 * home network, and only to someone who knows the four digits on its screen. The Airwave app on a
 * phone sends its setup; any other phone can open the address in its browser and type a playlist's
 * link, which beats typing it with a remote.
 */
class Receiver(context: Context) {
    sealed interface News {
        class Setup(val taken: com.airwave.iptv.data.Setup.Taken) : News
        class Playlist(val name: String) : News
    }
    class Open(val address: String, val code: String)

    private val app = context.applicationContext
    private val pool = Executors.newFixedThreadPool(3)
    private var server: ServerSocket? = null
    private var announced: NsdManager.RegistrationListener? = null
    private var wrong = 0
    private val _open = MutableStateFlow<Open?>(null)
    /** Where and with which digits this device can be reached; null until it is ready, or when there is no network. */
    val open: StateFlow<Open?> = _open
    private val _news = MutableStateFlow<News?>(null)
    val news: StateFlow<News?> = _news
    internal val port get() = server?.localPort ?: 0

    fun start(address: String? = whereAmI(app)) {
        if (address == null || server != null) return
        val s = runCatching { ServerSocket(PORT) }.recoverCatching { ServerSocket(0) }.getOrNull() ?: return
        server = s
        _open.value = Open("$address:${s.localPort}", newCode())
        Thread({
            while (!s.isClosed) {
                val guest = runCatching { s.accept() }.getOrNull() ?: break
                runCatching { pool.execute { runCatching { guest.use(::serve) } } }
            }
        }, "receiver").apply { isDaemon = true }.start()
        announce(s.localPort)
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        announced?.let { l -> runCatching { (app.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l) } }
        announced = null
        _open.value = null
        pool.shutdown()
    }

    private fun newCode() = "%04d".format(SecureRandom().nextInt(10_000))

    /** Lets the app on a phone find this device by itself. Where that fails, its address still works. */
    private fun announce(port: Int) = runCatching {
        val info = NsdServiceInfo().apply { serviceName = "Airwave ${deviceName(app)}".take(60); serviceType = SERVICE; setPort(port) }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { announced = null }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        (app.getSystemService(Context.NSD_SERVICE) as NsdManager).registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        announced = listener
    }

    // ------------------------------------------------------- a very small web server

    private fun serve(guest: Socket) {
        guest.soTimeout = 8_000
        val input = BufferedInputStream(guest.getInputStream())
        val out = guest.getOutputStream()
        val first = line(input) ?: return
        val (method, target) = first.split(' ').let { if (it.size < 2) return else it[0] to it[1] }
        var length = 0
        var code: String? = null
        for (i in 0 until 60) {
            val header = line(input) ?: return
            if (header.isEmpty()) break
            if (header.startsWith("content-length:", true)) length = header.substringAfter(':').trim().toIntOrNull() ?: 0
            if (header.startsWith("x-airwave-code:", true)) code = header.substringAfter(':')
        }
        val path = target.substringBefore('?')
        val asked = fields(target.substringAfter('?', ""))
        when {
            method == "GET" && path == "/" -> reply(out, 200, "text/html", page(code = asked["c"].orEmpty()))
            method == "POST" && (path == "/setup" || path == "/add") -> {
                if (length !in 1..MOST_BYTES) { reply(out, 413, "text/plain", "too long"); return }
                val body = ByteArray(length)
                var got = 0
                while (got < length) { val n = input.read(body, got, length - got); if (n < 0) return; got += n }
                val text = String(body)
                if (path == "/setup") {
                    if (!allowed(code)) { reply(out, 403, "text/plain", "wrong code"); return }
                    val taken = Setup.apply(app, text)
                    if (taken == null) reply(out, 400, "text/plain", "not a setup") else { _news.value = News.Setup(taken); reply(out, 200, "text/plain", "ok") }
                } else {
                    val form = fields(text)
                    val typed = form["link"].orEmpty()
                    if (!allowed(form["code"])) { reply(out, 403, "text/html", page(typed, form["name"].orEmpty(), tr("Those are not the digits on the other screen."))); return }
                    val taken = Setup.apply(app, typed)
                    val link = OwnList.link(typed)
                    when {
                        taken != null -> { _news.value = News.Setup(taken); reply(out, 200, "text/html", page(note = tr("Done. Look at the other screen."), done = true)) }
                        link == null -> reply(out, 400, "text/html", page(typed, form["name"].orEmpty(), tr("That is not a link. It should start with http:// or https://."), code = form["code"].orEmpty()))
                        else -> {
                            val list = OwnList(Setup.clean(form["name"].orEmpty()).ifEmpty { OwnList.nameFrom(link) }, link)
                            UserStore.addList(list)
                            _news.value = News.Playlist(list.name)
                            reply(out, 200, "text/html", page(note = tr("Done. Look at the other screen."), done = true))
                        }
                    }
                }
            }
            else -> reply(out, 404, "text/plain", "not here")
        }
    }

    /** Five wrong tries and the digits change, so they can't be found by trying them all. */
    @Synchronized private fun allowed(code: String?): Boolean {
        val now = _open.value ?: return false
        if (code != null && MessageDigest.isEqual(code.trim().toByteArray(), now.code.toByteArray())) { wrong = 0; return true }
        if (++wrong >= 5) { wrong = 0; _open.value = Open(now.address, newCode()) }
        return false
    }

    private fun line(input: BufferedInputStream): String? {
        val out = StringBuilder()
        while (out.length < 8_000) { val c = input.read(); if (c < 0) return null; if (c == '\n'.code) return out.toString().trimEnd('\r'); out.append(c.toChar()) }
        return null
    }

    private fun fields(text: String): Map<String, String> = text.split('&').filter { it.contains('=') }
        .associate { p -> p.substringBefore('=') to runCatching { URLDecoder.decode(p.substringAfter('='), "UTF-8") }.getOrDefault("") }

    private fun reply(out: OutputStream, status: Int, type: String, body: String) {
        val bytes = body.toByteArray()
        val word = when (status) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error" }
        out.write(
            ("HTTP/1.1 $status $word\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n" +
                "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'\r\n\r\n").toByteArray(),
        )
        out.write(bytes)
        out.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(typed: String = "", name: String = "", note: String = "", done: Boolean = false, code: String = "") = """<!doctype html><html lang="${Words.code}"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Airwave IPTV</title>
<style>:root{color-scheme:dark}body{margin:0 auto;max-width:30rem;padding:28px 20px;background:#000;color:#f7f2e6;font:17px/1.5 system-ui,sans-serif}
h1{font-size:1.4rem;margin:0 0 .4rem}p{color:#b9b4a8;margin:.2rem 0 1.4rem}label{display:block;margin:0 0 1.1rem;font-size:.95rem}
input,textarea{box-sizing:border-box;width:100%;margin-top:.35rem;padding:13px 14px;border-radius:12px;border:1px solid #34363c;background:#121316;color:inherit;font:inherit}
input:focus,textarea:focus{outline:2px solid #f0b445}button{width:100%;padding:14px;border:0;border-radius:999px;background:#f0b445;color:#140d02;font:600 1rem system-ui,sans-serif}
.note{color:#f0b445}</style>
<h1>${esc(tr("Send to {0}", deviceName(app)))}</h1>${if (note.isNotEmpty()) "<p class=\"note\">${esc(note)}</p>" else ""}""" +
        (if (done) "" else """<p>${esc(tr("Paste a playlist's link here and it appears on the other screen."))}</p>
<form method="post" action="/add"><label>${esc(tr("Playlist link, or a setup copied from the web app"))}<textarea name="link" rows="3" required autocapitalize="off" autocorrect="off" spellcheck="false">${esc(typed)}</textarea></label>
<label>${esc(tr("Name (you choose)"))}<input name="name" value="${esc(name)}" maxlength="60"></label>
<label>${esc(tr("The four digits on the other screen"))}<input name="code" value="${esc(code.filter { it.isDigit() }.take(4))}" inputmode="numeric" maxlength="4" required></label>
<button>${esc(tr("Send"))}</button></form>""")

    companion object {
        const val PORT = 8787
        const val SERVICE = "_airwave._tcp."
        private const val MOST_BYTES = 1_000_000

        internal var whereAmI: (Context) -> String? = ::homeAddress

        /** This device's address on the home network. */
        fun homeAddress(context: Context): String? = runCatching {
            val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            network.getLinkProperties(network.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && atHome(it) }?.hostAddress
        }.getOrNull()

        /** An address no one outside the home can have. A setup is sent to nowhere else. */
        fun atHome(address: InetAddress) = address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress

        fun deviceName(context: Context): String =
            (if (Build.VERSION.SDK_INT >= 25) runCatching { android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull() else null)
                ?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android"
    }
}

/** The sending end: finds devices whose Receive page is open, and sends this one's setup. */
class Sender(context: Context) {
    class Found(val name: String, val address: String)
    enum class Answer { Done, WrongCode, NotThere, NotAtHome }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found
    private var looking: NsdManager.DiscoveryListener? = null

    @Suppress("DEPRECATION") // the newer way needs Android 14
    fun look() {
        if (looking != null) return
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val waiting = ArrayDeque<NsdServiceInfo>()
        var busy = false
        fun next() { // older Androids can look into one at a time only
            if (busy) return
            val service = waiting.removeFirstOrNull() ?: return
            busy = true
            runCatching {
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, e: Int) { main.post { busy = false; next() } }
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val host = i.host
                        main.post {
                            if (host is Inet4Address) {
                                val f = Found(i.serviceName.removePrefix("Airwave ").ifEmpty { "Airwave" }, "${host.hostAddress}:${i.port}")
                                _found.value = _found.value.filter { it.address != f.address } + f
                            }
                            busy = false; next()
                        }
                    }
                })
            }.onFailure { busy = false }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) { main.post { waiting += i; next() } }
            override fun onServiceLost(i: NsdServiceInfo) { main.post { _found.value = _found.value.filter { it.name != i.serviceName.removePrefix("Airwave ") } } }
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { looking = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        looking = listener
        runCatching { nsd.discoverServices(Receiver.SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { looking = null }
    }

    fun stop() {
        looking?.let { l -> runCatching { (app.getSystemService(Context.NSD_SERVICE) as NsdManager).stopServiceDiscovery(l) } }
        looking = null
    }

    suspend fun send(address: String, code: String): Answer = withContext(Dispatchers.IO) {
        val typed = address.trim().removePrefix("http://").trimEnd('/')
        val host = typed.substringBefore(':')
        val port = typed.substringAfter(':', "").toIntOrNull() ?: Receiver.PORT
        // Digits only: a name could lead anywhere, and a setup can hold the links of paid playlists.
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host) || !runCatching { Receiver.atHome(InetAddress.getByName(host)) }.getOrDefault(false)) return@withContext Answer.NotAtHome
        val request = Request.Builder().url("http://$host:$port/setup").header("X-Airwave-Code", code.filter { it.isDigit() }).post(Setup.write().toRequestBody("application/json".toMediaType())).build()
        val client = Repo.http.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).followRedirects(false).build()
        try {
            client.newCall(request).execute().use { if (it.code == 200) Answer.Done else if (it.code == 403) Answer.WrongCode else Answer.NotThere }
        } catch (e: Exception) {
            Answer.NotThere
        }
    }
}
