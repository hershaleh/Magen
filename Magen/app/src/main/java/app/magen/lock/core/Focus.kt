package app.magen.lock.core

/**
 * A focus session: for a while, every app that is not on the allowed list is blocked. With a work/break rhythm
 * (Pomodoro) the blocking pauses during each break. All times are trusted milliseconds.
 */
class FocusSession(
    val startMs: Long,
    val endMs: Long,
    val allowed: Set<String>,
    /** Work minutes of one round; 0 means one continuous block until [endMs]. */
    val workMin: Int = 0,
    val breakMin: Int = 0,
) {
    val isPomodoro: Boolean get() = workMin > 0 && breakMin > 0

    fun encode(): String = listOf(startMs, endMs, workMin, breakMin).joinToString(",") + "|" + allowed.sorted().joinToString(",")

    companion object {
        fun decode(s: String?): FocusSession? {
            if (s.isNullOrBlank()) return null
            val parts = s.split("|", limit = 2)
            val n = parts[0].split(",").mapNotNull { it.toLongOrNull() }
            if (n.size != 4) return null
            val allowed = parts.getOrNull(1).orEmpty().split(",").filter { it.isNotBlank() }.toSet()
            return FocusSession(n[0], n[1], allowed, n[2].toInt(), n[3].toInt())
        }
    }
}

enum class FocusPhase { NONE, WORK, BREAK }

object Focus {
    const val MAX_MINUTES = 12 * 60

    /** Where the session stands at [nowMs] and how many milliseconds remain in the current phase. */
    class State(val phase: FocusPhase, val phaseRemainingMs: Long, val totalRemainingMs: Long, val round: Int)

    fun state(s: FocusSession?, nowMs: Long): State {
        if (s == null || nowMs >= s.endMs || nowMs < s.startMs - 60_000L) return State(FocusPhase.NONE, 0, 0, 0)
        val total = s.endMs - nowMs
        if (!s.isPomodoro) return State(FocusPhase.WORK, total, total, 1)
        val work = s.workMin * 60_000L
        val brk = s.breakMin * 60_000L
        val cycle = work + brk
        val into = (nowMs - s.startMs).coerceAtLeast(0)
        val round = (into / cycle).toInt() + 1
        val inCycle = into % cycle
        return if (inCycle < work) State(FocusPhase.WORK, minOf(work - inCycle, total), total, round)
        else State(FocusPhase.BREAK, minOf(cycle - inCycle, total), total, round)
    }

    fun isActive(s: FocusSession?, nowMs: Long) = state(s, nowMs).phase != FocusPhase.NONE

    /** True when [pkg] must be blocked right now because of the session. Essential apps and allowed apps never are. */
    fun blocks(s: FocusSession?, nowMs: Long, pkg: String, essential: Boolean): Boolean {
        if (essential || s == null || SelfGuard.isProtected(pkg)) return false
        return state(s, nowMs).phase == FocusPhase.WORK && pkg !in s.allowed
    }

    fun clampMinutes(m: Int) = m.coerceIn(1, MAX_MINUTES)
}
