package app.magen.lock.core

/**
 * Commitment mode: until a chosen moment the settings cannot be weakened. It can be extended but never shortened or
 * cancelled. Times are trusted milliseconds, so changing the device clock does not end it early.
 */
object Commitment {
    const val MAX_DAYS = 90

    fun isActive(untilMs: Long, nowMs: Long) = untilMs > nowMs

    /** The new end when asked to set [requestedMs]: never earlier than [currentMs], never later than the maximum. */
    fun next(currentMs: Long, requestedMs: Long, nowMs: Long): Long {
        val cap = nowMs + MAX_DAYS * 86_400_000L
        return maxOf(currentMs, requestedMs.coerceAtMost(cap))
    }

    fun remainingText(untilMs: Long, nowMs: Long): String {
        val m = ((untilMs - nowMs).coerceAtLeast(0) / 60_000L)
        val d = m / 1440
        val h = (m % 1440) / 60
        val mm = m % 60
        return when {
            d > 0 -> "$d ימים ו־$h שעות"
            h > 0 -> "$h שעות ו־$mm דקות"
            else -> "$mm דקות"
        }
    }
}
