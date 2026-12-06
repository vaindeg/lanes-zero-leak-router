package app.lanes.android.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** A release on GitHub with the Android package and its signature. */
data class Release(val version: String, val apkUrl: String, val sigUrl: String, val notes: String)

/**
 * Automatic updates, as on macOS: the latest GitHub release of vaindeg/lanes-zero-leak-router, the APK checked
 * against the same Ed25519 release key, then installed through PackageInstaller. On Android 12+ an app updating
 * itself installs without a prompt; the very first time Android asks once to allow installs from Lanes.
 */
object Updater {
    const val REPO = "vaindeg/lanes-zero-leak-router"
    /** The macOS release signer (App/Updater.swift), raw 32 bytes in base64. */
    const val PUBLIC_KEY = "F7YpCDf1LvYnLfGGl75U2CW3gzlqv72PIFP4kHYlW6Q="
    const val CHECK_EVERY_MS = 6 * 3600 * 1000L

    sealed class Phase {
        data object Idle : Phase()
        data object Checking : Phase()
        data object UpToDate : Phase()
        data class Available(val r: Release) : Phase()
        data class Downloading(val r: Release) : Phase()
        data class Failed(val why: String) : Phase()
    }

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastCheck = 0L

    /** "0.10.1" > "0.9.3"; a leading "v" and anything after "-" are ignored. */
    fun newer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Picks Lanes-<ver>.apk and its .sig from the GitHub release JSON; null if the release has no Android build. */
    fun parseRelease(json: String): Release? {
        val o = JSONObject(json)
        val ver = o.optString("tag_name").removePrefix("v").ifBlank { return null }
        val assets = o.optJSONArray("assets") ?: return null
        var apk: String? = null; var sig: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name"); val url = a.optString("browser_download_url")
            if (name == "Lanes-$ver.apk") apk = url
            if (name == "Lanes-$ver.apk.sig") sig = url
        }
        return if (apk != null && sig != null) Release(ver, apk, sig, o.optString("body")) else null
    }

    fun verifyFile(file: File, sigText: String, key: String = PUBLIC_KEY): Boolean {
        val sig = runCatching { Base64.getDecoder().decode(sigText.filterNot { it.isWhitespace() }) }.getOrNull() ?: return false
        val pk = Base64.getDecoder().decode(key)
        return Ed25519.verify(pk, sig) { md ->
            file.inputStream().use { inp ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
        }
    }

    private fun current(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** Checks now; with [install] (automatic updates on) a newer release goes straight to download and install. */
    fun check(ctx: Context, install: Boolean, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < CHECK_EVERY_MS) return
        if (_phase.value is Phase.Checking || _phase.value is Phase.Downloading) return
        lastCheck = now
        _phase.value = Phase.Checking
        val app = ctx.applicationContext
        io.launch {
            val r = runCatching { get("https://api.github.com/repos/$REPO/releases/latest").let(::parseRelease) }
            r.exceptionOrNull()?.let { _phase.value = Phase.Failed(it.message ?: "network"); return@launch }
            val rel = r.getOrNull()
            if (rel == null || !newer(rel.version, current(app))) { _phase.value = Phase.UpToDate; return@launch }
            _phase.value = Phase.Available(rel)
            if (install) download(app, rel)
        }
    }

    fun download(ctx: Context, rel: Release) {
        val app = ctx.applicationContext
        _phase.value = Phase.Downloading(rel)
        io.launch {
            val file = File(app.cacheDir, "update.apk")
            val result = runCatching {
                val sig = get(rel.sigUrl)
                save(rel.apkUrl, file)
                if (!verifyFile(file, sig)) { file.delete(); error("signature") }
                install(app, file)
            }
            result.exceptionOrNull()?.let { _phase.value = Phase.Failed(it.message ?: "error") }
        }
    }

    private fun install(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("lanes.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags)
            s.commit(intent.intentSender)
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Lanes-Android")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    private fun save(url: String, to: File) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 60_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Lanes-Android")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            c.inputStream.use { inp -> to.outputStream().use { inp.copyTo(it) } }
        } finally { c.disconnect() }
    }

    internal fun failed(why: String) { _phase.value = Phase.Failed(why) }
}

/** Install results. The first install from Lanes may need the user's OK: Android hands us its screen to show. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts as the new version
            else -> Updater.failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "install")
        }
    }
}
