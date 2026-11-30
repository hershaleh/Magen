package app.magen.lock.core

/** Decides whether a web address shown in a browser must be blocked. Works on the visible address text. */
object WebFilter {
    /** Address-bar view ids of common browsers; the generic suffixes cover most of the rest. */
    val URL_BAR_IDS = setOf(
        "com.android.chrome:id/url_bar",
        "com.chrome.beta:id/url_bar",
        "com.sec.android.app.sbrowser:id/location_bar_edit_text",
        "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
        "org.mozilla.fenix:id/mozac_browser_toolbar_url_view",
        "com.microsoft.emmx:id/url_bar",
        "com.brave.browser:id/url_bar",
        "com.opera.browser:id/url_field",
        "com.duckduckgo.mobile.android:id/omnibarTextInput",
    )

    fun isUrlBarId(id: String?): Boolean {
        if (id == null) return false
        return id in URL_BAR_IDS || id.endsWith(":id/url_bar") || id.endsWith(":id/url_field")
    }

    /** The lower-case host of what is shown in an address bar, or null when it does not look like an address. */
    fun hostOf(raw: String?): String? {
        var s = raw?.trim()?.lowercase() ?: return null
        if (s.isEmpty() || s.contains(' ')) return null
        s = s.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        val end = s.indexOfFirst { it == '/' || it == '?' || it == '#' || it == ':' }
        val host = if (end >= 0) s.substring(0, end) else s
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        return host.removePrefix("m.")
    }

    /** Built-in groups; a host matches when it contains one of the tokens. */
    enum class Category(val title: String, val tokens: List<String>) {
        ADULT("תוכן למבוגרים", listOf("porn", "xvideos", "xnxx", "xhamster", "redtube", "youporn", "xxx", "onlyfans", "rule34", "hentai")),
        GAMBLING("הימורים", listOf("casino", "poker", "bet365", "1xbet", "betway", "888", "slots", "sportsbet")),
        ;
    }

    /** Domain list entries match the host itself or any subdomain of it. */
    fun domainMatches(host: String, entry: String): Boolean {
        val e = entry.trim().lowercase().removePrefix("www.")
        if (e.isEmpty()) return false
        return host == e || host.endsWith(".$e")
    }

    fun blocked(raw: String?, domains: Set<String>, categories: Set<Category>): Boolean {
        val host = hostOf(raw) ?: return false
        if (domains.any { domainMatches(host, it) }) return true
        return categories.any { c -> c.tokens.any { host.contains(it) } }
    }

    /** Filtering resolvers that also force safe search on the big search engines. */
    class Dns(val title: String, val host: String)

    val DNS_PRESETS = listOf(
        Dns("CleanBrowsing – סינון משפחתי", "family-filter-dns.cleanbrowsing.org"),
        Dns("AdGuard – סינון משפחתי", "family.adguard-dns.com"),
        Dns("Cloudflare – משפחה", "family.cloudflare-dns.com"),
    )

    fun isFilteringDns(mode: String?, specifier: String?): Boolean =
        mode == "hostname" && specifier != null && DNS_PRESETS.any { it.host.equals(specifier, true) }
}
