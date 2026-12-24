package app.magen.lock

import android.app.UiAutomation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.magen.lock.core.Dns
import app.magen.lock.core.NetHealth
import app.magen.lock.core.NetReason
import app.magen.lock.core.NetStatus
import app.magen.lock.core.VpnState
import app.magen.lock.core.WebFilter
import app.magen.lock.fixture.Bus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The local network filter on a real Android (emulator): the real VpnService, with names looked up from ANOTHER app's
 * process (the test app) so they go through the tunnel. The "internet" is a fake resolver on loopback, so nothing here
 * depends on the network and every query that reaches it is visible. Environment problems FAIL these tests.
 */
@RunWith(AndroidJUnit4::class)
class VpnIntegrationTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context get() = inst.targetContext
    private lateinit var ua: UiAutomation
    private val testPkg = "app.magen.lock.test"

    private val results = ConcurrentHashMap<String, String>()
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getStringExtra("kind") == "dns") results[i.getStringExtra("key") ?: return] = i.getStringExtra("result") ?: ""
        }
    }

    // ---- the fake resolver ------------------------------------------------------------------------------------
    private val asked = Collections.synchronizedList(ArrayList<String>())
    private lateinit var server: DatagramSocket
    private val serverRuns = AtomicInteger()

    private fun startResolver() {
        server = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        Thread({
            val buf = ByteArray(1500)
            while (!server.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size); server.receive(p)
                    val q = buf.copyOf(p.length)
                    val question = Dns.parseQuery(q) ?: continue
                    asked += question.name + "|" + question.type
                    serverRuns.incrementAndGet()
                    server.send(DatagramPacket(answer(q, question), 0, answer(q, question).size, p.socketAddress))
                } catch (_: Exception) { }
            }
        }, "fake-resolver").also { it.isDaemon = true }.start()
        NetSettings.upstreamOverride = InetSocketAddress(InetAddress.getByName("127.0.0.1"), server.localPort)
    }

    /** Names under .test get 203.0.113.7 (A) or no data (AAAA); the answer is cached for one second only. */
    private fun answer(q: ByteArray, question: app.magen.lock.core.DnsQuestion): ByteArray {
        val head = Dns.reply(q, question, Dns.RCODE_NOERROR)
        if (question.type != Dns.TYPE_A) return head
        val rr = byteArrayOf(0xC0.toByte(), 0x0C, 0, 1, 0, 1, 0, 0, 0, 1, 0, 4, 203.toByte(), 0, 113, 7)
        val out = head + rr
        out[7] = 1
        return out
    }

    private fun askedNames(): List<String> = synchronized(asked) { asked.map { it.substringBefore('|') } }

    // ---- helpers --------------------------------------------------------------------------------------------------
    private fun shell(cmd: String): String {
        val pfd = ua.executeShellCommand(cmd)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun waitUntil(what: String, ms: Long = 30_000, block: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (runCatching(block).getOrDefault(false)) return; Thread.sleep(200) }
        fail("Timed out after ${ms}ms waiting for: $what [${diag()}]")
    }

    private fun diag() = "state=${NetRuntime.state} err=${NetRuntime.lastError} c=q${NetRuntime.counters.queries} b${NetRuntime.counters.blocked} f${NetRuntime.counters.forwarded} x${NetRuntime.counters.upstreamFailed} u${NetRuntime.counters.unidentified}"

    private fun probe(host: String): String {
        val key = host + "#" + SystemClock.uptimeMillis()
        ctx.sendBroadcast(Intent("app.magen.lock.test.PROBE").setClassName(testPkg, "app.magen.lock.fixture.DnsProbeReceiver").putExtra("host", host).putExtra("key", key))
        waitUntil("the probe of $host reported", 40_000) { results.containsKey(key) }
        return results.getValue(key)
    }

    /** A new VPN network needs a moment before apps' lookups reach it; wait until a harmless name resolves through it. */
    private fun warmUp() {
        var n = 0
        waitUntil("lookups reach the tunnel", 45_000) { probe("warmup-${n++}.test").startsWith("ok:") }
    }

    private fun startFilter(warm: Boolean = true) {
        assertTrue("consent for the VPN must be granted to the app under test", VpnController.consentIntent(ctx) == null)
        assertTrue(VpnController.start(ctx))
        waitUntil("the filter is active", 30_000) { NetRuntime.state == VpnState.ACTIVE }
        if (warm) warmUp()
    }

    private fun stopFilter() {
        VpnController.stop(ctx)
        waitUntil("the filter is released", 20_000) { MagenVpnService.instance == null && NetRuntime.state != VpnState.ACTIVE && NetRuntime.state != VpnState.STOPPING }
    }

    private fun vpnNetworks(): Int {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        return cm.allNetworks.count { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    private fun rules(on: Boolean = true, vararg domains: String, cats: Set<WebFilter.Category> = emptySet()) {
        ExtrasStore.webDomains.forEach { ExtrasStore.removeDomain(it) }
        WebFilter.Category.values().forEach { ExtrasStore.setCategory(it.name, it in cats) }
        domains.forEach { assertTrue(ExtrasStore.addDomain(it)) }
        ExtrasStore.setWebEnabled(on)
    }

    @Before
    fun setUp() {
        ua = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(Bus.REPORT), ContextCompat.RECEIVER_EXPORTED)
        shell("appops set ${ctx.packageName} ACTIVATE_VPN allow")
        NetSettings.giveUpMs = 90_000L
        NetRuntime.counters.reset()
        startResolver()
        rules(false)
    }

    @After
    fun tearDown() {
        runCatching { VpnController.stop(ctx) }
        runCatching { val end = SystemClock.uptimeMillis() + 15_000; while (MagenVpnService.instance != null && SystemClock.uptimeMillis() < end) Thread.sleep(100) }
        runCatching { rules(false) }
        NetSettings.upstreamOverride = null
        NetSettings.giveUpMs = 90_000L
        NetSettings.wanted = false
        runCatching { server.close() }
        runCatching { ctx.unregisterReceiver(receiver) }
    }

    // ---- tests -----------------------------------------------------------------------------------------------------

    @Test
    fun anAllowedNameIsResolvedThroughTheTunnelAndForwardedToTheResolver() {
        rules(true, "blocked-a.test")
        startFilter()
        assertTrue("the tunnel exists as a VPN network", vpnNetworks() >= 1)
        assertEquals("ok:203.0.113.7", probe("allowed-1.test"))
        assertTrue("the resolver saw the allowed name: ${askedNames()}", "allowed-1.test" in askedNames())
        assertTrue(NetRuntime.counters.forwarded.get() >= 1)
        assertTrue("AAAA queries travel through the filter too", NetRuntime.counters.aaaa.get() >= 1)
        assertEquals(NetHealth.FILTERING, NetStatus.health(NetRuntime.snapshot()))
        assertTrue("Magen is outside the tunnel (SelfGuard)", ctx.packageName in NetRuntime.excluded)
    }

    @Test
    fun aBlockedNameIsAnsweredOnTheDeviceAndNeverReachesTheResolver() {
        rules(true, "blocked-a.test")
        startFilter()
        assertEquals("unknown", probe("blocked-a.test"))
        assertEquals("unknown", probe("www.blocked-a.test"))
        assertEquals("ok:203.0.113.7", probe("not-blocked-a.test"))
        assertFalse("a blocked name never left the phone: ${askedNames()}", askedNames().any { it.endsWith("blocked-a.test") && !it.startsWith("not-") })
        assertTrue(NetRuntime.counters.blocked.get() >= 2)
        assertTrue(NetRuntime.counters.byReason(NetReason.DOMAIN_RULE) >= 2)
    }

    @Test
    fun categoriesAndKnownDohResolversAreRefused() {
        rules(true, cats = setOf(WebFilter.Category.ADULT))
        startFilter()
        assertEquals("unknown", probe("my-xxx-site.test"))
        assertEquals("unknown", probe("dns.google"))
        assertEquals("unknown", probe("use-application-dns.net"))
        assertTrue(askedNames().none { it == "my-xxx-site.test" || it == "dns.google" || it == "use-application-dns.net" })
        assertTrue(NetRuntime.counters.byReason(NetReason.CATEGORY) >= 1)
        assertTrue(NetRuntime.counters.byReason(NetReason.DOH_HOST) >= 1)
        assertTrue(NetRuntime.counters.byReason(NetReason.DOH_CANARY) >= 1)
    }

    @Test
    fun changingRulesWhileRunningNeedsNoRestartAndLeavesNoUnfilteredGap() {
        rules(true, "blocked-b.test")
        startFilter()
        val opened = NetRuntime.tunnelOpenCount
        // While other rules change, a blocked name asked over and over never gets through.
        for (i in 1..8) {
            ExtrasStore.addDomain("other-$i.test")
            assertEquals("round $i", "unknown", probe("round-$i.blocked-b.test"))
        }
        assertTrue(askedNames().none { it.endsWith("blocked-b.test") })
        // A rule that is added takes effect on the next name; one that is removed stops applying.
        ExtrasStore.addDomain("chg-1.test")
        assertEquals("unknown", probe("a.chg-1.test"))
        ExtrasStore.removeDomain("chg-1.test")
        assertEquals("ok:203.0.113.7", probe("b.chg-1.test"))
        assertEquals("the tunnel was not rebuilt", opened, NetRuntime.tunnelOpenCount)
        assertEquals(VpnState.ACTIVE, NetRuntime.state)
    }

    @Test
    fun withFilteringOffTheTunnelOnlyPassesNamesOn() {
        rules(false, "blocked-c.test")
        startFilter()
        assertEquals("ok:203.0.113.7", probe("blocked-c.test"))
        assertEquals(NetHealth.VPN_ONLY, NetStatus.health(NetRuntime.snapshot()))
        assertTrue(NetRuntime.counters.passed.get() >= 1)
        assertEquals(0, NetRuntime.counters.blocked.get())
    }

    @Test
    fun stoppingReleasesTheTunnelAndStartingAgainWorks() {
        rules(true, "blocked-d.test")
        startFilter()
        assertEquals("ok:203.0.113.7", probe("before-stop.test"))
        val opened = NetRuntime.tunnelOpenCount
        stopFilter()
        assertEquals(VpnState.OFF, NetRuntime.state)
        assertEquals("no VPN network is left", 0, vpnNetworks())
        assertFalse("the person's wish is cleared by a stop", NetSettings.wanted)
        VpnController.stop(ctx)                                // stopping twice is harmless
        startFilter()
        assertEquals(opened + 1, NetRuntime.tunnelOpenCount)
        assertEquals("unknown", probe("blocked-d.test"))
        assertEquals("ok:203.0.113.7", probe("after-restart.test"))
    }

    @Test
    fun aResolverThatStopsAnsweringIsReportedAndTheTunnelReleasesItself() {
        rules(true, "blocked-e.test")
        NetSettings.giveUpMs = 8_000L
        NetSettings.upstreamOverride = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 1)   // nothing listens: every query fails
        startFilter(warm = false)
        assertEquals("unknown", probe("fail-1.test"))
        assertTrue("the failure is counted", NetRuntime.counters.upstreamFailed.get() >= 1)
        assertEquals("rules still apply while the resolver is down", "unknown", probe("blocked-e.test"))
        assertTrue(NetRuntime.counters.blocked.get() >= 1)
        var i = 2
        waitUntil("the tunnel releases itself", 90_000) { if (NetRuntime.state == VpnState.ACTIVE) probe("fail-${i++}.test"); NetRuntime.state == VpnState.FAILED }
        assertTrue("the reason is stated: ${NetRuntime.lastError}", NetRuntime.lastError?.contains("resolver") == true)
        waitUntil("the service is gone", 15_000) { MagenVpnService.instance == null }
        assertEquals("no VPN network is left: DNS is back on the normal path", 0, vpnNetworks())
        assertEquals(NetHealth.FAILED, NetStatus.health(NetRuntime.snapshot()))
    }

    @Test
    fun magenItselfIsNeverFilteredAndNothingIsRecordedAboutBrowsing() {
        rules(true, "blocked-f.test")
        startFilter()
        assertEquals("unknown", probe("probe-marker-one.blocked-f.test"))
        assertEquals("ok:203.0.113.7", probe("probe-marker-two.test"))
        val before = NetRuntime.counters.queries.get()
        runCatching { InetAddress.getAllByName("probe-marker-self.blocked-f.test") }   // Magen's own process: outside the tunnel
        Thread.sleep(500)
        assertEquals("a lookup from Magen's own process never reaches its own filter", before, NetRuntime.counters.queries.get())
        stopFilter()
        // Nothing the person looked up is in any event, any preference, any file, or the system log.
        val markers = listOf("probe-marker-one", "probe-marker-two", "probe-marker-self")
        val dump = StringBuilder()
        RuleStore.events.forEach { dump.append(it.toString()).append(it.message).append(it.technical) }
        EventLog.events.forEach { dump.append(it.toString()) }
        markers.forEach { assertFalse("an event mentions $it", dump.contains(it)) }
        val root = File(ctx.applicationInfo.dataDir)
        root.walkTopDown().filter { it.isFile && it.length() < 2_000_000 }.forEach { f ->
            val text = runCatching { f.readText(Charsets.ISO_8859_1) }.getOrDefault("")
            markers.forEach { assertFalse("${f.name} mentions $it", text.contains(it)) }
        }
        val log = shell("logcat -d")
        markers.forEach { assertFalse("the system log mentions $it", log.contains(it)) }
        val prefs = ctx.getSharedPreferences("magen_net", Context.MODE_PRIVATE).all.keys
        assertTrue("only the two settings are stored: $prefs", prefs.all { it == "wanted" || it == "dohGuard" })
        assertNotNull(NetRuntime.snapshot())
    }
}
