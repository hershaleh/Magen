package app.magen.lock.core

/**
 * Text form of the screen rules for one preference value. Strict: anything unreadable gives null and the caller keeps
 * what it had. Rules that arrive this way are cleaned by [ScreenRuleSet.sanitize]; a decoded rule keeps its stored
 * `verified` flag, but [ScreenRuleCodec.decode] with `trusted = false` (imports) clears it so nothing enforces unreviewed.
 *
 * Format: one rule per line: id;pkg;kind;label;fallback;enabled;verified;activity;target;anchor|anchor|...;ocr|ocr...
 * where an ocr condition is text@minConfidence (escaped). Older lines without the last field are still read.
 * where a matcher is v=..,c=..,t=..,d=..,k=..,p=.. (escaped, omitted when unset).
 */
object ScreenRuleCodec {
    private fun enc(m: Matcher): String = listOfNotNull(
        m.viewId?.let { "v=${RuleCodec.esc(it)}" }, m.className?.let { "c=${RuleCodec.esc(it)}" },
        m.text?.let { "t=${RuleCodec.esc(it)}" }, m.desc?.let { "d=${RuleCodec.esc(it)}" },
        m.clickable?.let { "k=${if (it) 1 else 0}" }, m.parentViewId?.let { "p=${RuleCodec.esc(it)}" },
    ).joinToString(",")

    private fun dec(s: String): Matcher? {
        if (s.isEmpty()) return null
        var v: String? = null; var c: String? = null; var t: String? = null; var d: String? = null
        var k: Boolean? = null; var p: String? = null
        for (part in s.split(",")) {
            val i = part.indexOf('=')
            if (i < 1) return null
            val value = part.substring(i + 1)
            when (part.substring(0, i)) {
                "v" -> v = RuleCodec.unesc(value) ?: return null
                "c" -> c = RuleCodec.unesc(value) ?: return null
                "t" -> t = RuleCodec.unesc(value) ?: return null
                "d" -> d = RuleCodec.unesc(value) ?: return null
                "k" -> k = when (value) { "1" -> true; "0" -> false; else -> return null }
                "p" -> p = RuleCodec.unesc(value) ?: return null
                else -> return null
            }
        }
        return Matcher(v, c, t, d, k, p)
    }

    fun encode(rules: List<ScreenRule>): String = rules.joinToString("\n") { r ->
        listOf(
            RuleCodec.esc(r.id), RuleCodec.esc(r.pkg), r.kind.name, RuleCodec.esc(r.label), r.fallback.name,
            if (r.enabled) "1" else "0", if (r.verified) "1" else "0", RuleCodec.esc(r.signature.activity ?: ""),
            r.target?.let { enc(it) } ?: "", r.signature.anchors.joinToString("|") { enc(it) },
            r.signature.visual.joinToString("|") { "${RuleCodec.esc(it.text)}@${it.minConfidence}" + "@${it.confirmations}" },
        ).joinToString(";")
    }

    fun decode(text: String, trusted: Boolean = true): List<ScreenRule>? {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<ScreenRule>()
        for (line in text.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split(";")
            if (f.size != 10 && f.size != 11) return null
            val id = RuleCodec.unesc(f[0]) ?: return null
            val pkg = RuleCodec.unesc(f[1]) ?: return null
            val kind = runCatching { RuleKind.valueOf(f[2]) }.getOrNull() ?: return null
            val label = RuleCodec.unesc(f[3]) ?: return null
            val fb = runCatching { Fallback.valueOf(f[4]) }.getOrNull() ?: return null
            val activity = (RuleCodec.unesc(f[7]) ?: return null).ifEmpty { null }
            val target = if (f[8].isEmpty()) null else (dec(f[8]) ?: return null)
            val anchors = if (f[9].isEmpty()) emptyList() else f[9].split("|").map { dec(it) ?: return null }
            val visual = if (f.size < 11 || f[10].isEmpty()) emptyList() else f[10].split("|").map { v ->
                // text@confidence@confirmations (written now) or text@confidence (older rules); the text itself may contain '@'.
                val last = v.lastIndexOf('@')
                if (last < 1) return null
                val lastNum = v.substring(last + 1).toIntOrNull() ?: return null
                val prev = v.lastIndexOf('@', last - 1)
                val prevNum = if (prev >= 1) v.substring(prev + 1, last).toIntOrNull() else null
                if (prevNum != null) VisualAnchor(RuleCodec.unesc(v.substring(0, prev)) ?: return null, prevNum, lastNum)
                else VisualAnchor(RuleCodec.unesc(v.substring(0, last)) ?: return null, lastNum)
            }
            out += ScreenRule(id, pkg, kind, label, Signature(anchors, activity, visual), target, fb, f[5] == "1", trusted && f[6] == "1")
        }
        return ScreenRuleSet.sanitize(out)
    }
}
