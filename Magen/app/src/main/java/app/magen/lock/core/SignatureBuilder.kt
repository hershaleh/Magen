package app.magen.lock.core

/** A component the person can choose to block, with what the builder could and could not establish about it. */
class Candidate(val node: UiNode, val label: String, val target: Matcher?, val problems: List<String>) {
    val usable: Boolean get() = target != null && problems.isEmpty()
}

/**
 * Proposes signatures from a snapshot taken while the person is looking at the screen. It only ever proposes what the
 * [Signature]/[ScreenRule] checks accept: a view id is required, and a proposal that does not match its own snapshot
 * exactly once is withheld. An app that exposes no view ids simply yields nothing usable, which is reported, not hidden.
 */
object SignatureBuilder {
    private const val MAX_CANDIDATES = 8
    private const val MAX_ANCHORS = 3

    private fun viewIdCount(snap: ScreenSnapshot): Map<String, Int> =
        snap.nodes.filter { it.visible && !it.viewId.isNullOrBlank() }.groupingBy { it.viewId!! }.eachCount()

    /** Visible components worth offering: interactive or labelled nodes. */
    fun candidates(snap: ScreenSnapshot): List<Candidate> {
        val counts = viewIdCount(snap)
        val picked = snap.nodes.filter { it.visible && it.width > 0 && it.height > 0 && (it.clickable || it.label.isNotBlank()) }
            .sortedWith(compareByDescending<UiNode> { it.clickable }.thenByDescending { !it.viewId.isNullOrBlank() }.thenBy { it.depth })
            .take(MAX_CANDIDATES * 3)
        val out = ArrayList<Candidate>()
        for (n in picked) {
            val problems = ArrayList<String>()
            var matcher: Matcher? = null
            val id = n.viewId
            if (id.isNullOrBlank() || !id.contains(":id/")) {
                problems += "הרכיב אינו חושף מזהה (view id): אי אפשר ליצור כלל אמין"
            } else {
                matcher = Matcher(viewId = id, className = n.className, text = if ((counts[id] ?: 0) > 1) n.text.ifBlank { null } else null,
                    desc = if ((counts[id] ?: 0) > 1 && n.text.isBlank()) n.desc.ifBlank { null } else null)
                if (snap.nodes.count { matcher.matches(it, snap.nodes) } != 1) {
                    problems += "המזהה אינו ייחודי במסך: לא ניתן לדעת איזה רכיב לחסום"
                    matcher = null
                }
            }
            out += Candidate(n, n.label.ifBlank { id?.substringAfter(":id/") ?: "ללא שם" }, matcher, problems)
            if (out.size >= MAX_CANDIDATES) break
        }
        return out.sortedByDescending { it.usable }
    }

    /** Stable anchors for the screen as a whole: unique view ids, least deep first, excluding [exclude]. */
    private fun screenAnchors(snap: ScreenSnapshot, exclude: Set<String>, limit: Int): List<Matcher> {
        val counts = viewIdCount(snap)
        return snap.nodes.filter {
            it.visible && !it.viewId.isNullOrBlank() && it.viewId.contains(":id/") && counts[it.viewId] == 1 && it.viewId !in exclude
        }.sortedBy { it.depth }.take(limit).map { Matcher(viewId = it.viewId, className = it.className) }
    }

    /** A rule that blocks the whole current screen (not the app). Null when the screen cannot be identified reliably. */
    fun screenRule(id: String, snap: ScreenSnapshot, label: String): ScreenRule? {
        val pkg = snap.pkg ?: return null
        val sig = Signature(screenAnchors(snap, emptySet(), MAX_ANCHORS), snap.activity)
        if (sig.problems().isNotEmpty()) return null
        val rule = ScreenRule(id, pkg, RuleKind.SCREEN, label, sig, null, Fallback.NONE, enabled = true, verified = false)
        return confirmedOnItsOwnSnapshot(rule, snap)
    }

    /** A rule that blocks one component, found again by its own view id, on a screen identified by other anchors. */
    fun componentRule(id: String, snap: ScreenSnapshot, c: Candidate, label: String): ScreenRule? {
        val pkg = snap.pkg ?: return null
        val target = c.target ?: return null
        val others = screenAnchors(snap, setOfNotNull(target.viewId), MAX_ANCHORS - 1)
        val sig = Signature(listOf(target) + others, snap.activity)
        if (sig.problems().isNotEmpty()) return null
        val rule = ScreenRule(id, pkg, RuleKind.COMPONENT, label, sig, target, Fallback.NONE, enabled = true, verified = false)
        return confirmedOnItsOwnSnapshot(rule, snap)
    }

    /** The proposal must recognise the very screen it was made from, exactly. Otherwise it is withheld. */
    private fun confirmedOnItsOwnSnapshot(rule: ScreenRule, snap: ScreenSnapshot): ScreenRule? {
        if (rule.problems().isNotEmpty()) return null
        if (rule.signature.evaluate(snap).kind != MatchKind.MATCH) return null
        if (rule.kind == RuleKind.COMPONENT) {
            val t = rule.target ?: return null
            if (snap.nodes.count { t.matches(it, snap.nodes) } != 1) return null
        }
        return rule
    }
}
