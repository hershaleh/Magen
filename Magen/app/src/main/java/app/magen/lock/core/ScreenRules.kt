package app.magen.lock.core

/**
 * Screen and component rules: block one screen of an app, or one component on a screen, with everything else in the
 * app staying usable. Pure logic over a snapshot of the accessibility tree, so it runs on the JVM.
 *
 * Principles (spec section 3 and 8):
 * - Recognition is separate from enforcement. A match is not a block; the engine ([ScreenRuleEngine]) decides.
 * - No rule enforces on uncertain recognition: only a full match that includes a stable view id counts.
 * - A changed signature is "needs revalidation", never a guess and never a block of something else.
 * - Nothing here ever blocks a whole app.
 */

/** Lower-case, single-spaced text, so wording differences in whitespace or case do not break a match. */
internal fun normText(s: String?): String = (s ?: "").trim().lowercase().replace(Regex("\\s+"), " ")

/** One visible piece of the screen as the accessibility tree reports it. [parent] is the index of the parent node or -1. */
class UiNode(
    val index: Int,
    val parent: Int,
    val depth: Int,
    val viewId: String?,
    val className: String?,
    val text: String,
    val desc: String,
    val clickable: Boolean,
    val enabled: Boolean,
    val visible: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong().coerceAtLeast(0) * height.toLong().coerceAtLeast(0)
    val label: String get() = text.ifBlank { desc }
}

/**
 * What the service read from the screen. [pkg] is the package of the window root that was read; [eventPkg] is the
 * package the triggering event named (null when the read was not triggered by an event). A snapshot whose two
 * packages differ, or that is old, is stale and must not be used to enforce anything.
 */
class ScreenSnapshot(
    val pkg: String?,
    val eventPkg: String?,
    val activity: String?,
    val nodes: List<UiNode>,
    val screenWidth: Int,
    val screenHeight: Int,
    val capturedAtMs: Long,
    val eventAtMs: Long? = null,
    /** Counts "the screen changed" events (see [VisualRead.generation]); only the OCR condition uses it. */
    val screenGeneration: Long = 0,
    /** The latest OCR pass, if OCR is on. Never used for anything but a rule's OCR condition. */
    val visual: VisualRead? = null,
    /** The last few OCR passes, oldest first, for moving content. Summaries of readings; never pictures. */
    val visualHistory: List<VisualRead> = emptyList(),
) {
    fun isFresh(nowMs: Long, maxAgeMs: Long = MAX_AGE_MS): Boolean =
        pkg != null && (eventPkg == null || eventPkg == pkg) &&
            nowMs - capturedAtMs in 0..maxAgeMs &&
            (eventAtMs == null || capturedAtMs - eventAtMs in 0..maxAgeMs)

    companion object {
        const val MAX_AGE_MS = 1_500L
    }
}

/** One thing to look for in a node. Every given field must match; at least one field is required. */
class Matcher(
    val viewId: String? = null,
    val className: String? = null,
    val text: String? = null,
    val desc: String? = null,
    val clickable: Boolean? = null,
    val parentViewId: String? = null,
) {
    /** True when this matcher is anchored on a view id, which an app's wording or layout changes do not move. */
    val strong: Boolean get() = !viewId.isNullOrBlank() && viewId.contains(":id/")

    val constraints: Int
        get() = listOf(viewId, className, text, desc, clickable, parentViewId).count { it != null }

    fun matches(n: UiNode, all: List<UiNode>): Boolean {
        if (!n.visible) return false
        if (viewId != null && n.viewId != viewId) return false
        if (className != null && n.className != className) return false
        if (text != null && normText(n.text) != normText(text)) return false
        if (desc != null && normText(n.desc) != normText(desc)) return false
        if (clickable != null && n.clickable != clickable) return false
        if (parentViewId != null && all.getOrNull(n.parent)?.viewId != parentViewId) return false
        return true
    }

    /** Same view id exists but another constraint no longer holds: the app changed, not the screen. */
    fun drifted(n: UiNode, all: List<UiNode>): Boolean =
        viewId != null && n.viewId == viewId && n.visible && !matches(n, all)
}

enum class MatchKind { NO_MATCH, PARTIAL, DRIFTED, MATCH }

class MatchResult(val kind: MatchKind, val reason: String, val visual: VisualOutcome = VisualOutcome.NOT_USED)

/** What identifies a screen: its anchors, and optionally the activity (window class) it lives in. */
class Signature(val anchors: List<Matcher>, val activity: String? = null, val visual: List<VisualAnchor> = emptyList()) {
    /** Reasons this signature is too weak to enforce on; empty when it is acceptable. */
    fun problems(): List<String> {
        val p = ArrayList<String>()
        if (anchors.isEmpty()) p += "אין עוגני זיהוי"
        if (anchors.size > MAX_ANCHORS) p += "יותר מדי עוגנים"
        if (anchors.any { it.constraints == 0 }) p += "עוגן ריק"
        if (anchors.none { it.strong }) p += "אין מזהה יציב (view id): זיהוי לפי טקסט או מיקום בלבד אינו אמין"
        if (anchors.size < 2 && activity.isNullOrBlank()) p += "עוגן יחיד בלי Activity: זיהוי חלש"
        if (visual.size > MAX_VISUAL) p += "יותר מדי תנאי OCR"
        if (visual.isNotEmpty() && activity.isNullOrBlank()) p += "תנאי OCR דורש Activity: טקסט חזותי לבדו אינו מזהה מסך"
        visual.forEach { p += it.problems() }
        return p
    }

    fun evaluate(s: ScreenSnapshot): MatchResult {
        if (anchors.isEmpty()) return MatchResult(MatchKind.NO_MATCH, "אין עוגנים")
        val activityOk = when {
            activity.isNullOrBlank() -> true
            s.activity == null -> false
            else -> s.activity == activity
        }
        var matched = 0
        var drifted = false
        for (a in anchors) {
            val hit = s.nodes.any { a.matches(it, s.nodes) }
            if (hit) matched++ else if (s.nodes.any { a.drifted(it, s.nodes) }) drifted = true
        }
        if (matched == anchors.size && activityOk && visual.isNotEmpty()) return evaluateVisual(s)
        return when {
            matched == anchors.size && activityOk -> MatchResult(MatchKind.MATCH, "כל העוגנים נמצאו")
            matched == anchors.size -> MatchResult(MatchKind.PARTIAL, "העוגנים נמצאו אך ה-Activity לא תואם או לא ידוע")
            drifted -> MatchResult(MatchKind.DRIFTED, "מזהה קיים אך טקסט/מחלקה השתנו: נדרש אימות מחדש")
            matched > 0 -> MatchResult(MatchKind.PARTIAL, "נמצאו $matched מתוך ${anchors.size} עוגנים")
            else -> MatchResult(MatchKind.NO_MATCH, "המסך אינו תואם")
        }
    }

    /** The structure matched; now the OCR condition decides. Only a confident, current read gives MATCH. */
    private fun evaluateVisual(s: ScreenSnapshot): MatchResult {
        val (outcome, why) = VisualText.evaluate(visual, s.visual, s)
        val kind = when (outcome) {
            VisualOutcome.FOUND -> MatchKind.MATCH
            VisualOutcome.ABSENT -> MatchKind.NO_MATCH
            else -> MatchKind.PARTIAL
        }
        return MatchResult(kind, why, outcome)
    }

    companion object {
        const val MAX_ANCHORS = 6
        const val MAX_VISUAL = 3
    }
}

/**
 * Which window-state class names are the app's own screens. Framework dialogs, popups and support-library views must
 * not replace the remembered activity: after such a dialog closes no new state event may arrive, and a rule that
 * names an activity would then stay "uncertain" and quietly stop enforcing.
 */
object ActivityNames {
    private val FRAMEWORK = listOf("android.", "androidx.", "com.android.", "com.google.android.material.", "com.google.android.gms.")

    fun accepts(cls: String?, pkg: String): Boolean {
        if (cls.isNullOrBlank() || FRAMEWORK.any { cls.startsWith(it) }) return false
        return cls.endsWith("Activity") || cls.startsWith(pkg)
    }
}

enum class RuleKind { SCREEN, COMPONENT }

/** What to do if the rule's own action fails. NONE is the default: a failed rule is reported, never widened. */
enum class Fallback {
    NONE,
    /** COMPONENT only: go back one screen if the cover cannot be placed. */
    BACK,
    /** SCREEN only: go to the home screen if going back does not remove the screen. */
    HOME,
}

class ScreenRule(
    val id: String,
    val pkg: String,
    val kind: RuleKind,
    val label: String,
    val signature: Signature,
    /** The component to block (COMPONENT rules). It must be found exactly once on a matching screen. */
    val target: Matcher? = null,
    val fallback: Fallback = Fallback.NONE,
    val enabled: Boolean = true,
    /** False until the person confirmed the rule against the real screen. An unverified rule never enforces. */
    val verified: Boolean = false,
) {
    fun copy(enabled: Boolean = this.enabled, verified: Boolean = this.verified) =
        ScreenRule(id, pkg, kind, label, signature, target, fallback, enabled, verified)

    /** The same rule with other OCR conditions. The signature changed, so the person must confirm it again. */
    fun withVisual(visual: List<VisualAnchor>) =
        ScreenRule(id, pkg, kind, label, Signature(signature.anchors, signature.activity, visual), target, fallback, enabled, verified = false)

    /** Why this rule cannot be used at all (structure, not state), empty when sound. */
    fun problems(): List<String> {
        val p = ArrayList(signature.problems())
        if (pkg.isBlank()) p += "אין חבילה"
        if (kind == RuleKind.COMPONENT && (target == null || target.constraints == 0)) p += "כלל רכיב בלי יעד"
        if (kind == RuleKind.COMPONENT && target != null && !target.strong) p += "יעד הרכיב ללא מזהה יציב"
        if (kind == RuleKind.SCREEN && target != null) p += "כלל מסך אינו מקבל יעד"
        if (kind == RuleKind.SCREEN && fallback == Fallback.BACK) p += "חלופה לא תואמת למסך"
        if (kind == RuleKind.COMPONENT && fallback == Fallback.HOME) p += "חלופה לא תואמת לרכיב"
        if (kind == RuleKind.COMPONENT && signature.visual.isNotEmpty()) p += "תנאי OCR נתמך רק בכלל מסך"
        return p
    }
}

object ScreenRuleSet {
    /**
     * Drops what must never exist: rules for Magen or its Keeper, rules with a blank id or package, and duplicate ids.
     * Used when rules are created, loaded and imported, so SelfGuard holds for every way a rule can arrive.
     */
    fun sanitize(rules: List<ScreenRule>): List<ScreenRule> {
        val seen = HashSet<String>()
        return rules.filter { it.id.isNotBlank() && it.pkg.isNotBlank() && !SelfGuard.isProtectedLoose(it.pkg) && seen.add(it.id) }
    }
}
