package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source-level guarantees of the network filter: privacy, one engine, release paths, no TLS interception. */
class NetWiringTest {
    private fun file(rel: String): File {
        var d: File? = File("").absoluteFile
        while (d != null) {
            val f = File(d, rel); if (f.exists()) return f
            val g = File(d, "app/$rel"); if (g.exists()) return g
            d = d.parentFile
        }
        throw AssertionError("missing $rel")
    }
    private fun main(rel: String) = file("src/main/java/app/magen/lock/$rel").readText()

    private val netFiles get() = listOf("MagenVpnService.kt", "NetSettings.kt", "core/Dns.kt", "core/IpPackets.kt", "core/NetPolicy.kt", "core/DnsFilter.kt", "core/NetDiagnostics.kt").map { it to main(it) }

    @Test fun nothingAboutBrowsingIsLoggedStoredOrSent() {
        for ((n, s) in netFiles) {
            for (bad in listOf("android.util.Log", "Log.d(", "Log.i(", "Log.w(", "Log.e(", "println(", "EventLog.record", "FileWriter", "openFileOutput", "writeText", "HttpURLConnection", "HttpsURLConnection", "java.net.URL(", "OkHttp", "Socket(\"")) {
                assertFalse("$n must not use $bad", s.contains(bad))
            }
        }
    }

    @Test fun onlyDatagramSocketsToTheNetworksOwnResolverLeaveTheDevice() {
        val svc = main("MagenVpnService.kt")
        assertEquals("one place creates a socket", 1, Regex("DatagramSocket\\(").findAll(svc).count())
        assertFalse(svc.contains("java.net.Socket(")); assertFalse(svc.contains("ServerSocket")); assertFalse(svc.contains("SSLSocket"))
        val q = svc.substringAfter("override fun query")
        assertTrue("the socket is protected before it sends", q.indexOf("vpn.protect(sock)") in 1 until q.indexOf("sock.send"))
    }

    @Test fun noHttpsInterceptionAndNoCertificates() {
        for ((n, s) in netFiles) for (bad in listOf("SSLContext", "TrustManager", "X509", "KeyStore", "CertificateFactory", "HostnameVerifier", "KeyChain", "installCaCert", "ACTION_MANAGE_CA")) assertFalse("$n $bad", s.contains(bad))
    }

    @Test fun noRootNoShellNoDevicePolicyChange() {
        for ((n, s) in netFiles) for (bad in listOf("Runtime.getRuntime", "ProcessBuilder", "\"su\"", "setAlwaysOnVpnPackage", "DevicePolicyManager", "setGlobalSetting", "Settings.Global.putString", "Settings.Secure.putString")) assertFalse("$n $bad", s.contains(bad))
        assertFalse("always-on lockdown is never set by the app", main("MagenVpnService.kt").contains("lockdown"))
    }

    @Test fun theTunnelOwnsOnlyItsOwnDnsAddresses() {
        val s = main("MagenVpnService.kt")
        val routes = Regex("addRoute\\(([^)]*)\\)").findAll(s).map { it.groupValues[1] }.toList()
        assertEquals(listOf("V4_DNS, 32", "V6_DNS, 128"), routes)
        assertFalse(s.contains("\"0.0.0.0\"")); assertFalse(s.contains("\"::\""))
    }

    @Test fun oneEngineAndTheManifestDeclaresItWithTheSystemPermission() {
        val kt = File(file("src/main/java/app/magen/lock").path).walkTopDown().filter { it.extension == "kt" }.filter { Regex(":\\s*VpnService\\(\\)").containsMatchIn(it.readText()) }.toList()
        assertEquals(1, kt.size)
        val m = file("src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("android.net.VpnService").findAll(m).count())
        assertTrue(m.contains("android.permission.BIND_VPN_SERVICE"))
        assertTrue(m.substringAfter("MagenVpnService").substringBefore("</service>").contains("android:exported=\"false\""))
    }

    @Test fun failureAndRevocationReleaseTheTunnel() {
        val s = main("MagenVpnService.kt")
        assertTrue(s.contains("START_NOT_STICKY")); assertFalse(s.contains("START_STICKY"))
        assertTrue(s.contains("override fun onRevoke")); assertTrue(s.contains("ACTION_STOP"))
        val release = s.substringAfter("private fun release")
        for (c in listOf("tun?.close()", "stopSelf()", "pool?.shutdownNow()")) assertTrue(c, release.contains(c))
        assertTrue("an engine error releases", s.contains("release(failed = \"Engine error"))
        assertTrue("a silent resolver releases", s.contains("GIVE_UP -> release"))
        val stop = s.substringAfter("fun stop(ctx: Context)").substringBefore("fun resumeIfWanted")
        assertFalse("stopping never asks for consent", stop.contains("consentIntent"))
    }

    @Test fun magenAndItsKeeperStayOutsideTheTunnel() {
        val s = main("MagenVpnService.kt")
        assertTrue(s.contains("NetPolicy.excludedPackages()")); assertTrue(s.contains("addDisallowedApplication"))
        assertFalse("never an allow-list that would skip the filter", s.contains("addAllowedApplication"))
    }

    @Test fun onlyTwoSettingsAreEverSavedAndNoEventHoldsAName() {
        val st = main("NetSettings.kt")
        assertEquals(setOf("wanted", "dohGuard"), Regex("put(?:Boolean|String|Int|Long|StringSet)\\(\"(\\w+)\"").findAll(st).map { it.groupValues[1] }.toSet())
        val svc = main("MagenVpnService.kt")
        for (m in Regex("RuleStore\\.record\\(([^\\n]*)").findAll(svc)) {
            val args = m.groupValues[1]
            for (bad in listOf("name", "host", "domain", "question", "payload", "packet")) assertFalse("record() mentions $bad: $args", args.contains(bad, true))
        }
    }

    @Test fun lowAndNormalLoadControls() {
        val s = main("MagenVpnService.kt")
        assertTrue(s.contains("ArrayBlockingQueue(128)")); assertTrue(s.contains("ThreadPoolExecutor(4, 4"))
        assertTrue(s.contains("TIMEOUT_MS = 2500"))
    }

    @Test fun theNetworkRulesAreTheExistingWebRules() {
        val e = main("ExtrasStore.kt")
        val body = e.substringAfter("fun netRules()").substringBefore("fun webBlocked")
        for (c in listOf("webEnabled", "webDomains", "webCategories")) assertTrue(c, body.contains(c))
        assertTrue(main("core/NetPolicy.kt").contains("WebFilter.domainMatches"))
    }
}
