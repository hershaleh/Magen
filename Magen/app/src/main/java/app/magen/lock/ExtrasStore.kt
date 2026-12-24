package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.Accountability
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

    /**
     * True only in the moments after a pairing code was created, so it can be handed to the partner. Memory only: it
     * is never shown again later (after the screen is closed or the app restarts), because anyone who can read the code
     * could compute the partner's approval and give themselves more time.
     */
    var pairingCodeVisible by mutableStateOf(false)
        private set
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

    /** Package -> trusted ms until which a partner-approved extra time lasts. */
    var extraTime by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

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
        extraTime = (sp.getStringSet("extraTime", emptySet()) ?: emptySet()).mapNotNull {
            val i = it.lastIndexOf('='); if (i < 0) null else it.substring(0, i) to (it.substring(i + 1).toLongOrNull() ?: return@mapNotNull null)
        }.toMap()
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

    /** A new code replaces the old one; while a commitment runs an existing pairing cannot be swapped out. */
    fun newPairingSecret(): String {
        if (partnerSecret.isNotBlank() && commitmentActive()) return ""
        partnerSecret = Accountability.newSecret()
        pairingCodeVisible = true
        sp.edit().putString("partnerSecret", partnerSecret).apply()
        return partnerSecret
    }

    fun setPairingSecret(secret: String) {
        partnerSecret = secret.trim().uppercase()
        sp.edit().putString("partnerSecret", partnerSecret).apply()
    }

    fun forgetPartner() {
        if (commitmentActive()) return
        partnerName = ""; partnerPhone = ""; partnerSecret = ""; partnerAlerts = false; pairingCodeVisible = false
        sp.edit().remove("partnerName").remove("partnerPhone").remove("partnerSecret").remove("partnerAlerts").apply()
    }

    private fun usedNonces(): Set<String> = sp.getStringSet("usedNonces", emptySet()) ?: emptySet()

    /** Request waiting for an answer: nonce|minutes|package. */
    fun createRequest(pkg: String, minutes: Int): String {
        val nonce = Accountability.newNonce()
        sp.edit().putString("pending", "$nonce|$minutes|$pkg").apply()
        return nonce
    }

    fun pendingRequest(): Triple<String, Int, String>? {
        val p = (sp.getString("pending", null) ?: return null).split("|", limit = 3)
        if (p.size != 3) return null
        return Triple(p[0], p[1].toIntOrNull() ?: return null, p[2])
    }

    /** Checks the partner's answer for the pending request; on success grants the extra time and uses up the request. */
    fun applyAnswer(answer: String): Boolean {
        val (nonce, minutes, pkg) = pendingRequest() ?: return false
        if (partnerSecret.isBlank() || !Accountability.verify(partnerSecret, nonce, minutes, answer, usedNonces())) return false
        sp.edit().putStringSet("usedNonces", (usedNonces() + nonce).toList().takeLast(50).toSet()).remove("pending").apply()
        grantExtra(pkg, minutes)
        return true
    }

    private fun grantExtra(pkg: String, minutes: Int) {
        val until = now() + minutes * 60_000L
        extraTime = extraTime.filterValues { it > now() } + (pkg to until)
        sp.edit().putStringSet("extraTime", extraTime.map { "${it.key}=${it.value}" }.toSet()).apply()
    }

    fun hasExtra(pkg: String) = (extraTime[pkg] ?: 0L) > now()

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
