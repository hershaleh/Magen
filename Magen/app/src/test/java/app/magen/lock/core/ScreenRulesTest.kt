package app.magen.lock.core

import app.magen.lock.core.Tree.snap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRulesTest {
    private fun kind(sig: Signature, s: ScreenSnapshot) = sig.evaluate(s).kind

    // ---- recognition ----------------------------------------------------------------------------

    @Test
    fun aScreenWithEveryAnchorAndTheRightActivityMatches() {
        assertEquals(MatchKind.MATCH, kind(Tree.reelsSignature, snap(Tree.reels())))
    }

    @Test
    fun anotherScreenOfTheSameAppDoesNotMatch() {
        assertEquals(MatchKind.NO_MATCH, kind(Tree.reelsSignature, snap(Tree.home(), activity = "com.example.social.MainActivity")))
    }

    @Test
    fun aChangedVisibleTextDoesNotBreakAnAnchorThatDoesNotUseText() {
        val nodes = Tree.reels().map { if (it.index == 2) Tree.node(2, 0, 1, it.viewId, it.className, text = "ריל", l = 0, t = 0, r = 300, b = 120) else it }
        assertEquals(MatchKind.MATCH, kind(Tree.reelsSignature, snap(nodes)))
    }

    @Test
    fun aChangedTextOnAnAnchorThatRequiresItIsDriftedNotMatchedAndNotGuessed() {
        val sig = Signature(listOf(Matcher(viewId = "com.example.social:id/reels_title", text = "Reels"), Matcher(viewId = "com.example.social:id/reels_pager")), null)
        val nodes = Tree.reels().map { if (it.index == 2) Tree.node(2, 0, 1, it.viewId, it.className, text = "Shorts", l = 0, t = 0, r = 300, b = 120) else it }
        assertEquals(MatchKind.DRIFTED, kind(sig, snap(nodes)))
    }

    @Test
    fun aChangedClassOnAnIdAnchorIsDrifted() {
        val sig = Signature(listOf(Matcher(viewId = "com.example.social:id/reels_pager", className = "androidx.viewpager.widget.ViewPager"), Matcher(viewId = "com.example.social:id/reels_title")), null)
        val nodes = Tree.reels().map { if (it.index == 1) Tree.node(1, 0, 1, it.viewId, "androidx.viewpager2.widget.ViewPager2", l = 0, t = 0, r = Tree.W, b = Tree.H) else it }
        assertEquals(MatchKind.DRIFTED, kind(sig, snap(nodes)))
    }

    @Test
    fun aMissingAnchorIsPartialNotAMatch() {
        val nodes = Tree.reels().filter { it.index != 2 }
        assertEquals(MatchKind.PARTIAL, kind(Tree.reelsSignature, snap(nodes)))
    }

    @Test
    fun anInvisibleNodeDoesNotCount() {
        val nodes = Tree.reels().map { if (it.index == 2) Tree.node(2, 0, 1, it.viewId, it.className, text = "Reels", visible = false) else it }
        assertEquals(MatchKind.PARTIAL, kind(Tree.reelsSignature, snap(nodes)))
    }

    @Test
    fun anUnknownOrDifferentActivityIsNeverAFullMatch() {
        assertEquals(MatchKind.PARTIAL, kind(Tree.reelsSignature, snap(Tree.reels(), activity = null)))
        assertEquals(MatchKind.PARTIAL, kind(Tree.reelsSignature, snap(Tree.reels(), activity = "com.example.social.Other")))
    }

    @Test
    fun theParentConstraintIsChecked() {
        val m = Matcher(viewId = "com.example.social:id/share_button", parentViewId = "com.example.social:id/reels_pager")
        val nodes = listOf(
            Tree.node(0, depth = 0), Tree.node(1, 0, 1, "com.example.social:id/reels_pager"),
            Tree.node(2, 1, 2, "com.example.social:id/share_button"), Tree.node(3, 0, 1, "com.example.social:id/share_button"),
        )
        assertTrue(m.matches(nodes[2], nodes))
        assertFalse(m.matches(nodes[3], nodes))
    }

    // ---- what is allowed to enforce ---------------------------------------------------------------

    @Test
    fun aSignatureWithoutAViewIdIsTooWeakToEnforce() {
        val sig = Signature(listOf(Matcher(text = "Reels"), Matcher(className = "android.widget.TextView")), "A")
        assertTrue(sig.problems().any { it.contains("view id") })
    }

    @Test
    fun aSingleAnchorWithoutAnActivityIsTooWeak() {
        val sig = Signature(listOf(Matcher(viewId = "a.b:id/x")), null)
        assertTrue(sig.problems().isNotEmpty())
        assertTrue(Signature(listOf(Matcher(viewId = "a.b:id/x")), "A").problems().isEmpty())
    }

    @Test
    fun aViewIdThatIsNotAResourceNameIsNotStrong() {
        assertFalse(Matcher(viewId = "x").strong)
        assertTrue(Matcher(viewId = "a.b:id/x").strong)
    }

    @Test
    fun aComponentRuleNeedsAStrongTarget() {
        val weak = ScreenRule("c", Tree.PKG, RuleKind.COMPONENT, "x", Tree.reelsSignature, Matcher(text = "Share"), Fallback.NONE, true, true)
        assertTrue(weak.problems().isNotEmpty())
        assertTrue(Tree.componentRule().problems().isEmpty())
    }

    @Test
    fun fallbacksMustMatchTheKindOfRule() {
        assertTrue(Tree.screenRule(fallback = Fallback.BACK).problems().isNotEmpty())
        assertTrue(Tree.componentRule(fallback = Fallback.HOME).problems().isNotEmpty())
        assertTrue(Tree.screenRule(fallback = Fallback.HOME).problems().isEmpty())
        assertTrue(Tree.componentRule(fallback = Fallback.BACK).problems().isEmpty())
    }

    // ---- freshness -----------------------------------------------------------------------------------

    @Test
    fun aSnapshotIsFreshOnlyWhileRecentAndForTheEventPackage() {
        assertTrue(snap(Tree.reels(), at = 1_000L).isFresh(1_500L))
        assertFalse("too old", snap(Tree.reels(), at = 1_000L).isFresh(5_000L))
        assertFalse("clock went backwards", snap(Tree.reels(), at = 2_000L).isFresh(1_000L))
        assertFalse("event for another app", snap(Tree.reels(), pkg = Tree.PKG, eventPkg = "com.other").isFresh(1_100L))
        assertFalse("no window root", snap(Tree.reels(), pkg = null, eventPkg = null).isFresh(1_100L))
        assertFalse("event long before the read", snap(Tree.reels(), at = 4_000L, eventAt = 1_000L).isFresh(4_100L))
    }

    // ---- SelfGuard ------------------------------------------------------------------------------------

    @Test
    fun rulesForMagenAndKeeperAreDroppedWhateverTheirShape() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val rules = listOf(
            Tree.screenRule(pkg = SelfGuard.DEFAULT_PACKAGE), Tree.screenRule(pkg = SelfGuard.KEEPER_PACKAGE),
            Tree.screenRule(pkg = " ${SelfGuard.DEFAULT_PACKAGE} "), Tree.screenRule(),
        )
        val kept = ScreenRuleSet.sanitize(rules.mapIndexed { i, r -> ScreenRule("id$i", r.pkg, r.kind, r.label, r.signature) })
        assertEquals(listOf(Tree.PKG), kept.map { it.pkg })
    }

    @Test
    fun duplicateAndBlankIdsAreDropped() {
        val a = Tree.screenRule()
        val blank = ScreenRule(" ", Tree.PKG, RuleKind.SCREEN, "x", Tree.reelsSignature)
        assertEquals(1, ScreenRuleSet.sanitize(listOf(a, a, blank)).size)
    }

    // ---- which class names count as the app's own screen ----------------------------------------------------

    @Test
    fun onlyTheAppsOwnScreensReplaceTheRememberedActivity() {
        assertTrue(ActivityNames.accepts("com.example.social.ReelsActivity", "com.example.social"))
        assertTrue(ActivityNames.accepts("com.example.social.ui.Reels", "com.example.social"))
        assertTrue(ActivityNames.accepts("org.other.lib.MainActivity", "com.example.social"))
        assertFalse(ActivityNames.accepts("android.app.AlertDialog", "com.example.social"))
        assertFalse(ActivityNames.accepts("androidx.appcompat.app.AlertDialog", "com.example.social"))
        assertFalse(ActivityNames.accepts("android.widget.PopupWindow\$PopupDecorView", "com.example.social"))
        assertFalse(ActivityNames.accepts("com.google.android.material.bottomsheet.BottomSheetDialog", "com.example.social"))
        assertFalse(ActivityNames.accepts(null, "com.example.social"))
        assertFalse(ActivityNames.accepts("", "com.example.social"))
    }

    @Test
    fun anEventOlderThanTheFreshnessLimitIsNotUsed() {
        // The read happens now, but the event that triggered it was delayed far longer than the limit.
        assertFalse(snap(Tree.reels(), at = 5_000L, eventAt = 2_000L).isFresh(5_100L))
        assertTrue(snap(Tree.reels(), at = 5_000L, eventAt = 4_500L).isFresh(5_100L))
    }
}
