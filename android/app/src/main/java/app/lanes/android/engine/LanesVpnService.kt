package app.lanes.android.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Android tunnel: a VpnService that runs the sing-box engine (libbox) in-process. Lanes builds the config
 * (EngineConfig), the engine asks for the TUN through openTun, and per-app / per-site routing happens in the engine.
 */
class LanesVpnService : VpnService(), PlatformInterface, CommandServerHandler {
    enum class State { Off, Connecting, On, Failed }

    companion object {
        const val ACTION_START = "app.lanes.START"
        const val ACTION_STOP = "app.lanes.STOP"
        const val EXTRA_CONFIG = "config"
        private const val CHANNEL = "tunnel"
        private val _state = MutableStateFlow(State.Off)
        val state: StateFlow<State> = _state
        var lastError: String? = null; private set
        private var setupDone = false

        fun start(ctx: Context, config: String) {
            val i = Intent(ctx, LanesVpnService::class.java).setAction(ACTION_START).putExtra(EXTRA_CONFIG, config)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, LanesVpnService::class.java).setAction(ACTION_STOP)) }
    }

    private var server: CommandServer? = null
    private var tun: ParcelFileDescriptor? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        val config = intent?.getStringExtra(EXTRA_CONFIG) ?: return START_NOT_STICKY
        foreground("Connecting…")
        _state.value = State.Connecting
        Thread {
            try {
                ensureSetup()
                val s = server ?: Libbox.newCommandServer(this, this).also { it.start(); server = it }
                s.startOrReloadService(config, OverrideOptions())
                lastError = null
                _state.value = State.On
                foreground("Protected")
            } catch (e: Exception) {
                lastError = e.message
                _state.value = State.Failed
                shutdown(keepState = true)
            }
        }.start()
        return START_STICKY
    }

    private fun ensureSetup() {
        if (setupDone) return
        Libbox.setup(SetupOptions().apply {
            basePath = filesDir.path
            workingPath = getExternalFilesDir(null)?.path ?: filesDir.path
            tempPath = cacheDir.path
            fixAndroidStack = true
        })
        setupDone = true
    }

    private fun shutdown(keepState: Boolean = false) {
        runCatching { server?.closeService() }
        runCatching { tun?.close() }
        tun = null
        if (!keepState) _state.value = State.Off
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() = shutdown()
    override fun onDestroy() { runCatching { server?.close() }; server = null; super.onDestroy() }

    private fun foreground(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Tunnel", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        val off = PendingIntent.getService(this, 1, Intent(this, LanesVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_lock_lock).setContentTitle("Lanes")
            .setContentText(text).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", off).build()).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) else startForeground(1, n)
    }

    // ---- PlatformInterface ----
    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) error("VPN permission not granted")
        val b = Builder().setSession("Lanes").setMtu(options.mtu)
        options.inet4Address.let { while (it.hasNext()) { val p = it.next(); b.addAddress(p.address(), p.prefix()) } }
        options.inet6Address.let { while (it.hasNext()) { val p = it.next(); b.addAddress(p.address(), p.prefix()) } }
        if (options.autoRoute) {
            b.addDnsServer(options.dnsServerAddress.value)
            b.addRoute("0.0.0.0", 0); b.addRoute("::", 0)
            options.excludePackage.forEachString { runCatching { b.addDisallowedApplication(it) } }
        }
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        val pfd = b.establish() ?: error("Android refused the VPN interface")
        tun = pfd
        return pfd.fd
    }

    private fun StringIterator.forEachString(f: (String) -> Unit) { while (hasNext()) f(next()) }
    private val io.nekohasekai.libbox.StringIterator.value: String get() = if (hasNext()) next() else "172.19.0.2"

    override fun autoDetectInterfaceControl(fd: Int) { protect(fd) }
    override fun usePlatformAutoDetectInterfaceControl() = true

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = report(cm, network, listener)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = report(cm, network, listener)
            override fun onLost(network: Network) = listener.updateDefaultInterface("", -1, false, false)
        }
        netCallback = cb
        cm.registerBestMatchingNetworkCallback(
            android.net.NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), cb, android.os.Handler(mainLooper))
    }

    private fun report(cm: ConnectivityManager, n: Network, l: InterfaceUpdateListener) {
        val lp = cm.getLinkProperties(n) ?: return
        val name = lp.interfaceName ?: return
        val idx = runCatching { java.net.NetworkInterface.getByName(name)?.index ?: -1 }.getOrDefault(-1)
        val caps = cm.getNetworkCapabilities(n)
        l.updateDefaultInterface(name, idx, caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true, false)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        netCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        netCallback = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator = error("not used: the default interface monitor is on")
    override fun underNetworkExtension() = false
    override fun includeAllNetworks() = false
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun readWIFIState(): WIFIState? = null
    override fun clearDNSCache() {}
    override fun findConnectionOwner(p: Int, sa: String, sp: Int, da: String, dp: Int): ConnectionOwner = error("not used")
    override fun sendNotification(notification: io.nekohasekai.libbox.Notification) {}
    override fun cancelNotification(identifier: String, typeID: Int) {}
    override fun startNeighborMonitor(listener: NeighborUpdateListener) {}
    override fun closeNeighborMonitor(listener: NeighborUpdateListener) {}
    override fun registerMyInterface(name: String) {}
    override fun usePlatformShell() = false
    override fun checkPlatformShell() = error("not supported")
    override fun openShellSession(u: io.nekohasekai.libbox.PlatformUser, c: String, e: StringIterator, t: String, r: Int, cl: Int) = error("not supported")
    override fun lookupUser(username: String) = error("not supported")
    override fun lookupSFTPServer() = error("not supported")
    override fun readSystemSSHHostKey() = error("not supported")
    override fun tailscaleHostname() = "lanes"
    override fun usePlatformBridge() = false
    override fun createBridge(options: io.nekohasekai.libbox.BridgeOptions) = error("not supported")

    // ---- CommandServerHandler ----
    override fun serviceStop() = shutdown()
    override fun serviceReload() {}
    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus()
    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun triggerNativeCrash() {}
    override fun writeDebugMessage(message: String) {}
    override fun connectSSHAgent(): Int = error("not supported")
}
