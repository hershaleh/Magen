package app.magen.lock.core

import app.magen.lock.core.Tree.snap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRuleEngineTest {
    private val none = { _: String -> false }
    private fun engine(essential: (String) -> Boolean = none) = ScreenRuleEngine(essential)
    private fun ScreenRuleEngine.state(id: String) = statusOf(id)!!.state

    // ---- screen rules ------------------------------------------------------------------------------

    @Test
    fun aMatchingScreenIsSentBackAndOnlyThatScreen() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.screenRule()), snap(Tree.reels()), 1_000L)
        assertEquals(1, a.size)
        assertTrue(a[0] is ScreenAction.GoBack)
        assertEquals(EnfState.ENFORCED_UNCERTAIN, e.state("r1")) // the back is not yet proof
    }

    @Test
    fun anotherScreenOfTheSameAppIsLeftAlone() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.screenRule()), snap(Tree.home(), activity = "com.example.social.MainActivity"), 1_000L)
        assertTrue(a.isEmpty())
        assertEquals(EnfState.NOT_DETECTED, e.state("r1"))
    }

    @Test
    fun whenTheScreenIsGoneAfterTheBackItBecomesVerified() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        e.evaluate(r, snap(Tree.home(), activity = "A", at = 2_000L), 2_000L)
        assertEquals(EnfState.ENFORCED_VERIFIED, e.state("r1"))
    }

    @Test
    fun aHalfReadOldScreenRightAfterTheBackDoesNotLoseTheProof() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        // The closing transition: the same screen, read once without its activity name.
        e.evaluate(r, snap(Tree.reels(), activity = null, at = 1_100L), 1_100L)
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("r1"))
        e.evaluate(r, snap(Tree.home(), activity = "A", at = 1_500L), 1_500L)
        assertEquals(EnfState.ENFORCED_VERIFIED, e.state("r1"))
    }

    @Test
    fun aPartialReadLongAfterTheBackIsNotAboutTheBackAndNothingIsVerifiedFromIt() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        val late = 1_000L + ScreenRuleEngine.VERIFY_GRACE_MS + 1
        e.evaluate(r, snap(Tree.reels(), activity = null, at = late), late)
        e.evaluate(r, snap(Tree.home(), activity = "A", at = late + 400), late + 400)
        assertEquals(EnfState.NOT_DETECTED, e.state("r1"))
    }

    @Test
    fun leavingTheAppAfterTheBackIsNotProofThatTheBackWorked() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        e.evaluate(r, snap(Tree.reels()), 1_000L)
        e.onPackageLeft(Tree.PKG, r)
        assertEquals(EnfState.ENFORCED_UNCERTAIN, e.state("r1"))
    }

    @Test
    fun aScreenThatKeepsComingBackIsReportedFailedAfterThreeTriesAndNotFoughtForever() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        var backs = 0
        var t = 1_000L
        repeat(20) {
            backs += e.evaluate(r, snap(Tree.reels(), at = t), t).count { it is ScreenAction.GoBack }
            t += 500
        }
        assertEquals(ScreenRuleEngine.MAX_ATTEMPTS, backs)
        assertEquals(EnfState.FAILED, e.state("r1"))
    }

    @Test
    fun anEventStormDoesNotProduceABackForEveryEvent() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        var backs = 0
        for (t in 1_000L..1_300L step 20) backs += e.evaluate(r, snap(Tree.reels(), at = t), t).count { it is ScreenAction.GoBack }
        assertEquals(1, backs)
    }

    @Test
    fun aRuleThatKeepsFailingIsSwitchedOffBecauseItIsProbablyTooBroad() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        var t = 1_000L
        var disabled = false
        repeat(200) {
            if (e.evaluate(r, snap(Tree.reels(), at = t), t).any { it is ScreenAction.AutoDisable }) disabled = true
            t += 500
        }
        assertTrue(disabled)
        assertEquals(EnfState.NEEDS_REVALIDATION, e.state("r1"))
    }

    @Test
    fun theHomeFallbackIsUsedOnlyWhenTheRuleAskedForIt() {
        fun homes(fb: Fallback): Int {
            val e = engine(); val r = listOf(Tree.screenRule(fallback = fb)); var n = 0; var t = 1_000L
            repeat(12) { n += e.evaluate(r, snap(Tree.reels(), at = t), t).count { it is ScreenAction.GoHome }; t += 500 }
            return n
        }
        assertEquals(0, homes(Fallback.NONE))
        assertTrue(homes(Fallback.HOME) >= 1)
    }

    // ---- certainty -------------------------------------------------------------------------------------

    @Test
    fun aPartialMatchNeverActs() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.screenRule()), snap(Tree.reels().filter { it.index != 2 }), 1_000L)
        assertTrue(a.isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("r1"))
    }

    @Test
    fun aDriftedSignatureNeedsRevalidationAndNeverActs() {
        val sig = Signature(listOf(Matcher(viewId = "com.example.social:id/reels_title", text = "Reels"), Matcher(viewId = "com.example.social:id/reels_pager")), null)
        val rule = ScreenRule("r1", Tree.PKG, RuleKind.SCREEN, "x", sig, null, Fallback.NONE, true, true)
        val nodes = Tree.reels().map { if (it.index == 2) Tree.node(2, 0, 1, it.viewId, it.className, text = "Other") else it }
        val e = engine()
        assertTrue(e.evaluate(listOf(rule), snap(nodes), 1_000L).isEmpty())
        assertEquals(EnfState.NEEDS_REVALIDATION, e.state("r1"))
    }

    @Test
    fun aRuleWithAWeakSignatureNeverActsEvenIfItWouldMatch() {
        val weak = ScreenRule("r1", Tree.PKG, RuleKind.SCREEN, "x", Signature(listOf(Matcher(text = "Reels")), null), null, Fallback.NONE, true, true)
        val e = engine()
        assertTrue(e.evaluate(listOf(weak), snap(Tree.reels()), 1_000L).isEmpty())
        assertEquals(EnfState.NEEDS_REVALIDATION, e.state("r1"))
    }

    @Test
    fun anUnverifiedOrDisabledRuleNeverActs() {
        val e = engine()
        assertTrue(e.evaluate(listOf(Tree.screenRule(verified = false)), snap(Tree.reels()), 1_000L).isEmpty())
        assertEquals(EnfState.UNVERIFIED_RULE, e.state("r1"))
        assertTrue(e.evaluate(listOf(Tree.screenRule(enabled = false)), snap(Tree.reels()), 1_000L).isEmpty())
        assertEquals(EnfState.DISABLED, e.state("r1"))
    }

    // ---- stale events -------------------------------------------------------------------------------------

    @Test
    fun anOldSnapshotNeitherActsNorChangesTheState() {
        val e = engine()
        val r = listOf(Tree.screenRule())
        assertTrue(e.evaluate(r, snap(Tree.reels(), at = 1_000L), 9_000L).isEmpty())
        assertEquals(EnfState.NOT_DETECTED, e.state("r1"))
    }

    @Test
    fun anEventFromAnotherAppDoesNotActOnThisOne() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.screenRule()), snap(Tree.reels(), pkg = Tree.PKG, eventPkg = "com.other"), 1_000L)
        assertTrue(a.isEmpty())
    }

    @Test
    fun aSnapshotOfAnotherPackageNeverTouchesThisRule() {
        val e = engine()
        assertTrue(e.evaluate(listOf(Tree.screenRule()), snap(Tree.reels(), pkg = "com.other", eventPkg = "com.other"), 1_000L).isEmpty())
    }

    // ---- component rules ------------------------------------------------------------------------------------

    @Test
    fun aComponentIsCoveredAtItsBoundsAndTheRestOfTheScreenIsUntouched() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.componentRule()), snap(Tree.reels()), 1_000L)
        assertEquals(1, a.size)
        val c = a[0] as ScreenAction.Cover
        assertEquals(listOf(900, 1200, 1040, 1340), listOf(c.left, c.top, c.right, c.bottom))
        assertTrue(a.none { it is ScreenAction.GoBack || it is ScreenAction.GoHome })
    }

    @Test
    fun aCoveredComponentIsNeverReportedAsVerified() {
        val e = engine()
        e.evaluate(listOf(Tree.componentRule()), snap(Tree.reels()), 1_000L)
        assertEquals(EnfState.ENFORCED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun theSameBoundsAreNotCoveredAgainAndMovedBoundsAreFollowed() {
        val e = engine(); val r = listOf(Tree.componentRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        assertTrue(e.evaluate(r, snap(Tree.reels(), at = 1_100L), 1_100L).isEmpty())
        val moved = Tree.reels().map { if (it.index == 3) Tree.node(3, 0, 1, it.viewId, it.className, desc = "Share", clickable = true, l = 900, t = 900, r = 1040, b = 1040) else it }
        val a = e.evaluate(r, snap(moved, at = 1_200L), 1_200L)
        assertEquals(900, (a.single() as ScreenAction.Cover).top)
    }

    @Test
    fun theSameComponentOnAnotherScreenIsNotCovered() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.componentRule()), snap(Tree.home(), activity = "com.example.social.MainActivity"), 1_000L)
        assertTrue(a.isEmpty())
        // The home screen has the same share button id but not the other anchors: seen, never enforced.
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun theCoverIsRemovedWhenTheScreenChangesOrTheAppLeaves() {
        val e = engine(); val r = listOf(Tree.componentRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        val a = e.evaluate(r, snap(Tree.home(), activity = "A", at = 1_200L), 1_200L)
        assertTrue(a.any { it is ScreenAction.Uncover })
        e.evaluate(r, snap(Tree.reels(), at = 1_400L), 1_400L)
        assertTrue(e.onPackageLeft(Tree.PKG, r).any { it is ScreenAction.Uncover })
    }

    @Test
    fun aMissingComponentOnAMatchingScreenIsUncertainAndCoversNothing() {
        val e = engine()
        val a = e.evaluate(listOf(Tree.componentRule()), snap(Tree.reels(withShare = false)), 1_000L)
        assertTrue(a.isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun severalMatchingComponentsAreAmbiguousSoNothingIsCovered() {
        val dup = Tree.reels() + Tree.node(4, 0, 1, "com.example.social:id/share_button", "android.widget.ImageButton", desc = "Share", clickable = true, l = 100, t = 1200, r = 240, b = 1340)
        val e = engine()
        assertTrue(e.evaluate(listOf(Tree.componentRule()), snap(dup), 1_000L).isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun aHugeComponentIsSuspiciousAndNotCovered() {
        val huge = Tree.reels().map { if (it.index == 3) Tree.node(3, 0, 1, it.viewId, it.className, clickable = true, l = 0, t = 0, r = Tree.W, b = Tree.H) else it }
        val e = engine()
        assertTrue(e.evaluate(listOf(Tree.componentRule()), snap(huge), 1_000L).isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun aPartlyScrolledOutComponentIsStillCoveredOnItsVisiblePart() {
        val clipped = Tree.reels().map { if (it.index == 3) Tree.node(3, 0, 1, it.viewId, it.className, clickable = true, l = 900, t = 1900, r = 1040, b = 2100) else it }
        val c = engine().evaluate(listOf(Tree.componentRule()), snap(clipped), 1_000L).single() as ScreenAction.Cover
        assertEquals(listOf(900, 1900, 1040, Tree.H), listOf(c.left, c.top, c.right, c.bottom))
    }

    @Test
    fun aComponentEntirelyOutsideTheScreenIsNotCovered() {
        val gone = Tree.reels().map { if (it.index == 3) Tree.node(3, 0, 1, it.viewId, it.className, clickable = true, l = 1200, t = 1200, r = 1300, b = 1300) else it }
        val e = engine()
        assertTrue(e.evaluate(listOf(Tree.componentRule()), snap(gone), 1_000L).isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.state("c1"))
    }

    @Test
    fun theCoverNeverExceedsTheComponentOrTheConfiguredShareOfTheScreen() {
        val a = engine().evaluate(listOf(Tree.componentRule()), snap(Tree.reels()), 1_000L).single() as ScreenAction.Cover
        val area = (a.right - a.left).toLong() * (a.bottom - a.top)
        assertEquals(140L * 140L, area)
        assertTrue(area * 100 <= Tree.W.toLong() * Tree.H * ScreenRuleEngine.MAX_COVER_PERCENT)
    }

    @Test
    fun aFailedCoverIsRetriedAfterTheScreenWasLeftAndComesBack() {
        val e = engine(); val r = listOf(Tree.componentRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        e.onCoverResult("c1", false)
        e.evaluate(r, snap(Tree.home(), activity = "A", at = 1_200L), 1_200L)
        assertTrue(e.evaluate(r, snap(Tree.reels(), at = 1_400L), 1_400L).any { it is ScreenAction.Cover })
    }

    @Test
    fun aCoverThatCannotBePlacedIsFailedAndNeverWidensToTheApp() {
        val e = engine(); val r = listOf(Tree.componentRule())
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        e.onCoverResult("c1", false)
        val a = e.evaluate(r, snap(Tree.reels(), at = 1_100L), 1_100L)
        assertEquals(EnfState.FAILED, e.state("c1"))
        assertTrue(a.none { it is ScreenAction.GoBack || it is ScreenAction.GoHome })
    }

    @Test
    fun theBackFallbackForAFailedCoverRunsOnceAndOnlyWhenChosen() {
        val e = engine(); val r = listOf(Tree.componentRule(fallback = Fallback.BACK))
        e.evaluate(r, snap(Tree.reels(), at = 1_000L), 1_000L)
        e.onCoverResult("c1", false)
        var backs = 0
        var t = 1_100L
        repeat(5) { backs += e.evaluate(r, snap(Tree.reels(), at = t), t).count { it is ScreenAction.GoBack }; t += 500 }
        assertEquals(1, backs)
    }

    // ---- SelfGuard and essential apps -----------------------------------------------------------------------

    @Test
    fun magenKeeperAndEssentialAppsAreNeverEnforcedEvenWithAHandBuiltRule() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val e = engine { it == "com.android.settings" }
        val rules = listOf(
            Tree.screenRule(pkg = SelfGuard.DEFAULT_PACKAGE).let { ScreenRule("m", it.pkg, it.kind, it.label, it.signature, null, Fallback.NONE, true, true) },
            Tree.screenRule(pkg = SelfGuard.KEEPER_PACKAGE).let { ScreenRule("k", it.pkg, it.kind, it.label, it.signature, null, Fallback.NONE, true, true) },
            Tree.screenRule(pkg = "com.android.settings").let { ScreenRule("s", it.pkg, it.kind, it.label, it.signature, null, Fallback.NONE, true, true) },
        )
        for (pkg in listOf(SelfGuard.DEFAULT_PACKAGE, SelfGuard.KEEPER_PACKAGE, "com.android.settings")) {
            assertTrue(e.evaluate(rules, snap(Tree.reels(), pkg = pkg), 1_000L).isEmpty())
        }
        assertEquals(EnfState.EXCLUDED, e.state("m"))
        assertEquals(EnfState.EXCLUDED, e.state("k"))
        assertEquals(EnfState.EXCLUDED, e.state("s"))
    }

    @Test
    fun removingARuleRemovesItsCover() {
        val e = engine()
        e.evaluate(listOf(Tree.componentRule()), snap(Tree.reels()), 1_000L)
        assertTrue(e.retain(emptySet()).any { it is ScreenAction.Uncover })
        assertEquals(null, e.statusOf("c1"))
    }

    @Test
    fun disablingARuleRemovesItsCover() {
        val e = engine()
        e.evaluate(listOf(Tree.componentRule()), snap(Tree.reels(), at = 1_000L), 1_000L)
        assertTrue(e.evaluate(listOf(Tree.componentRule(enabled = false)), snap(Tree.reels(), at = 1_100L), 1_100L).any { it is ScreenAction.Uncover })
    }

    @Test
    fun everyRuleHasAStatusForTheDiagnostics() {
        val e = engine()
        e.evaluate(listOf(Tree.screenRule(), Tree.componentRule(enabled = false)), snap(Tree.home(), activity = "A"), 1_000L)
        assertNotNull(e.statusOf("r1")); assertNotNull(e.statusOf("c1"))
        assertFalse(e.statuses.isEmpty())
    }
}
