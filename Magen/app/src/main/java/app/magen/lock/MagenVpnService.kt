package app.magen.lock

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import app.magen.lock.core.DnsFilter
import app.magen.lock.core.DnsOutcome
import app.magen.lock.core.DnsUpstream
import app.magen.lock.core.NetPolicy
import app.magen.lock.core.NetStatus
import app.magen.lock.core.RestartBudget
import app.magen.lock.core.UpstreamWatch
import app.magen.lock.core.VpnState
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The single local VPN engine (spec section 8): a DNS filter. The tunnel owns only its own DNS address (IPv4 and IPv6)
 * and routes nothing else, so all other traffic keeps using the normal network. Queries that arrive are judged by
 * [NetPolicy] (a blocked name gets "does not exist" locally and never leaves the phone); the rest go to the network's
 * own resolver over a socket that bypasses the tunnel. Magen and its Keeper are excluded from the tunnel (SelfGuard).
 *
 * Failure never strands the device: the service is not sticky, the tunnel disappears with it, and any engine error,
 * a silent resolver, revocation or a stop request closes the tunnel and name resolution returns to the normal path.
 * Nothing about the browsing (names, addresses) is stored or logged here; only counters are kept.
 */
class MagenVpnService : VpnService() {
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var running = false
    private var reader: Thread? = null
    private var pool: ThreadPoolExecutor? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private val writeLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        if (intent?.action == ACTION_STOP) release(failed = null) else start()
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        NetRuntime.state = VpnState.REVOKED
        release(failed = null, keepState = true, note = "revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
        release(failed = null, keepState = NetRuntime.state == VpnState.FAILED || NetRuntime.state == VpnState.REVOKED)
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---- start ---------------------------------------------------------------------------------------

    private fun start() {
        if (running) return
        NetRuntime.counters.reset()
        NetRuntime.lastError = null
        NetRuntime.state = VpnState.STARTING
        try {
            val mode = runCatching { Settings.Global.getString(contentResolver, "private_dns_mode") }.getOrNull()
            NetRuntime.privateDnsStrict = NetStatus.privateDnsConflict(mode)
            if (NetRuntime.privateDnsStrict) return fail("Private DNS is fixed to a host, so DNS would skip the filter. Nothing was changed.")

            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val upstream = SystemUpstream(this, cm)
            upstream.refresh()
            if (upstream.servers.isEmpty()) return fail("No network resolver to forward to.")

            val b = Builder().setSession("Magen").setMtu(MTU).setBlocking(true)
                .addAddress(V4_SELF, 24).addDnsServer(V4_DNS).addRoute(V4_DNS, 32)
                .addAddress(V6_SELF, 64).addDnsServer(V6_DNS).addRoute(V6_DNS, 128)
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
            val excluded = ArrayList<String>()
            for (p in NetPolicy.excludedPackages()) {
                try { b.addDisallowedApplication(p); excluded += p } catch (_: Exception) { /* not installed */ }
            }
            NetRuntime.excluded = excluded
            val pfd = b.establish() ?: return fail("Android did not allow the VPN (consent missing or revoked).")
            tun = pfd
            running = true
            NetRuntime.tunnelOpenCount++

            val watch = UpstreamWatch(giveUpMs = NetSettings.giveUpMs)
            val filter = DnsFilter({ ExtrasStore.netRules().also { NetRuntime.rulesActive = it.hasRules } }, upstream, InetAddress.getByName(V4_DNS).address, InetAddress.getByName(V6_DNS).address, NetRuntime.counters)
            val workers = ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128), java.util.concurrent.RejectedExecutionHandler { _, _ -> NetRuntime.counters.dropped.incrementAndGet() })
            workers.allowCoreThreadTimeOut(true)
            pool = workers
            registerNetworkCallback(cm, upstream)
            NetRuntime.alwaysOn = if (Build.VERSION.SDK_INT >= 29) runCatching { isAlwaysOn }.getOrNull() else null

            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            reader = Thread({ readLoop(input, output, filter, watch, upstream, workers) }, "magen-vpn-reader").also { it.isDaemon = true; it.start() }
            NetRuntime.state = VpnState.ACTIVE
            RuleStore.record("vpn_started", "vpn", System.currentTimeMillis(), "The local network filter is running.", "dns-only tunnel, excluded=${excluded.size}")
        } catch (t: Throwable) {
            fail("Engine start failed: ${t.javaClass.simpleName}")
        }
    }

    private fun fail(why: String) {
        release(failed = why)
    }

    private fun registerNetworkCallback(cm: ConnectivityManager, upstream: SystemUpstream) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = upstream.refresh()
            override fun onLost(network: Network) = upstream.refresh()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = upstream.refresh()
        }
        val req = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        runCatching { cm.registerNetworkCallback(req, cb); callback = cb }
    }

    private fun readLoop(input: FileInputStream, output: FileOutputStream, filter: DnsFilter, watch: UpstreamWatch, upstream: SystemUpstream, workers: ThreadPoolExecutor) {
        val buf = ByteArray(32767)
        try {
            while (running) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                val pkt = buf.copyOf(n)
                try {
                    workers.execute { serve(pkt, n, filter, output, watch, upstream) }
                } catch (_: RejectedExecutionException) {
                    NetRuntime.counters.dropped.incrementAndGet()
                }
            }
        } catch (e: IOException) {
            if (running) { release(failed = "Tunnel read failed."); return }
        } catch (t: Throwable) {
            release(failed = "Engine error: ${t.javaClass.simpleName}"); return
        }
        if (running) release(failed = "Tunnel closed unexpectedly.")
    }

    private fun serve(pkt: ByteArray, n: Int, filter: DnsFilter, output: FileOutputStream, watch: UpstreamWatch, upstream: SystemUpstream) {
        try {
            val r = filter.handle(pkt, n)
            r.reply?.let { synchronized(writeLock) { if (running) output.write(it) } }
            val verdict = when (r.outcome) {
                DnsOutcome.UPSTREAM_FAILED -> watch.result(false, System.currentTimeMillis())
                DnsOutcome.FORWARDED, DnsOutcome.PASSED -> watch.result(true, System.currentTimeMillis())
                else -> UpstreamWatch.Verdict.OK
            }
            when (verdict) {
                UpstreamWatch.Verdict.REFRESH -> upstream.refresh()
                UpstreamWatch.Verdict.GIVE_UP -> release(failed = "The resolver stopped answering; the tunnel was released.")
                UpstreamWatch.Verdict.OK -> {}
            }
        } catch (_: IOException) {
            // The tunnel was closed while an answer was being written: the release path already runs.
        } catch (t: Throwable) {
            release(failed = "Engine error: ${t.javaClass.simpleName}")
        }
    }

    // ---- release ---------------------------------------------------------------------------------------

    /** Closes the tunnel and stops the service. Safe to call from any thread, any number of times. */
    @Synchronized
    private fun release(failed: String?, keepState: Boolean = false, note: String? = null) {
        val wasRunning = running || tun != null
        running = false
        if (!keepState) NetRuntime.state = VpnState.STOPPING
        callback?.let { cb -> runCatching { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) } }
        callback = null
        pool?.shutdownNow(); pool = null
        runCatching { tun?.close() }
        tun = null
        reader?.interrupt(); reader = null
        if (failed != null) {
            NetRuntime.lastError = failed
            NetRuntime.state = VpnState.FAILED
            RuleStore.record("vpn_failed", "vpn", System.currentTimeMillis(), "The local network filter stopped and DNS is back on the normal path.", failed)
        } else if (!keepState) {
            NetRuntime.state = VpnState.OFF
        }
        if (wasRunning && failed == null) RuleStore.record("vpn_released", "vpn", System.currentTimeMillis(), "The local network filter was released.", note ?: "stopped")
        runCatching { stopSelf() }
        if (instance === this && !wasRunning) instance = null
    }

    companion object {
        const val ACTION_START = "app.magen.lock.vpn.START"
        const val ACTION_STOP = "app.magen.lock.vpn.STOP"
        const val V4_SELF = "10.255.255.2"
        const val V4_DNS = "10.255.255.1"
        const val V6_SELF = "fd6d:6167:656e::2"
        const val V6_DNS = "fd6d:6167:656e::1"
        private const val MTU = 1500

        @Volatile var instance: MagenVpnService? = null
    }
}

/** Forwards a query to the resolvers of the real network over sockets that bypass the tunnel. */
class SystemUpstream(private val vpn: VpnService, private val cm: ConnectivityManager) : DnsUpstream {
    @Volatile var servers: List<InetSocketAddress> = emptyList()

    @Suppress("DEPRECATION")
    fun refresh() {
        NetSettings.upstreamOverride?.let { servers = listOf(it); return }
        val nets = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList()).mapNotNull { n ->
            val c = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null
            else n to c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.sortedByDescending { it.second }
        val ours = setOf(InetAddress.getByName(MagenVpnService.V4_DNS), InetAddress.getByName(MagenVpnService.V6_DNS))
        val found = LinkedHashSet<InetAddress>()
        for ((n, _) in nets) cm.getLinkProperties(n)?.dnsServers?.forEach { if (it !in ours) found += it }
        servers = found.take(4).map { InetSocketAddress(it, 53) }
    }

    override fun query(payload: ByteArray): ByteArray? {
        for (s in servers.take(3)) {
            try {
                DatagramSocket().use { sock ->
                    vpn.protect(sock)
                    sock.soTimeout = TIMEOUT_MS
                    sock.connect(s)
                    sock.send(DatagramPacket(payload, payload.size))
                    val rb = ByteArray(4096)
                    val dp = DatagramPacket(rb, rb.size)
                    sock.receive(dp)
                    return rb.copyOf(dp.length)
                }
            } catch (_: IOException) {
                // try the next resolver
            }
        }
        return null
    }

    private companion object { const val TIMEOUT_MS = 2500 }
}

/** Starting and stopping the one engine. Stopping never needs consent and is never refused. */
object VpnController {
    private val budget = RestartBudget()

    /** The system's consent screen intent, or null when consent is already given. */
    fun consentIntent(ctx: Context): Intent? = VpnService.prepare(ctx)

    /** True when the service was started; false when the system's consent is still needed (state says so). */
    fun start(ctx: Context): Boolean {
        NetSettings.wanted = true
        if (consentIntent(ctx) != null) { NetRuntime.state = VpnState.NEEDS_CONSENT; return false }
        ctx.startService(Intent(ctx, MagenVpnService::class.java).setAction(MagenVpnService.ACTION_START))
        return true
    }

    fun stop(ctx: Context) {
        NetSettings.wanted = false
        val svc = MagenVpnService.instance
        if (svc != null) ctx.startService(Intent(ctx, MagenVpnService::class.java).setAction(MagenVpnService.ACTION_STOP))
        else if (NetRuntime.state != VpnState.FAILED) NetRuntime.state = VpnState.OFF
    }

    /** After a restart of the phone or the app: bring the filter back if it was on, a few times at most, only with consent already given. */
    fun resumeIfWanted(ctx: Context) {
        if (!NetSettings.wanted || MagenVpnService.instance != null) return
        if (consentIntent(ctx) != null) { NetRuntime.state = VpnState.NEEDS_CONSENT; return }
        if (!budget.tryAcquire(System.currentTimeMillis())) return
        runCatching { ctx.startService(Intent(ctx, MagenVpnService::class.java).setAction(MagenVpnService.ACTION_START)) }
    }
}
