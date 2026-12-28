package app.magen.lock.core

/** What the engine knows about one rule. Recognition, enforcement and failure are kept apart on purpose. */
enum class EnfState {
    /** The rule is off. */
    DISABLED,
    /** Not confirmed by the person yet: it never enforces. */
    UNVERIFIED_RULE,
    /** The package is Magen, its Keeper or an essential system app: never enforced. */
    EXCLUDED,
    /** The rule's screen is not on screen now. */
    NOT_DETECTED,
    /** Seen but not certain enough to act (partial, ambiguous, suspicious bounds). Nothing is blocked. */
    DETECTED_UNCERTAIN,
    /** The app changed since the rule was made. Nothing is blocked until the rule is checked again. */
    NEEDS_REVALIDATION,
    /** The action was taken and the result was read back (the screen is gone). */
    ENFORCED_VERIFIED,
    /** The action was taken but cannot be proven (a cover on a component, or a back not yet confirmed). */
    ENFORCED_UNCERTAIN,
    /** The action did not work. Reported; the rule never widens to the whole app unless a fallback was chosen. */
    FAILED,
}

/**
 * [visual] says what the rule's OCR condition found, separately from [state]: text recognised (FOUND), recognition
 * not certain (UNCERTAIN/STALE/UNAVAILABLE), the rule matching, the action taken and the action verified are all
 * different facts and are reported as such.
 */
class RuleStatus(val state: EnfState, val detail: String, val visual: VisualOutcome = VisualOutcome.NOT_USED)

sealed class ScreenAction {
    abstract val ruleId: String
    class GoBack(override val ruleId: String) : ScreenAction()
    class GoHome(override val ruleId: String) : ScreenAction()
    class Cover(override val ruleId: String, val left: Int, val top: Int, val right: Int, val bottom: Int) : ScreenAction()
    class Uncover(override val ruleId: String) : ScreenAction()
    /** The rule kept failing in a way that suggests it is too broad: switch it off and tell the person. */
    class AutoDisable(override val ruleId: String, val reason: String) : ScreenAction()
}

/**
 * Turns snapshots into actions and keeps the per-rule state. Pure and single-threaded by contract: the caller
 * serialises calls. It never acts on a stale snapshot, never acts on an uncertain match, and never loops: a screen
 * that comes back after [MAX_ATTEMPTS] backs within [WINDOW_MS] is reported as failed and left alone for [COOLDOWN_MS].
 */
class ScreenRuleEngine(private val essential: (String) -> Boolean) {
    private class Run(var status: RuleStatus = RuleStatus(EnfState.NOT_DETECTED, "")) {
        var attempts = 0
        var windowStart = 0L
        var lastActionAt = 0L
        var cooldownUntil = 0L
        var pendingVerify = false
        var failedCycles = 0
        var covered: IntArray? = null
        var coverFailed = false
        var fallbackUsed = false
    }

    private val runs = HashMap<String, Run>()

    private fun run(id: String) = runs.getOrPut(id) { Run() }

    val statuses: Map<String, RuleStatus> get() = runs.mapValues { it.value.status }

    fun statusOf(id: String): RuleStatus? = runs[id]?.status

    /** Forget rules that no longer exist, so a removed rule cannot leave a cover behind. */
    fun retain(ids: Set<String>): List<ScreenAction> {
        val out = ArrayList<ScreenAction>()
        val gone = runs.keys.filter { it !in ids }
        for (id in gone) {
            if (runs[id]?.covered != null) out += ScreenAction.Uncover(id)
            runs.remove(id)
        }
        return out
    }

    /** The cover for [ruleId] could not be placed. */
    fun onCoverResult(ruleId: String, placed: Boolean) {
        val r = run(ruleId)
        if (placed) { r.coverFailed = false; return }
        r.covered = null
        r.coverFailed = true
        r.status = RuleStatus(EnfState.FAILED, "לא ניתן היה להציב כיסוי על הרכיב")
    }

    /** A different package is in front, or the service stopped seeing [pkg]: covers must go, back-verification resolves. */
    fun onPackageLeft(pkg: String, rules: List<ScreenRule>): List<ScreenAction> {
        val out = ArrayList<ScreenAction>()
        for (rule in rules) {
            if (rule.pkg != pkg) continue
            val r = run(rule.id)
            if (r.covered != null) { r.covered = null; out += ScreenAction.Uncover(rule.id) }
            if (r.pendingVerify) {
                // The app left the front after the back. That may be the back itself (the screen was the app's
                // root) or the person leaving; the screen cannot be read any more, so this is not proof.
                r.pendingVerify = false
                r.attempts = 0
                r.status = RuleStatus(EnfState.ENFORCED_UNCERTAIN, "האפליקציה נסגרה לאחר החזרה; לא ניתן היה לקרוא את המסך כדי לאמת")
            } else if (r.status.state != EnfState.FAILED && r.status.state != EnfState.NEEDS_REVALIDATION) {
                r.status = RuleStatus(EnfState.NOT_DETECTED, "")
            }
        }
        return out
    }

    fun evaluate(rules: List<ScreenRule>, snap: ScreenSnapshot, nowMs: Long): List<ScreenAction> {
        val out = ArrayList<ScreenAction>()
        for (rule in rules) {
            val r = run(rule.id)
            // Static reasons first: they hold whether or not the screen is visible.
            val problems = rule.problems()
            when {
                SelfGuard.isProtectedLoose(rule.pkg) || essential(rule.pkg) -> {
                    r.status = RuleStatus(EnfState.EXCLUDED, "אפליקציה מוגנת או חיונית: לעולם לא נחסמת")
                    uncover(rule, r, out); continue
                }
                !rule.enabled -> { r.status = RuleStatus(EnfState.DISABLED, ""); uncover(rule, r, out); continue }
                !rule.verified -> { r.status = RuleStatus(EnfState.UNVERIFIED_RULE, "הכלל טרם אושר ולכן אינו נאכף"); uncover(rule, r, out); continue }
                problems.isNotEmpty() -> { r.status = RuleStatus(EnfState.NEEDS_REVALIDATION, problems.joinToString("; ")); uncover(rule, r, out); continue }
            }
            if (rule.pkg != snap.pkg) continue // handled by onPackageLeft
            // An old or mismatched read must not change state or act.
            if (!snap.isFresh(nowMs)) continue
            val m = rule.signature.evaluate(snap)
            when (m.kind) {
                MatchKind.NO_MATCH -> {
                    r.coverFailed = false
                    uncover(rule, r, out)
                    if (r.pendingVerify) {
                        r.pendingVerify = false
                        r.attempts = 0
                        r.status = RuleStatus(EnfState.ENFORCED_VERIFIED, if (rule.signature.visual.isNotEmpty()) "היעד אינו מופיע עוד לאחר החזרה" else "המסך נסגר לאחר החזרה")
                    } else if (r.status.state == EnfState.ENFORCED_VERIFIED) {
                        // Keep the last proof until the screen shows up again: it must not vanish at the next read.
                    } else if (r.status.state != EnfState.FAILED || nowMs >= r.cooldownUntil) {
                        r.status = RuleStatus(EnfState.NOT_DETECTED, "")
                    }
                }
                MatchKind.PARTIAL -> {
                    r.coverFailed = false; uncover(rule, r, out)
                    // A half-read screen right after the back is the closing transition, not a new screen (stage 9.4: on the
                    // emulator the old screen was read once without its activity name between the back and the next
                    // screen, the proof was dropped and the rule was reported "not detected" although it had worked).
                    // The wait for proof survives for a short moment only; a later partial read is not about our back.
                    if (!(r.pendingVerify && nowMs - r.lastActionAt <= VERIFY_GRACE_MS)) r.pendingVerify = false
                    r.status = RuleStatus(EnfState.DETECTED_UNCERTAIN, m.reason)
                }
                MatchKind.DRIFTED -> { uncover(rule, r, out); r.pendingVerify = false; r.status = RuleStatus(EnfState.NEEDS_REVALIDATION, m.reason) }
                MatchKind.MATCH -> when (rule.kind) {
                    RuleKind.SCREEN -> enforceScreen(rule, r, nowMs, out)
                    RuleKind.COMPONENT -> enforceComponent(rule, r, snap, nowMs, out)
                }
            }
            if (rule.signature.visual.isNotEmpty()) {
                val v = if (m.visual == VisualOutcome.NOT_USED) VisualOutcome.NOT_NEEDED else m.visual
                val detail = if (r.status.state == EnfState.NOT_DETECTED && m.visual != VisualOutcome.NOT_USED) m.reason else r.status.detail
                r.status = RuleStatus(r.status.state, detail, v)
            }
        }
        return out
    }

    private fun uncover(rule: ScreenRule, r: Run, out: MutableList<ScreenAction>) {
        if (r.covered != null) { r.covered = null; out += ScreenAction.Uncover(rule.id) }
    }

    private fun enforceScreen(rule: ScreenRule, r: Run, now: Long, out: MutableList<ScreenAction>) {
        if (now < r.cooldownUntil) return // already failed: report, do not fight the app
        if (now - r.windowStart > WINDOW_MS) { r.windowStart = now; r.attempts = 0 }
        if (r.attempts >= MAX_ATTEMPTS) {
            r.cooldownUntil = now + COOLDOWN_MS
            r.pendingVerify = false
            r.failedCycles++
            r.attempts = 0
            if (r.failedCycles >= MAX_FAILED_CYCLES) {
                r.status = RuleStatus(EnfState.NEEDS_REVALIDATION, "הכלל נכשל שוב ושוב: ייתכן שהוא רחב מדי. כובה אוטומטית")
                out += ScreenAction.AutoDisable(rule.id, "failed repeatedly")
                return
            }
            r.status = RuleStatus(EnfState.FAILED, "המסך חזר אחרי $MAX_ATTEMPTS ניסיונות חזרה")
            if (rule.fallback == Fallback.HOME) { out += ScreenAction.GoHome(rule.id); r.lastActionAt = now }
            return
        }
        if (now - r.lastActionAt < MIN_GAP_MS) return
        r.attempts++
        r.lastActionAt = now
        r.pendingVerify = true
        r.status = RuleStatus(EnfState.ENFORCED_UNCERTAIN, "נשלחה חזרה, ממתין לאישור שהמסך נסגר")
        out += ScreenAction.GoBack(rule.id)
    }

    private fun enforceComponent(rule: ScreenRule, r: Run, snap: ScreenSnapshot, now: Long, out: MutableList<ScreenAction>) {
        val target = rule.target ?: return
        val found = snap.nodes.filter { target.matches(it, snap.nodes) && it.width > 0 && it.height > 0 }
        when {
            found.isEmpty() -> { uncover(rule, r, out); r.status = RuleStatus(EnfState.DETECTED_UNCERTAIN, "המסך זוהה אך הרכיב לא נמצא"); return }
            found.size > 1 -> { uncover(rule, r, out); r.status = RuleStatus(EnfState.DETECTED_UNCERTAIN, "כמה רכיבים מתאימים (${found.size}): לא נחסם, כדי לא לחסום רכיב לא נכון"); return }
        }
        val n = found[0]
        // Cover what is actually visible: a partly scrolled-out component must stay blocked, so the bounds are clipped
        // to the screen. The area check is on the clipped part, so a node that spans the whole screen is still refused.
        val l = maxOf(n.left, 0); val t = maxOf(n.top, 0)
        val rr = minOf(n.right, snap.screenWidth); val bb = minOf(n.bottom, snap.screenHeight)
        val screenArea = snap.screenWidth.toLong() * snap.screenHeight.toLong()
        val area = (rr - l).toLong().coerceAtLeast(0) * (bb - t).toLong().coerceAtLeast(0)
        if (screenArea <= 0 || area <= 0) {
            uncover(rule, r, out)
            r.status = RuleStatus(EnfState.DETECTED_UNCERTAIN, "הרכיב מחוץ לאזור הנראה של המסך: לא נחסם")
            return
        }
        if (area * 100 > screenArea * MAX_COVER_PERCENT) {
            uncover(rule, r, out)
            r.status = RuleStatus(EnfState.DETECTED_UNCERTAIN, "גבולות הרכיב חשודים (גדולים מדי): לא נחסם")
            return
        }
        if (r.coverFailed) {
            r.status = RuleStatus(EnfState.FAILED, "לא ניתן היה להציב כיסוי על הרכיב")
            if (rule.fallback == Fallback.BACK && !r.fallbackUsed && now - r.lastActionAt >= MIN_GAP_MS) {
                r.fallbackUsed = true; r.lastActionAt = now; out += ScreenAction.GoBack(rule.id)
            }
            return
        }
        val b = intArrayOf(l, t, rr, bb)
        val same = r.covered?.contentEquals(b) == true
        if (!same) {
            r.covered = b
            out += ScreenAction.Cover(rule.id, l, t, rr, bb)
        }
        r.fallbackUsed = false
        r.status = RuleStatus(EnfState.ENFORCED_UNCERTAIN, "כיסוי מונח על הרכיב. אי אפשר להוכיח שהפעולה חסומה (קיצורי דרך, שירותי נגישות אחרים והתראות עוקפים)")
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val WINDOW_MS = 10_000L
        const val COOLDOWN_MS = 30_000L
        const val MIN_GAP_MS = 400L
        /** How long after a back a partial read of the old screen still counts as part of that back. */
        const val VERIFY_GRACE_MS = 3_000L
        const val MAX_FAILED_CYCLES = 2
        const val MAX_COVER_PERCENT = 40
    }
}
