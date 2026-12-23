package app.magen.lock.core

enum class NetAction { ALLOW, BLOCK }

/** Why a name was blocked (or why it was let through), without ever naming the host: this is what diagnostics may show. */
enum class NetReason { NONE, FILTERING_OFF, DOMAIN_RULE, CATEGORY, DOH_HOST, DOH_CANARY }

class NetDecision(val action: NetAction, val reason: NetReason) {
    val blocked: Boolean get() = action == NetAction.BLOCK
}

/** The web rules as the network layer sees them: the same lists and categories as the browser rules (see [WebFilter]). */
class NetRules(
    val enabled: Boolean,
    val domains: Set<String> = emptySet(),
    val categories: Set<WebFilter.Category> = emptySet(),
    /** Also refuse the names of well-known public DNS-over-HTTPS resolvers, which would let a browser skip this filter. */
    val blockKnownDoh: Boolean = true,
) {
    /** True when there is something to match; with no rule the filter forwards everything untouched. */
    val hasRules: Boolean get() = enabled && (domains.isNotEmpty() || categories.isNotEmpty() || blockKnownDoh)
}

/**
 * The decision about one DNS name, separate from how traffic is carried (spec section 8): this object knows nothing
 * about packets, sockets or Android. A blocked name is a DNS-level decision only; it is not a promise that the site
 * cannot be reached (see docs/vpn.md for the paths around it).
 */
object NetPolicy {
    /** Firefox asks this name before using DNS-over-HTTPS by default; an NXDOMAIN answer tells it to stay on plain DNS. */
    const val CANARY = "use-application-dns.net"

    /** Public DoH resolver host names. An incomplete list by nature: it narrows the bypass, it does not close it. */
    val KNOWN_DOH_HOSTS: Set<String> = setOf(
        "dns.google", "dns.google.com", "cloudflare-dns.com", "mozilla.cloudflare-dns.com", "one.one.one.one",
        "dns.quad9.net", "doh.opendns.com", "dns.adguard.com", "dns.adguard-dns.com", "dns.nextdns.io",
        "doh.cleanbrowsing.org", "doh.dns.sb", "dns.sb", "doh.mullvad.net", "dns.alidns.com", "doh.pub",
    )

    fun normalize(name: String): String = name.trim().lowercase().trimEnd('.')

    fun decide(rawName: String, rules: NetRules): NetDecision {
        if (!rules.enabled) return NetDecision(NetAction.ALLOW, NetReason.FILTERING_OFF)
        val name = normalize(rawName)
        if (name.isEmpty()) return NetDecision(NetAction.ALLOW, NetReason.NONE)
        if (rules.blockKnownDoh) {
            if (name == CANARY) return NetDecision(NetAction.BLOCK, NetReason.DOH_CANARY)
            if (KNOWN_DOH_HOSTS.any { WebFilter.domainMatches(name, it) }) return NetDecision(NetAction.BLOCK, NetReason.DOH_HOST)
        }
        if (rules.domains.any { WebFilter.domainMatches(name, it) }) return NetDecision(NetAction.BLOCK, NetReason.DOMAIN_RULE)
        if (rules.categories.any { c -> c.tokens.any { name.contains(it) } }) return NetDecision(NetAction.BLOCK, NetReason.CATEGORY)
        return NetDecision(NetAction.ALLOW, NetReason.NONE)
    }

    /**
     * The packages that must stay outside the tunnel: Magen and its Keeper (SelfGuard). Their traffic, including the
     * update check and the recovery paths, is never seen or filtered by the DNS filter.
     */
    fun excludedPackages(): Set<String> = SelfGuard.protectedPackages()
}
