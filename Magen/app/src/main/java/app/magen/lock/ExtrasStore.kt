package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.Accountability
import app.magen.lock.core.BlockSource
import app.magen.lock.core.ExtraLedger
import app.magen.lock.core.ExtraPolicy
import app.magen.lock.core.ExtraState
import app.magen.lock.core.Grant
import app.magen.lock.core.Pairing
import app.magen.lock.core.Pending
import app.magen.lock.core.Redeem
import app.magen.lock.core.Trust
import app.magen.lock.core.Commitment
import app.magen.lock.core.Focus
import app.magen.lock.core.FocusSession
import app.magen.lock.core.KeyTag
import app.magen.lock.core.Place
import app.magen.lock.core.PlaceRule
import app.magen.lock.core.WebFilter

/** Settings and state of the focus, commitment, web, place, key and partner features. Compose state, saved at once. */
object ExtrasStore {
    private lateinit var sp: SharedPreferences

    var focus by mutableStateOf<FocusSession?>(null)
        private set
    var commitUntil by mutableLongStateOf(0L)
        private set

    var webEnabled by mutableStateOf(false)
        private set
    var webDomains by mutableStateOf<Set<String>>(emptySet())
        private set
    var webCategories by mutableStateOf<Set<String>>(emptySet())
        private set
    var dnsGuard by mutableStateOf(false)
        private set

    var places by mutableStateOf<List<Place>>(emptyList())
        private set
    var placeRules by mutableStateOf<List<PlaceRule>>(emptyList())
        private set

    var keyHash by mutableStateOf<String?>(null)
        private set

    var partnerName by mutableStateOf("")
        private set
    var partnerPhone by mutableStateOf("")
        private set
    var partnerSecret by mutableStateOf("")

    var partnerAlerts by mutableStateOf(false)
        private set

    /** Optional community module (Shabbat and holiday blocking). Hidden until switched on. */
    var communityModule by mutableStateOf(false)
        private set

    /** Keep the device's automatic date and time forced on (needs Device Owner). */
    var timeGuard by mutableStateOf(false)
        private set

    /** Wrong codes allowed before the keypad locks: 3, 5 (default) or 10. */
    var maxAttempts by mutableIntStateOf(5)
        private set

    /** Accent colour index (0 = Magen default, 6 = Material You, 7 = the colour chosen by hand). */
    var accent by mutableIntStateOf(0)
        private set

    /** The hand-picked accent colour (ARGB), used when [accent] is 7. */
    var customAccent by mutableIntStateOf(0xFF0B57D0.toInt())
        private set

    /** 0 = no system notifications, 1 = critical only, 2 = important and critical, 3 = everything but minor. */
    var notifyLevel by mutableIntStateOf(2)
        private set

    /** Hide Magen from screenshots and the recent-apps preview. */
    var secureScreen by mutableStateOf(false)
        private set

    /** The partner's PUBLIC key (hex). Public by design: it can verify an approval but never make one. */
    var partnerKey by mutableStateOf("")
        private set

    /** Pending request, approved extra time and used request ids; see [ExtraLedger]. */
    private var xs = ExtraState()

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("magen_extras", Context.MODE_PRIVATE)
        focus = FocusSession.decode(sp.getString("focus", null))
        commitUntil = sp.getLong("commitUntil", 0L)
        // A commitment that is still running keeps the rules read-only from the first moment, not from the first tick.
        if (commitmentActive()) RuleStore.readOnly = true
        webEnabled = sp.getBoolean("webEnabled", false)
        webDomains = sp.getStringSet("webDomains", emptySet()) ?: emptySet()
        webCategories = sp.getStringSet("webCategories", emptySet()) ?: emptySet()
        dnsGuard = sp.getBoolean("dnsGuard", false)
        places = (sp.getStringSet("places", emptySet()) ?: emptySet()).mapNotNull { Place.decode(it) }.sortedBy { it.name }
        placeRules = (sp.getStringSet("placeRules", emptySet()) ?: emptySet()).mapNotNull { PlaceRule.decode(it) }.sortedBy { it.placeName }
        keyHash = sp.getString("keyHash", null)
        partnerName = sp.getString("partnerName", "") ?: ""
        partnerPhone = sp.getString("partnerPhone", "") ?: ""
        partnerSecret = sp.getString("partnerSecret", "") ?: ""
        partnerAlerts = sp.getBoolean("partnerAlerts", false)
        communityModule = sp.getBoolean("community", RuleStore.config.shabbat.enabled)
        timeGuard = sp.getBoolean("timeGuard", false)
        maxAttempts = sp.getInt("maxAttempts", 5).let { if (it == 3 || it == 10) it else 5 }
        accent = sp.getInt("accent", 0).coerceIn(0, 7)
        customAccent = sp.getInt("accentCustom", 0xFF0B57D0.toInt())
        notifyLevel = sp.getInt("notifyLevel", 2).coerceIn(0, 3)
        secureScreen = sp.getBoolean("secureScreen", false)
        partnerKey = sp.getString("partnerKey", "") ?: ""
        xs = ExtraState(
            Pending.decode(sp.getString("pending", null)),
            (sp.getStringSet("extraGrants", emptySet()) ?: emptySet()).mapNotNull { Grant.decode(it) },
            (sp.getString("usedIds", "") ?: "").split(",").filter { it.isNotBlank() },
        )
        // Unscoped extra time from older versions lifted every block of an app; it is not carried over (at most an hour of it existed).
        if (sp.contains("extraTime")) sp.edit().remove("extraTime").apply()
    }

    // ---- time ------------------------------------------------------------------------------------

    fun now(): Long = RuleRuntime.trustedNow()

    // ---- focus -----------------------------------------------------------------------------------

    fun startFocus(minutes: Int, allowed: Set<String>, workMin: Int = 0, breakMin: Int = 0) {
        val start = now()
        val end = start + Focus.clampMinutes(minutes) * 60_000L
        focus = FocusSession(start, end, allowed, workMin, breakMin)
        sp.edit().putString("focus", focus!!.encode()).apply()
    }

    /** Ends the session now. Refused while commitment mode is on, because that mode means no way out. */
    fun stopFocus(): Boolean {
        if (commitmentActive()) return false
        focus = null
        sp.edit().remove("focus").apply()
        return true
    }

    fun focusActive(): Boolean = Focus.isActive(focus, now())

    // ---- commitment ------------------------------------------------------------------------------

    fun commitmentActive(): Boolean = Commitment.isActive(commitUntil, now())

    /** Starts or extends commitment mode for [days] days from now. It can only grow. */
    fun commitFor(days: Int) {
        val n = now()
        val target = Commitment.next(commitUntil, n + days.coerceIn(1, Commitment.MAX_DAYS) * 86_400_000L, n)
        commitUntil = target
        sp.edit().putLong("commitUntil", target).apply()
        RuleStore.readOnly = true
    }

    // ---- web -------------------------------------------------------------------------------------

    @JvmName("applyWebEnabled")
    fun setWebEnabled(on: Boolean) { if (!on && commitmentActive()) return; webEnabled = on; sp.edit().putBoolean("webEnabled", on).apply() }

    fun addDomain(raw: String): Boolean {
        val h = WebFilter.hostOf(raw) ?: raw.trim().lowercase().removePrefix("www.").takeIf { it.contains('.') && !it.contains(' ') } ?: return false
        webDomains = webDomains + h
        sp.edit().putStringSet("webDomains", webDomains).apply()
        return true
    }

    fun removeDomain(d: String) {
        if (commitmentActive()) return
        webDomains = webDomains - d
        sp.edit().putStringSet("webDomains", webDomains).apply()
    }

    fun setCategory(name: String, on: Boolean) {
        if (!on && commitmentActive()) return
        webCategories = if (on) webCategories + name else webCategories - name
        sp.edit().putStringSet("webCategories", webCategories).apply()
    }

    @JvmName("applyDnsGuard")
    fun setDnsGuard(on: Boolean) {
        if (!on && commitmentActive()) return
        dnsGuard = on
        sp.edit().putBoolean("dnsGuard", on).apply()
        // While the guard is on, Magen also closes the Private DNS page so the filter cannot be switched off from there.
        Store.setBlockedSetting("privatedns", on)
    }

    /** The same web rules, as the network layer reads them (immutable copy; never holds more than the lists themselves). */
    fun netRules(): app.magen.lock.core.NetRules =
        app.magen.lock.core.NetRules(
            webEnabled, webDomains.toSet(),
            WebFilter.Category.values().filter { it.name in webCategories }.toSet(),
            NetSettings.dohGuard,
        )

    fun webBlocked(address: String?): Boolean {
        if (!webEnabled) return false
        val cats = WebFilter.Category.values().filter { it.name in webCategories }.toSet()
        return WebFilter.blocked(address, webDomains, cats)
    }

    // ---- places ----------------------------------------------------------------------------------

    fun savePlace(p: Place) {
        places = (places.filter { it.name != p.name } + p).sortedBy { it.name }
        sp.edit().putStringSet("places", places.map { it.encode() }.toSet()).apply()
    }

    fun removePlace(name: String) {
        if (commitmentActive()) return
        places = places.filter { it.name != name }
        placeRules = placeRules.filter { it.placeName != name }
        sp.edit().putStringSet("places", places.map { it.encode() }.toSet()).putStringSet("placeRules", placeRules.map { it.encode() }.toSet()).apply()
    }

    fun saveRule(r: PlaceRule) {
        placeRules = (placeRules.filter { it.placeName != r.placeName } + r).sortedBy { it.placeName }
        sp.edit().putStringSet("placeRules", placeRules.map { it.encode() }.toSet()).apply()
    }

    fun removeRule(placeName: String) {
        if (commitmentActive()) return
        placeRules = placeRules.filter { it.placeName != placeName }
        sp.edit().putStringSet("placeRules", placeRules.map { it.encode() }.toSet()).apply()
    }

    // ---- NFC key ---------------------------------------------------------------------------------

    private fun salt(): String = sp.getString("keySalt", null) ?: Accountability.newNonce().also { sp.edit().putString("keySalt", it).apply() }

    fun pairKey(tagId: ByteArray) {
        keyHash = KeyTag.hash(salt(), tagId)
        sp.edit().putString("keyHash", keyHash).apply()
    }

    fun forgetKey() {
        if (commitmentActive()) return
        keyHash = null
        sp.edit().remove("keyHash").apply()
    }

    fun keyMatches(tagId: ByteArray) = KeyTag.matches(salt(), keyHash, tagId)

    // ---- partner ---------------------------------------------------------------------------------

    fun savePartner(name: String, phone: String, alerts: Boolean) {
        partnerName = name.trim()
        partnerPhone = phone.filter { it.isDigit() || it == '+' }
        partnerAlerts = alerts
        sp.edit().putString("partnerName", partnerName).putString("partnerPhone", partnerPhone).putBoolean("partnerAlerts", alerts).apply()
    }

    /** True when a partner is paired, with the public-key protocol or the older shared secret. */
    val partnerPaired: Boolean get() = partnerKey.isNotBlank() || partnerSecret.isNotBlank()

    private fun trust(): Trust? = when {
        partnerKey.isNotBlank() -> Trust.PublicKey(partnerKey)
        partnerSecret.isNotBlank() -> Trust.Legacy(partnerSecret)
        else -> null
    }

    /**
     * Pairs with the partner's PUBLIC key (not secret, may travel by any message). The key is accepted only together with
     * the short code ([Pairing.sas]) that the person confirmed matches the one on the partner's screen; without a
     * matching code nothing is stored. A pairing that already exists is not replaced while a commitment runs.
     * The child's phone never holds anything that can sign an approval.
     */
    fun pairWithPublicKey(text: String, confirmedSas: String): Boolean {
        val code = Pairing.parsePair(text) ?: return false
        if (!Pairing.sameSas(Pairing.sas(code), confirmedSas)) return false
        if (partnerPaired && commitmentActive()) return false
        partnerKey = code
        partnerSecret = ""
        xs = ExtraState(null, emptyList(), xs.used)
        sp.edit().putString("partnerKey", code).remove("partnerSecret").remove("pending").remove("extraGrants").apply()
        return true
    }

    /** Moves an old shared-secret pairing to a public key, only with a text the real partner made (it carries a tag from the old secret). */
    fun upgradeLegacy(text: String): Boolean {
        if (partnerSecret.isBlank() || partnerKey.isNotBlank()) return false
        val code = Pairing.parseUpgrade(text, partnerSecret) ?: return false
        partnerKey = code
        partnerSecret = ""
        xs = ExtraState(null, xs.grants, xs.used)
        sp.edit().putString("partnerKey", code).remove("partnerSecret").remove("pending").apply()
        return true
    }

    fun forgetPartner() {
        if (commitmentActive()) return
        partnerName = ""; partnerPhone = ""; partnerSecret = ""; partnerKey = ""; partnerAlerts = false
        xs = ExtraState(null, emptyList(), xs.used)
        sp.edit().remove("partnerName").remove("partnerPhone").remove("partnerSecret").remove("partnerKey").remove("partnerAlerts").remove("pending").remove("extraGrants").apply()
    }

    private fun fp(pkg: String, src: BlockSource) = ExtraPolicy.fingerprint(RuleStore.config, pkg, src)

    private fun saveExtras() {
        sp.edit().putString("pending", xs.pending?.encode()).putStringSet("extraGrants", xs.grants.map { it.encode() }.toSet())
            .putString("usedIds", xs.used.joinToString(",")).apply()
    }

    /** The request this phone would send now for [pkg], given why it is blocked ([active]); null when no honest request exists or no partner is paired. */
    fun requestMore(pkg: String, active: List<BlockSource>, minutes: Int): Pending? {
        val t = trust() ?: return null
        val legacy = t is Trust.Legacy
        val id = if (legacy) Accountability.newNonce() else Accountability.newRequestId()
        val r = ExtraLedger.request(xs, pkg, active, minutes, id, now(), { fp(pkg, it) }, legacy) ?: return null
        xs = r.first
        saveExtras()
        return r.second
    }

    fun pendingRequest(): Pending? = xs.pending

    /** The pairing id this phone puts in its requests (public-key pairing only). */
    fun pairingId(): String? = partnerKey.takeIf { it.isNotBlank() }?.let { Pairing.kid(it) }

    /** Checks the partner's answer for the pending request; on success lifts that one source of that one app. */
    fun redeem(answer: String): Redeem {
        val r = ExtraLedger.redeem(xs, trust(), pairingId(), answer, now()) { pkg, src -> fp(pkg, src) }
        if (r.second == Redeem.OK || r.second == Redeem.EXPIRED || r.second == Redeem.USED || r.second == Redeem.STALE_RULE) { xs = r.first; saveExtras() }
        return r.second
    }

    /** Sources of [pkg] that approved extra time lifts right now. */
    fun coveredSources(pkg: String): Set<BlockSource> = ExtraLedger.covered(xs, pkg, now()) { fp(pkg, it) }

    /** The sources still blocking [pkg] after approved extra time; the one place enforcement asks. */
    fun remainingSources(pkg: String, active: List<BlockSource>): List<BlockSource> =
        if (active.isEmpty()) active else ExtraPolicy.remaining(active, coveredSources(pkg))

    // ---- other settings --------------------------------------------------------------------------

    /** Turns the time guard on or off. Returns false when it could not be applied (no Device Owner) or is locked. */
    fun setTimeGuard(ctx: Context, on: Boolean): Boolean {
        if (!on && commitmentActive()) return false
        if (on && !ExtrasRuntime.applyTimeGuard(ctx, true)) return false
        if (!on) ExtrasRuntime.applyTimeGuard(ctx, false)
        timeGuard = on
        sp.edit().putBoolean("timeGuard", on).apply()
        return true
    }

    /** Fewer allowed attempts is stricter; allowing more is refused during commitment mode. */
    @JvmName("applyMaxAttempts")
    fun setMaxAttempts(n: Int) {
        val v = if (n == 3 || n == 10) n else 5
        if (v > maxAttempts && commitmentActive()) return
        maxAttempts = v
        sp.edit().putInt("maxAttempts", v).apply()
    }

    @JvmName("applyAccent")
    fun setAccent(i: Int) { accent = i.coerceIn(0, 7); sp.edit().putInt("accent", accent).apply() }
    fun chooseCustomAccent(argb: Int) { customAccent = argb or 0xFF000000.toInt(); accent = 7; sp.edit().putInt("accentCustom", customAccent).putInt("accent", 7).apply() }

    @JvmName("applyNotifyLevel")
    fun setNotifyLevel(i: Int) {
        if (i < notifyLevel && commitmentActive()) return
        notifyLevel = i.coerceIn(0, 3)
        sp.edit().putInt("notifyLevel", notifyLevel).apply()
    }

    @JvmName("applySecureScreen")
    fun setSecureScreen(on: Boolean) { secureScreen = on; sp.edit().putBoolean("secureScreen", on).apply() }

    // ---- community module ------------------------------------------------------------------------

    @JvmName("applyCommunityModule")
    fun setCommunityModule(on: Boolean) {
        communityModule = on
        sp.edit().putBoolean("community", on).apply()
    }
}
