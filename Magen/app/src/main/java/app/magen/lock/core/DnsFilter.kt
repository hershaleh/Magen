package app.magen.lock.core

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Sends one DNS query to a real resolver and returns the raw answer, or null when none arrived. */
fun interface DnsUpstream {
    fun query(payload: ByteArray): ByteArray?
}

enum class DnsOutcome {
    /** Answered locally with "name does not exist" by a rule. */
    BLOCKED,
    /** Sent to the resolver and its answer returned. */
    FORWARDED,
    /** Filtering is off or has no rule: sent on unchanged. */
    PASSED,
    /** The resolver did not answer; the client got a server-failure answer. */
    UPSTREAM_FAILED,
    /** Rules not loaded yet: nothing is forwarded unjudged, the client gets a server-failure answer. */
    NOT_READY,
    /** Not a plain DNS query we can judge (other protocol, fragment, extension header, wrong port or address, malformed). */
    UNIDENTIFIED,
}

class DnsResult(val reply: ByteArray?, val outcome: DnsOutcome, val reason: NetReason = NetReason.NONE, val type: Int = 0)

/** Counters only; never names. Safe to read from any thread. */
class NetCounters {
    val queries = AtomicInteger()
    val blocked = AtomicInteger()
    val forwarded = AtomicInteger()
    val passed = AtomicInteger()
    val upstreamFailed = AtomicInteger()
    val notReady = AtomicInteger()
    val unidentified = AtomicInteger()
    val truncated = AtomicInteger()
    val dropped = AtomicInteger()
    val aaaa = AtomicInteger()
    val v6Packets = AtomicInteger()
    private val reasons = Array(NetReason.values().size) { AtomicInteger() }
    val lastMatchAtMs = AtomicLong(0)

    fun byReason(r: NetReason): Int = reasons[r.ordinal].get()
    internal fun count(r: NetReason) { reasons[r.ordinal].incrementAndGet() }

    fun reset() {
        listOf(queries, blocked, forwarded, passed, upstreamFailed, notReady, unidentified, truncated, dropped, aaaa, v6Packets).forEach { it.set(0) }
        reasons.forEach { it.set(0) }; lastMatchAtMs.set(0)
    }
}

/**
 * The transport-independent core of the local DNS filter: takes one IP packet that came out of the tunnel, decides
 * with [NetPolicy] and returns the IP packet to write back. Nothing is forwarded that [rules] has not judged first, and
 * no name is stored anywhere: only [counters] change. A DNS-only tunnel carries nothing but queries to [dnsV4]/[dnsV6].
 */
class DnsFilter(
    private val rules: () -> NetRules?,
    private val upstream: DnsUpstream,
    private val dnsV4: ByteArray,
    private val dnsV6: ByteArray,
    val counters: NetCounters = NetCounters(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun handle(packet: ByteArray, len: Int): DnsResult {
        val parsed = IpPackets.parse(packet, len)
        val u = parsed.udp
        if (u == null || u.dstPort != 53 || !(u.dst.contentEquals(dnsV4) || u.dst.contentEquals(dnsV6))) {
            counters.unidentified.incrementAndGet()
            return DnsResult(null, DnsOutcome.UNIDENTIFIED)
        }
        if (u.v6) counters.v6Packets.incrementAndGet()
        val q = Dns.parseQuery(u.payload)
        if (q == null) {
            counters.unidentified.incrementAndGet()
            return DnsResult(null, DnsOutcome.UNIDENTIFIED)
        }
        counters.queries.incrementAndGet()
        if (q.type == Dns.TYPE_AAAA) counters.aaaa.incrementAndGet()
        fun answer(payload: ByteArray) = IpPackets.buildUdp(u.v6, u.dst, u.src, u.dstPort, u.srcPort, payload)

        val r = rules()
        if (r == null) {
            counters.notReady.incrementAndGet()
            return DnsResult(answer(Dns.reply(u.payload, q, Dns.RCODE_SERVFAIL)), DnsOutcome.NOT_READY, NetReason.NONE, q.type)
        }
        val d = NetPolicy.decide(q.name, r)
        if (d.blocked) {
            counters.blocked.incrementAndGet(); counters.count(d.reason); counters.lastMatchAtMs.set(clock())
            return DnsResult(answer(Dns.reply(u.payload, q, Dns.RCODE_NXDOMAIN)), DnsOutcome.BLOCKED, d.reason, q.type)
        }
        val resp = runCatching { upstream.query(u.payload) }.getOrNull()
        if (resp == null || resp.size < 12 || Dns.idOf(resp) != Dns.idOf(u.payload) || !Dns.isResponse(resp)) {
            counters.upstreamFailed.incrementAndGet()
            return DnsResult(answer(Dns.reply(u.payload, q, Dns.RCODE_SERVFAIL)), DnsOutcome.UPSTREAM_FAILED, d.reason, q.type)
        }
        if (Dns.isTruncated(resp)) counters.truncated.incrementAndGet()
        val passed = d.reason == NetReason.FILTERING_OFF || !r.hasRules
        if (passed) counters.passed.incrementAndGet() else counters.forwarded.incrementAndGet()
        return DnsResult(answer(resp), if (passed) DnsOutcome.PASSED else DnsOutcome.FORWARDED, d.reason, q.type)
    }
}
