package app.magen.lock.core

/**
 * Parent-approved extra time, scoped (stage 9.2). A child's request names ONE blocking source of ONE app; the approval
 * lifts exactly that source of exactly that app for the approved minutes, and nothing else. Pure state machine: the
 * store only persists it.
 */
object ExtraPolicy {
    /** The only sources a child may ask to be lifted. Shabbat, permanent locks, custom rules (video), focus, places, web and screen rules never are. */
    val REQUESTABLE: Set<BlockSource> = setOf(BlockSource.SCHEDULE, BlockSource.PERSONAL_QUOTA, BlockSource.GROUP_QUOTA)

    const val REQUEST_TTL_MS = 24 * 60 * 60 * 1000L

    /**
     * The source a request would name, or null when no honest request is possible: nothing blocks, or ANY active source
     * is one that extra time can never lift (then approving the rest would not open the app, and offering it would
     * suggest more than the approval can do).
     */
    fun requestSource(active: List<BlockSource>, otherBlockers: Boolean = false): BlockSource? =
        if (otherBlockers || active.isEmpty() || active.any { it !in REQUESTABLE }) null else active.first()

    /** The sources still blocking after the covered ones are lifted. A source that is not requestable is never lifted. */
    fun remaining(active: List<BlockSource>, covered: Set<BlockSource>): List<BlockSource> =
        active.filter { it !in REQUESTABLE || it !in covered }

    fun label(s: BlockSource): String = when (s) {
        BlockSource.SCHEDULE -> "חסימת שעות"
        BlockSource.PERSONAL_QUOTA -> "מכסת שימוש"
        BlockSource.GROUP_QUOTA -> "מכסת קבוצה"
        BlockSource.SHABBAT -> "שבת/חג"
        BlockSource.PERMANENT -> "נעילה קבועה"
        BlockSource.CUSTOM_RULE -> "חוק מותאם"
    }

    /** Identifies the exact rule that blocks [pkg] for [source]; a different value means the rule was edited since. */
    fun fingerprint(cfg: RuleConfig, pkg: String, source: BlockSource): String {
        val r = cfg.apps[pkg]
        val raw = when (source) {
            BlockSource.SCHEDULE -> "s:" + (r?.schedule?.let { RuleCodec.encodeSchedule(it) } ?: "-") + "#" + (cfg.deviceSchedule?.let { RuleCodec.encodeSchedule(it) } ?: "-")
            BlockSource.PERSONAL_QUOTA -> "q:" + (r?.quota?.let { RuleCodec.encodeQuota(it) } ?: "-")
            BlockSource.GROUP_QUOTA -> "g:" + (r?.groupId ?: "-") + ":" + (r?.groupId?.let { cfg.groups[it]?.quota }?.let { RuleCodec.encodeQuota(it) } ?: "-")
            else -> "x:${source.name}"
        }
        return Pairing.hex(java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())).take(16)
    }
}

class Pending(val id: String, val minutes: Int, val pkg: String, val source: BlockSource, val createdAt: Long, val fp: String, val legacy: Boolean) {
    fun encode() = "$id|$minutes|$pkg|${source.name}|$createdAt|$fp|${if (legacy) 1 else 0}"

    companion object {
        fun decode(s: String?): Pending? {
            val p = (s ?: return null).split("|")
            if (p.size != 7) return null
            return Pending(p[0], p[1].toIntOrNull() ?: return null, p[2], runCatching { BlockSource.valueOf(p[3]) }.getOrNull() ?: return null, p[4].toLongOrNull() ?: return null, p[5], p[6] == "1")
        }
    }
}

class Grant(val pkg: String, val source: BlockSource, val until: Long, val fp: String) {
    fun encode() = "$pkg|${source.name}|$until|$fp"

    companion object {
        fun decode(s: String): Grant? {
            val p = s.split("|")
            if (p.size != 4) return null
            return Grant(p[0], runCatching { BlockSource.valueOf(p[1]) }.getOrNull() ?: return null, p[2].toLongOrNull() ?: return null, p[3])
        }
    }
}

/** Who may approve: a partner's public key (current) or the old shared secret (kept until it is upgraded). */
sealed class Trust {
    class PublicKey(val code: String) : Trust()
    class Legacy(val secret: String) : Trust()
}

enum class Redeem { OK, NO_PENDING, WRONG_REQUEST, EXPIRED, STALE_RULE, BAD_SIGNATURE, USED, BAD_MINUTES, NOT_PAIRED }

class ExtraState(val pending: Pending? = null, val grants: List<Grant> = emptyList(), val used: List<String> = emptyList())

object ExtraLedger {
    /** A new request replaces any earlier one, so an old answer can never be applied to it. Null when no honest request exists. */
    fun request(s: ExtraState, pkg: String, active: List<BlockSource>, minutes: Int, id: String, now: Long, fp: (BlockSource) -> String, legacy: Boolean): Pair<ExtraState, Pending>? {
        val src = ExtraPolicy.requestSource(active) ?: return null
        if (minutes !in Pairing.ALLOWED_MINUTES) return null
        val p = Pending(id, minutes, pkg, src, now, fp(src), legacy)
        return ExtraState(p, s.grants, s.used) to p
    }

    /** Sources of [pkg] currently lifted: an unexpired grant whose rule has not been edited since. */
    fun covered(s: ExtraState, pkg: String, now: Long, fp: (BlockSource) -> String): Set<BlockSource> =
        s.grants.filter { it.pkg == pkg && it.until > now && it.source in ExtraPolicy.REQUESTABLE && it.fp == fp(it.source) }.map { it.source }.toSet()

    /** [answer] is the signed approval text (public key) or the six digits (legacy). Verifies, then grants and uses the request up. */
    fun redeem(s: ExtraState, trust: Trust?, kid: String?, answer: String, now: Long, fp: (String, BlockSource) -> String): Pair<ExtraState, Redeem> {
        val p = s.pending ?: return s to Redeem.NO_PENDING
        if (trust == null) return s to Redeem.NOT_PAIRED
        if (now - p.createdAt > ExtraPolicy.REQUEST_TTL_MS || now < p.createdAt) return ExtraState(null, s.grants, s.used) to Redeem.EXPIRED
        if (p.id in s.used) return ExtraState(null, s.grants, s.used) to Redeem.USED
        var minutes = p.minutes
        when (trust) {
            is Trust.Legacy -> if (!p.legacy || !Accountability.verify(trust.secret, p.id, p.minutes, answer, s.used.toSet())) return s to Redeem.BAD_SIGNATURE
            is Trust.PublicKey -> {
                if (p.legacy) return s to Redeem.BAD_SIGNATURE
                val a = Pairing.parseApproval(answer) ?: return s to Redeem.BAD_SIGNATURE
                if (a.id != p.id) return s to Redeem.WRONG_REQUEST
                if (a.minutes !in Pairing.ALLOWED_MINUTES) return s to Redeem.BAD_MINUTES
                if (!Pairing.verify(trust.code, Pairing.message(kid ?: Pairing.kid(trust.code), p.id, p.pkg, p.source, a.minutes), a.signature)) return s to Redeem.BAD_SIGNATURE
                minutes = a.minutes
            }
        }
        // The rule that blocked the app when the child asked must still be the same rule.
        if (fp(p.pkg, p.source) != p.fp) return ExtraState(null, s.grants, s.used) to Redeem.STALE_RULE
        val grants = s.grants.filter { it.until > now && !(it.pkg == p.pkg && it.source == p.source) } + Grant(p.pkg, p.source, now + minutes * 60_000L, p.fp)
        return ExtraState(null, grants, (s.used + p.id).takeLast(50)) to Redeem.OK
    }
}
