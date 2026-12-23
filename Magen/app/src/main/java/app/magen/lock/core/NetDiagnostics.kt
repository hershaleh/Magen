package app.magen.lock.core

enum class VpnState { OFF, NEEDS_CONSENT, STARTING, ACTIVE, STOPPING, FAILED, REVOKED }

/** What the person is told, from the least to the most serious. */
enum class NetHealth { OFF, NEEDS_CONSENT, VPN_ONLY, FILTERING, DEGRADED, FAILED }

class NetSnapshot(
    val state: VpnState,
    val rulesActive: Boolean,
    val queries: Int,
    val blocked: Int,
    val forwarded: Int,
    val passed: Int,
    val upstreamFailed: Int,
    val unidentified: Int,
    val truncated: Int,
    val lastError: String? = null,
    /** True when Android's Private DNS is set to a fixed host name: DNS then skips this filter (and the filter refuses to start). */
    val privateDnsStrict: Boolean = false,
    val alwaysOn: Boolean? = null,
)

/**
 * Turns the raw state into something that tells apart: VPN active, filtering active, a rule that matched, traffic that
 * could not be identified, and failure (spec section 8, requirement 10). Never contains a host name.
 */
object NetStatus {
    fun health(s: NetSnapshot): NetHealth = when (s.state) {
        VpnState.OFF, VpnState.STOPPING, VpnState.REVOKED -> NetHealth.OFF
        VpnState.NEEDS_CONSENT -> NetHealth.NEEDS_CONSENT
        VpnState.FAILED -> NetHealth.FAILED
        VpnState.STARTING -> NetHealth.VPN_ONLY
        VpnState.ACTIVE -> when {
            s.upstreamFailed > 0 && s.forwarded == 0 && s.passed == 0 -> NetHealth.DEGRADED
            s.rulesActive -> NetHealth.FILTERING
            else -> NetHealth.VPN_ONLY
        }
    }

    fun describe(s: NetSnapshot): List<String> {
        val out = ArrayList<String>()
        out += when (health(s)) {
            NetHealth.OFF -> if (s.state == VpnState.REVOKED) "ה־VPN נותק על ידי המערכת או על ידי VPN אחר" else "ה־VPN כבוי"
            NetHealth.NEEDS_CONSENT -> "נדרש אישור המערכת להפעלת VPN"
            NetHealth.VPN_ONLY -> if (s.state == VpnState.STARTING) "ה־VPN עולה" else "ה־VPN פעיל, אך אין כלל לסינון"
            NetHealth.FILTERING -> "ה־VPN פעיל והסינון פעיל"
            NetHealth.DEGRADED -> "ה־VPN פעיל, אך שרת ה־DNS אינו עונה"
            NetHealth.FAILED -> "ה־VPN נכשל: ${s.lastError ?: "שגיאה"}"
        }
        if (s.state == VpnState.ACTIVE) {
            out += "שאילתות DNS שנבדקו: ${s.queries}; נחסמו לפי כלל: ${s.blocked}; הועברו: ${s.forwarded + s.passed}"
            if (s.unidentified > 0) out += "תעבורה שלא ניתן היה לזהות: ${s.unidentified} (לא נחסמה)"
            if (s.upstreamFailed > 0) out += "שאילתות שלא נענו: ${s.upstreamFailed}"
            if (s.truncated > 0) out += "תשובות קטועות (נדרש TCP, אינו נתמך): ${s.truncated}"
        }
        if (s.privateDnsStrict) out += "DNS פרטי קבוע בהגדרות: ה־DNS עוקף את הסינון"
        if (s.alwaysOn == false && s.state == VpnState.ACTIVE) out += "VPN קבוע (Always-on) לא מוגדר: החיבור לא יחזור מעצמו אחרי כשל"
        return out
    }

    /** True when Android's Private DNS is pinned to a host: then apps use DNS-over-TLS to it and never reach the tunnel's DNS. */
    fun privateDnsConflict(mode: String?): Boolean = mode == "hostname"

    /** What this filter does not cover. Shown in the app and written in docs/vpn.md. */
    val LIMITS: List<String> = listOf(
        "הסינון הוא ברמת שמות DNS בלבד. חסימת דומיין אינה חסימת גישה לאתר.",
        "DNS מוצפן (DoH, DoT, DNSCrypt) עוקף את הסינון. מגן חוסמת שמות של שרתי DoH ידועים, וזה חלקי בלבד.",
        "חיבור ישיר לכתובת IP, QUIC/HTTP3 ופרוטוקולים אחרים אינם עוברים דרך המנוע ואינם נחסמים.",
        "אין פענוח HTTPS ואין תעודת CA: לא נבחן נתיב, תוכן או כתובת מלאה.",
        "המסנן אינו יודע איזו אפליקציה שאלה: הכללים חלים על כל המכשיר, מלבד מגן עצמה.",
        "TCP ל־DNS אינו נתמך (תשובות גדולות מדי ל־UDP עלולות להיכשל).",
    )
}

/** Decides what to do when the resolver stops answering: keep trying, refresh the resolver list, or release the tunnel. */
class UpstreamWatch(private val threshold: Int = 8, private val refreshEveryMs: Long = 15_000, private val giveUpMs: Long = 90_000) {
    enum class Verdict { OK, REFRESH, GIVE_UP }

    private var failures = 0
    private var firstFailAt = 0L
    private var lastRefreshAt = 0L

    @Synchronized
    fun result(ok: Boolean, nowMs: Long): Verdict {
        if (ok) { failures = 0; return Verdict.OK }
        if (failures == 0) { firstFailAt = nowMs; lastRefreshAt = nowMs }
        failures++
        if (failures < threshold) return Verdict.OK
        if (nowMs - firstFailAt >= giveUpMs) return Verdict.GIVE_UP
        if (nowMs - lastRefreshAt >= refreshEveryMs) { lastRefreshAt = nowMs; return Verdict.REFRESH }
        return Verdict.OK
    }

    @Synchronized fun reset() { failures = 0 }
}

/** Limits how often the tunnel may be (re)started automatically, so a failing setup cannot loop. */
class RestartBudget(private val max: Int = 3, private val windowMs: Long = 10 * 60_000L) {
    private val times = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(nowMs: Long): Boolean {
        while (times.isNotEmpty() && nowMs - times.first() > windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(nowMs)
        return true
    }
}
