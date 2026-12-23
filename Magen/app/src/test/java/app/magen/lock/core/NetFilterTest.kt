package app.magen.lock.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NetFilterTest {
    private val dns4 = InetAddress.getByName("10.255.255.1").address
    private val self4 = InetAddress.getByName("10.255.255.2").address
    private val dns6 = InetAddress.getByName("fd6d:6167:656e::1").address
    private val self6 = InetAddress.getByName("fd6d:6167:656e::2").address

    private fun query(name: String, type: Int = Dns.TYPE_A, id: Int = 0x1234): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(id shr 8); out.write(id and 0xFF); out.write(0x01); out.write(0x00)   // RD
        out.write(0); out.write(1); repeat(6) { out.write(0) }
        for (l in name.split('.')) { out.write(l.length); out.write(l.toByteArray()) }
        out.write(0); out.write(type shr 8); out.write(type and 0xFF); out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun answerFor(q: ByteArray): ByteArray {
        val a = q.copyOf(); a[2] = (a[2].toInt() or 0x80).toByte(); return a
    }

    private fun packet(v6: Boolean, payload: ByteArray, dport: Int = 53, dst: ByteArray? = null) =
        if (v6) IpPackets.buildUdp(true, self6, dst ?: dns6, 40000, dport, payload) else IpPackets.buildUdp(false, self4, dst ?: dns4, 40000, dport, payload)

    private class Up(val answer: (ByteArray) -> ByteArray? = { null }) : DnsUpstream {
        val seen = ArrayList<ByteArray>()
        override fun query(payload: ByteArray): ByteArray? { seen += payload; return answer(payload) }
    }

    private fun rules(vararg domains: String, cats: Set<WebFilter.Category> = emptySet(), doh: Boolean = true, on: Boolean = true) =
        NetRules(on, domains.toSet(), cats, doh)

    private fun filter(up: DnsUpstream, r: NetRules? = rules("bad.example")) = DnsFilter({ r }, up, dns4, dns6)

    // ---- policy --------------------------------------------------------------------------------------------

    @Test fun domainRuleBlocksTheNameAndItsSubdomainsOnly() {
        val r = rules("bad.example")
        assertTrue(NetPolicy.decide("bad.example", r).blocked)
        assertTrue(NetPolicy.decide("WWW.Bad.Example.", r).blocked)
        assertTrue(NetPolicy.decide("a.b.bad.example", r).blocked)
        assertFalse(NetPolicy.decide("notbad.example", r).blocked)
        assertFalse(NetPolicy.decide("bad.example.org", r).blocked)
        assertEquals(NetReason.DOMAIN_RULE, NetPolicy.decide("bad.example", r).reason)
    }

    @Test fun categoryRuleMatchesTokensInTheName() {
        val r = rules(cats = setOf(WebFilter.Category.ADULT))
        val d = NetPolicy.decide("some-porn-site.example", r)
        assertTrue(d.blocked); assertEquals(NetReason.CATEGORY, d.reason)
        assertFalse(NetPolicy.decide("news.example", r).blocked)
    }

    @Test fun filteringOffAllowsEverythingAndSaysWhy() {
        val d = NetPolicy.decide("bad.example", rules("bad.example", on = false))
        assertFalse(d.blocked); assertEquals(NetReason.FILTERING_OFF, d.reason)
    }

    @Test fun knownDohResolversAndTheFirefoxCanaryAreRefusedOnlyWhenAsked() {
        assertEquals(NetReason.DOH_HOST, NetPolicy.decide("dns.google", rules()).reason)
        assertEquals(NetReason.DOH_HOST, NetPolicy.decide("x.cloudflare-dns.com", rules()).reason)
        assertEquals(NetReason.DOH_CANARY, NetPolicy.decide(NetPolicy.CANARY, rules()).reason)
        assertFalse(NetPolicy.decide("dns.google", rules(doh = false)).blocked)
        assertFalse(NetPolicy.decide("google.com", rules()).blocked)
    }

    @Test fun noRulesAtAllMeansNothingIsJudgedAsRule() {
        assertFalse(NetRules(true, emptySet(), emptySet(), false).hasRules)
        assertFalse(NetRules(false, setOf("a.b"), emptySet(), true).hasRules)
        assertTrue(NetRules(true, setOf("a.b")).hasRules)
    }

    @Test fun selfGuardKeepsMagenAndItsKeeperOutsideTheTunnel() {
        val ex = NetPolicy.excludedPackages()
        assertTrue(SelfGuard.packageName in ex)
        assertTrue(SelfGuard.KEEPER_PACKAGE in ex)
        assertEquals(SelfGuard.protectedPackages(), ex)
    }

    // ---- DNS parsing -----------------------------------------------------------------------------------------

    @Test fun parsesAStandardQuery() {
        val q = Dns.parseQuery(query("Www.Example.COM", Dns.TYPE_AAAA))!!
        assertEquals("www.example.com", q.name); assertEquals(Dns.TYPE_AAAA, q.type); assertEquals(1, q.cls)
    }

    @Test fun rejectsWhatItDoesNotUnderstand() {
        assertNull(Dns.parseQuery(ByteArray(5)))
        assertNull(Dns.parseQuery(answerFor(query("a.example"))))                       // a response
        val twoQ = query("a.example"); twoQ[5] = 2; assertNull(Dns.parseQuery(twoQ))     // two questions
        val comp = query("a.example"); comp[12] = 0xC0.toByte(); assertNull(Dns.parseQuery(comp)) // compression in a question
        val cut = query("a.example"); assertNull(Dns.parseQuery(cut.copyOf(cut.size - 3)))
        val op = query("a.example"); op[2] = (op[2].toInt() or 0x28).toByte(); assertNull(Dns.parseQuery(op)) // opcode 5
        val long = query((1..70).joinToString(".") { "abcd" }); assertNull(Dns.parseQuery(long))
    }

    @Test fun replyKeepsIdAndQuestionAndSetsTheCode() {
        val raw = query("a.example", id = 0xBEEF)
        val q = Dns.parseQuery(raw)!!
        val r = Dns.reply(raw, q, Dns.RCODE_NXDOMAIN)
        assertEquals(0xBEEF, Dns.idOf(r)); assertTrue(Dns.isResponse(r)); assertEquals(Dns.RCODE_NXDOMAIN, Dns.rcodeOf(r))
        assertEquals(q.end, r.size)
        assertEquals("a.example", Dns.parseQuery(r.copyOf().also { it[2] = (it[2].toInt() and 0x7F).toByte() })!!.name)
    }

    // ---- packets: IPv4 and IPv6 ------------------------------------------------------------------------------

    @Test fun builtPacketsVerifyAndParseBackForBothFamilies() {
        for (v6 in listOf(false, true)) {
            val payload = query("a.example")
            val p = packet(v6, payload)
            assertTrue("checksums v6=$v6", IpPackets.verifies(p))
            val u = IpPackets.parse(p, p.size).udp!!
            assertEquals(v6, u.v6); assertEquals(53, u.dstPort); assertEquals(40000, u.srcPort)
            assertArrayEquals(payload, u.payload)
        }
    }

    @Test fun oddLengthPayloadsAndCorruptionAreHandled() {
        val p = packet(false, ByteArray(33) { it.toByte() })
        assertTrue(IpPackets.verifies(p))
        p[p.size - 1] = (p[p.size - 1] + 1).toByte()
        assertFalse(IpPackets.verifies(p))
    }

    @Test fun nonUdpFragmentsExtensionHeadersAndGarbageAreReportedNotGuessed() {
        val tcp = packet(false, ByteArray(4)); tcp[9] = 6
        assertEquals(PacketKind.NOT_UDP, IpPackets.parse(tcp, tcp.size).kind)
        val frag = packet(false, ByteArray(4)); frag[6] = 0x20; assertEquals(PacketKind.FRAGMENT, IpPackets.parse(frag, frag.size).kind)
        val ext = packet(true, ByteArray(4)); ext[6] = 44; assertEquals(PacketKind.V6_EXTENSION_HEADER, IpPackets.parse(ext, ext.size).kind)
        assertEquals(PacketKind.MALFORMED, IpPackets.parse(ByteArray(10), 10).kind)
        val bad = packet(false, ByteArray(4)); bad[2] = 0x7F; assertEquals(PacketKind.MALFORMED, IpPackets.parse(bad, bad.size).kind)
        assertEquals(PacketKind.MALFORMED, IpPackets.parse(ByteArray(40) { 0x10 }, 40).kind)
    }

    // ---- the filter: blocking, forwarding, UDP over both families ---------------------------------------------

    @Test fun blockedNameIsAnsweredLocallyAndNeverReachesTheResolver_v4AndV6() {
        for (v6 in listOf(false, true)) {
            val up = Up { answerFor(it) }
            val f = filter(up)
            val raw = query("sub.bad.example", id = 7)
            val res = f.handle(packet(v6, raw), packet(v6, raw).size)
            assertEquals(DnsOutcome.BLOCKED, res.outcome); assertEquals(NetReason.DOMAIN_RULE, res.reason)
            assertTrue("nothing left the device", up.seen.isEmpty())
            val back = IpPackets.parse(res.reply!!, res.reply!!.size).udp!!
            assertEquals(v6, back.v6); assertEquals(40000, back.dstPort); assertEquals(53, back.srcPort)
            assertEquals(Dns.RCODE_NXDOMAIN, Dns.rcodeOf(back.payload)); assertEquals(7, Dns.idOf(back.payload))
            assertTrue(IpPackets.verifies(res.reply!!))
            assertEquals(1, f.counters.blocked.get()); assertEquals(1, f.counters.byReason(NetReason.DOMAIN_RULE))
        }
    }

    @Test fun allowedNameIsForwardedAndTheAnswerGoesBack_v4AndV6() {
        for (v6 in listOf(false, true)) {
            val up = Up { answerFor(it) }
            val f = filter(up)
            val raw = query("good.example", Dns.TYPE_AAAA, id = 9)
            val pk = packet(v6, raw)
            val res = f.handle(pk, pk.size)
            assertEquals(DnsOutcome.FORWARDED, res.outcome)
            assertEquals(1, up.seen.size); assertArrayEquals(raw, up.seen[0])
            val back = IpPackets.parse(res.reply!!, res.reply!!.size).udp!!
            assertEquals(9, Dns.idOf(back.payload)); assertTrue(Dns.isResponse(back.payload)); assertTrue(IpPackets.verifies(res.reply!!))
            assertEquals(1, f.counters.aaaa.get())
        }
    }

    @Test fun withNoRuleTheQueryPassesThroughAndIsCountedAsPassed() {
        val up = Up { answerFor(it) }
        val f = DnsFilter({ NetRules(false) }, up, dns4, dns6)
        val pk = packet(false, query("bad.example")); val res = f.handle(pk, pk.size)
        assertEquals(DnsOutcome.PASSED, res.outcome); assertEquals(1, f.counters.passed.get()); assertEquals(0, f.counters.blocked.get())
    }

    @Test fun resolverFailureGivesServerFailureAndIsCounted() {
        for (bad in listOf<(ByteArray) -> ByteArray?>({ null }, { ByteArray(5) }, { q -> answerFor(q).also { it[1] = (it[1] + 1).toByte() } }, { q -> q })) {
            val f = filter(Up(bad))
            val pk = packet(false, query("good.example")); val res = f.handle(pk, pk.size)
            assertEquals(DnsOutcome.UPSTREAM_FAILED, res.outcome)
            assertEquals(Dns.RCODE_SERVFAIL, Dns.rcodeOf(IpPackets.parse(res.reply!!, res.reply!!.size).udp!!.payload))
        }
        val throwing = filter(Up { throw IllegalStateException("boom") })
        val pk = packet(false, query("good.example")); assertEquals(DnsOutcome.UPSTREAM_FAILED, throwing.handle(pk, pk.size).outcome)
    }

    @Test fun rulesNotLoadedMeansNothingIsForwardedUnjudged() {
        val up = Up { answerFor(it) }
        val f = DnsFilter({ null }, up, dns4, dns6)
        val pk = packet(false, query("bad.example")); val res = f.handle(pk, pk.size)
        assertEquals(DnsOutcome.NOT_READY, res.outcome); assertTrue(up.seen.isEmpty())
        assertEquals(Dns.RCODE_SERVFAIL, Dns.rcodeOf(IpPackets.parse(res.reply!!, res.reply!!.size).udp!!.payload))
    }

    @Test fun everythingElseInTheTunnelIsUnidentifiedAndNeverAnswered() {
        val up = Up { answerFor(it) }
        val f = filter(up)
        val cases = listOf(
            packet(false, query("a.example"), dport = 443),                       // QUIC-like
            packet(false, query("a.example"), dst = byteArrayOf(8, 8, 8, 8)),      // direct address
            packet(false, ByteArray(3) { 1 }),                                     // not DNS
            IpPackets.buildUdp(false, self4, dns4, 1, 53, answerFor(query("a.example"))), // a response, not a query
        )
        for (c in cases) { val r = f.handle(c, c.size); assertEquals(DnsOutcome.UNIDENTIFIED, r.outcome); assertNull(r.reply) }
        assertTrue(up.seen.isEmpty()); assertEquals(cases.size, f.counters.unidentified.get()); assertEquals(0, f.counters.queries.get())
    }

    @Test fun truncatedAnswersAreCountedBecauseTcpIsNotSupported() {
        val f = filter(Up { q -> answerFor(q).also { it[2] = (it[2].toInt() or 0x02).toByte() } })
        val pk = packet(false, query("good.example")); f.handle(pk, pk.size)
        assertEquals(1, f.counters.truncated.get())
    }

    @Test fun changingRulesTakesEffectOnTheNextQueryWithNoUnjudgedGap() {
        var current: NetRules? = rules("a.example")
        val up = Up { answerFor(it) }
        val f = DnsFilter({ current }, up, dns4, dns6)
        fun ask(n: String): DnsOutcome { val pk = packet(false, query(n)); return f.handle(pk, pk.size).outcome }
        assertEquals(DnsOutcome.BLOCKED, ask("a.example"))
        assertEquals(DnsOutcome.FORWARDED, ask("b.example"))
        current = rules("a.example", "b.example")
        assertEquals(DnsOutcome.BLOCKED, ask("a.example")); assertEquals(DnsOutcome.BLOCKED, ask("b.example"))
        current = null                                           // being reloaded: closed, not open
        assertEquals(DnsOutcome.NOT_READY, ask("a.example")); assertEquals(DnsOutcome.NOT_READY, ask("c.example"))
        current = rules("c.example")
        assertEquals(DnsOutcome.FORWARDED, ask("a.example")); assertEquals(DnsOutcome.BLOCKED, ask("c.example"))
        assertEquals("only the judged-and-allowed queries were forwarded", 2, up.seen.size)
    }

    @Test fun countersHoldNoNamesAndCanBeReset() {
        val f = filter(Up { answerFor(it) })
        val pk = packet(false, query("bad.example")); f.handle(pk, pk.size)
        assertTrue(f.counters.lastMatchAtMs.get() > 0)
        f.counters.reset(); assertEquals(0, f.counters.queries.get()); assertEquals(0L, f.counters.lastMatchAtMs.get())
        assertTrue(NetCounters::class.java.declaredFields.none { it.type == String::class.java || Collection::class.java.isAssignableFrom(it.type) || Map::class.java.isAssignableFrom(it.type) })
    }

    // ---- diagnostics and failure handling ------------------------------------------------------------------------

    private fun snap(state: VpnState, rules: Boolean = true, q: Int = 0, b: Int = 0, fw: Int = 0, ps: Int = 0, fail: Int = 0, un: Int = 0, err: String? = null, strict: Boolean = false, ao: Boolean? = null) =
        NetSnapshot(state, rules, q, b, fw, ps, fail, un, 0, err, strict, ao)

    @Test fun healthTellsTheStatesApart() {
        assertEquals(NetHealth.OFF, NetStatus.health(snap(VpnState.OFF)))
        assertEquals(NetHealth.NEEDS_CONSENT, NetStatus.health(snap(VpnState.NEEDS_CONSENT)))
        assertEquals(NetHealth.VPN_ONLY, NetStatus.health(snap(VpnState.ACTIVE, rules = false)))
        assertEquals(NetHealth.FILTERING, NetStatus.health(snap(VpnState.ACTIVE)))
        assertEquals(NetHealth.DEGRADED, NetStatus.health(snap(VpnState.ACTIVE, fail = 3)))
        assertEquals(NetHealth.FILTERING, NetStatus.health(snap(VpnState.ACTIVE, fail = 3, fw = 1)))
        assertEquals(NetHealth.FAILED, NetStatus.health(snap(VpnState.FAILED, err = "x")))
        assertEquals(NetHealth.OFF, NetStatus.health(snap(VpnState.REVOKED)))
    }

    @Test fun descriptionsSeparateActiveFilteringMatchedUnidentifiedAndFailure() {
        val d = NetStatus.describe(snap(VpnState.ACTIVE, q = 10, b = 2, fw = 7, un = 4, fail = 1, strict = true, ao = false)).joinToString("\n")
        assertTrue(d.contains("הסינון פעיל")); assertTrue(d.contains("נחסמו לפי כלל: 2")); assertTrue(d.contains("לא ניתן היה לזהות: 4"))
        assertTrue(d.contains("לא נענו: 1")); assertTrue(d.contains("DNS פרטי")); assertTrue(d.contains("Always-on"))
        assertTrue(NetStatus.describe(snap(VpnState.FAILED, err = "boom"))[0].contains("boom"))
        assertTrue(NetStatus.describe(snap(VpnState.ACTIVE, rules = false))[0].contains("אין כלל"))
    }

    @Test fun limitsNeverClaimFullBlocking() {
        val all = NetStatus.LIMITS.joinToString(" ")
        for (w in listOf("DoH", "QUIC", "IP", "HTTPS", "TCP")) assertTrue(w, all.contains(w))
        assertTrue(NetStatus.privateDnsConflict("hostname")); assertFalse(NetStatus.privateDnsConflict("opportunistic")); assertFalse(NetStatus.privateDnsConflict(null))
    }

    @Test fun aSilentResolverIsRefreshedThenTheTunnelIsReleased() {
        val w = UpstreamWatch(threshold = 3, refreshEveryMs = 1_000, giveUpMs = 10_000)
        assertEquals(UpstreamWatch.Verdict.OK, w.result(false, 0)); assertEquals(UpstreamWatch.Verdict.OK, w.result(false, 100))
        assertEquals(UpstreamWatch.Verdict.OK, w.result(false, 200))               // threshold reached, refresh not yet due
        assertEquals(UpstreamWatch.Verdict.REFRESH, w.result(false, 1_500))
        assertEquals(UpstreamWatch.Verdict.OK, w.result(false, 1_600))
        assertEquals(UpstreamWatch.Verdict.GIVE_UP, w.result(false, 10_001))
    }

    @Test fun oneGoodAnswerResetsTheFailureRun() {
        val w = UpstreamWatch(threshold = 2, refreshEveryMs = 0, giveUpMs = 1_000)
        w.result(false, 0); w.result(false, 10); w.result(true, 20)
        assertEquals(UpstreamWatch.Verdict.OK, w.result(false, 5_000)); assertEquals(UpstreamWatch.Verdict.REFRESH, w.result(false, 5_010))
    }

    @Test fun restartsAreLimitedSoAFailingTunnelCannotLoop() {
        val b = RestartBudget(max = 3, windowMs = 1_000)
        assertTrue(b.tryAcquire(0)); assertTrue(b.tryAcquire(1)); assertTrue(b.tryAcquire(2))
        assertFalse(b.tryAcquire(3)); assertTrue(b.tryAcquire(1_500))
    }

    @Test fun aLargeBurstOfMixedPacketsNeverThrows() {
        val rnd = java.util.Random(42)
        val f = filter(Up { answerFor(it) })
        repeat(5000) {
            val n = rnd.nextInt(120); val b = ByteArray(n).also { rnd.nextBytes(it) }
            if (n > 0 && rnd.nextBoolean()) b[0] = (if (rnd.nextBoolean()) 0x45 else 0x60).toByte()
            f.handle(b, n)
        }
        assertNotNull(f.counters)
    }
}
