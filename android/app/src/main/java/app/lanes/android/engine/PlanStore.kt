package app.lanes.android.engine

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** A ready-made site group from the macOS list (assets/presets.json, made by Tools/export-presets.py). */
data class Preset(val name: String, val domains: List<String>, val direct: Boolean)

/**
 * The saved setup, shared by every screen. Each change is written at once and, while the tunnel runs, applied to it
 * (the engine reloads in place, the VPN stays up).
 */
object PlanStore {
    private const val FILE = "lanes.json"
    private val _saved = MutableStateFlow(Saved())
    val saved: StateFlow<Saved> = _saved
    private val _busy = MutableStateFlow(false)
    /** A subscription is loading. */
    val busy: StateFlow<Boolean> = _busy
    private var app: Context? = null
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        val f = ctx.filesDir.resolve(FILE)
        var s = Saved.fromJson(if (f.exists()) f.readText() else null)
        // Lanes' own device id for panels with a device limit: random, made once, never derived from the phone.
        if (s.hwid.isBlank()) s = s.copy(hwid = UUID.randomUUID().toString().replace("-", ""))
        _saved.value = s
        write(s)
    }

    fun load(ctx: Context): Plan { init(ctx); return _saved.value.plan() }

    @Synchronized
    fun update(change: (Saved) -> Saved) {
        val old = _saved.value
        val new = change(old)
        if (new == old) return
        _saved.value = new
        write(new)
        val ctx = app ?: return
        if (new.plan() != old.plan() && LanesVpnService.state.value == LanesVpnService.State.On) {
            LanesVpnService.start(ctx, EngineConfig.build(new.plan(), ctx.packageName))
        }
    }

    private fun write(s: Saved) {
        val ctx = app ?: return
        val f = ctx.filesDir.resolve(FILE)
        val tmp = ctx.filesDir.resolve("$FILE.tmp")
        tmp.writeText(s.toJson())
        tmp.renameTo(f)
    }

    fun presets(ctx: Context): List<Preset> = runCatching {
        val a = JSONArray(ctx.assets.open("presets.json").bufferedReader().readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); val d = o.getJSONArray("domains")
            Preset(o.getString("name"), (0 until d.length()).map(d::getString), o.optBoolean("direct"))
        }
    }.getOrDefault(emptyList())

    // ---- subscriptions ----

    /** Adds a subscription link, or a share link / several pasted by hand, and loads it. */
    fun add(text: String, onDone: (String?) -> Unit = {}) {
        val t = text.trim()
        if (t.startsWith("http://") || t.startsWith("https://")) {
            val sub = Subscription(UUID.randomUUID().toString(), t)
            update { it.copy(subs = it.subs + sub) }
            refresh(sub.id, onDone)
        } else {
            val found = ShareLink.parseSubscription(t)
            if (found.isEmpty()) { onDone("nothing"); return }
            update { it.copy(manual = (it.manual.trimEnd() + "\n" + t).trim()) }
            onDone(null)
        }
    }

    fun remove(id: String) = update { s -> s.copy(subs = s.subs.filterNot { it.id == id }) }

    fun refreshAll(onDone: (String?) -> Unit = {}) {
        val ids = _saved.value.subs.map { it.id }
        if (ids.isEmpty()) { onDone(null); return }
        var left = ids.size; var firstError: String? = null
        ids.forEach { id -> refresh(id) { e -> synchronized(this) { if (e != null && firstError == null) firstError = e; if (--left == 0) onDone(firstError) } } }
    }

    fun refresh(id: String, onDone: (String?) -> Unit = {}) {
        val sub = _saved.value.subs.firstOrNull { it.id == id } ?: return onDone(null)
        _busy.value = true
        io.launch {
            val result = runCatching { fetch(sub.url, _saved.value.hwid) }
            update { s ->
                s.copy(subs = s.subs.map { x ->
                    if (x.id != id) x
                    else result.fold(
                        { (body, title) -> x.copy(body = body, name = title ?: x.name, updated = System.currentTimeMillis(), error = null) },
                        { e -> x.copy(error = e.message ?: "error") },
                    )
                })
            }
            _busy.value = false
            onDone(result.exceptionOrNull()?.message)
        }
    }

    /**
     * Loads a subscription the way the macOS app does with «same device as Happ» off: a v2rayN user agent and the
     * device headers panels with a device limit want, with Lanes' own random id. Body capped at 5 MB.
     */
    fun fetch(url: String, hwid: String): Pair<String, String?> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "v2rayN/7.10 Lanes-Android/${versionName()}")
        c.setRequestProperty("x-hwid", hwid)
        c.setRequestProperty("x-device-os", "Android")
        c.setRequestProperty("x-ver-os", Build.VERSION.RELEASE ?: "")
        c.setRequestProperty("x-device-model", "Android Lanes")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { inp ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 5_000_000) error("too big")
                }
            }
            val body = out.toString(Charsets.UTF_8.name())
            if (ShareLink.parseSubscription(body).isEmpty()) error("no servers")
            return body to title(c.getHeaderField("profile-title"))
        } finally { c.disconnect() }
    }

    /** profile-title, plain or "base64:…". */
    private fun title(h: String?): String? {
        if (h.isNullOrBlank()) return null
        if (h.startsWith("base64:")) return runCatching { String(java.util.Base64.getDecoder().decode(h.removePrefix("base64:").trim())) }.getOrNull()
        return h.take(60)
    }

    private fun versionName(): String = app?.let { runCatching { it.packageManager.getPackageInfo(it.packageName, 0).versionName }.getOrNull() } ?: "0"
}
