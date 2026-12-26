package app.magen.lock

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import app.magen.lock.core.BlockSource
import app.magen.lock.core.ExtraPolicy
import app.magen.lock.core.Focus

/**
 * Decides, from the live rules (never from anything a caller says), whether the child may ask a partner for extra time
 * for [pkg] and for which blocking source. One place for every entry point: the block screen, the notification, and
 * the list for apps that Device Owner suspended and that therefore cannot show a screen of their own.
 */
object ExtraEligibility {
    class Result(val active: List<BlockSource>, val remaining: List<BlockSource>, val otherBlockers: Boolean) {
        /** The one source a request would name, or null when no honest request is possible. */
        val source: BlockSource? get() = ExtraPolicy.requestSource(remaining, otherBlockers)
    }

    fun of(ctx: Context, pkg: String): Result {
        val app = ctx.applicationContext
        val essential = runCatching { AppSuspender.essentialPackages(app) }.getOrDefault(emptySet())
        val active = runCatching { RuleRuntime.blockedNow(app, listOf(pkg)) { it in essential }[pkg] }.getOrNull().orEmpty()
        val remaining = ExtrasStore.remainingSources(pkg, active)
        val now = ExtrasStore.now()
        // Focus and place rules are not lifted by an approval; while one of them blocks, a request would promise too much.
        val other = runCatching { Focus.blocks(ExtrasStore.focus, now, pkg, false) || ExtrasRuntime.activeRules(app).any { it.blocks(pkg, false) } }.getOrDefault(true)
        return Result(active, remaining, other)
    }

    @StringRes
    fun reasonRes(s: BlockSource): Int = when (s) {
        BlockSource.SHABBAT -> R.string.blocked_shabbat
        BlockSource.SCHEDULE -> R.string.blocked_schedule
        BlockSource.PERSONAL_QUOTA -> R.string.blocked_quota
        BlockSource.GROUP_QUOTA -> R.string.blocked_group_quota
        BlockSource.CUSTOM_RULE -> R.string.blocked_video
        else -> R.string.blocked_rule
    }

    /** The request screen for [pkg] (the same screen a foreground block shows), for an app that cannot show one itself. */
    fun requestIntent(ctx: Context, pkg: String, source: BlockSource): Intent =
        Intent(ctx, BlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(BlockActivity.EXTRA_REASON, reasonRes(source))
            .putExtra(BlockActivity.EXTRA_PACKAGE, pkg)
}
