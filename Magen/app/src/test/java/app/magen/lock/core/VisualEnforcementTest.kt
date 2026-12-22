package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** OCR inside the one rule engine: the engine acts only on a confident, fresh, same-screen read; doubt never blocks. */
class VisualEnforcementTest {
    private val rule = Tree.visualRule()
    private fun engine() = ScreenRuleEngine { false }
    private fun snapWith(read: VisualRead?, at: Long = 1_200L, gen: Long = 0) = Tree.snap(Tree.reels(), at = at, generation = gen, visual = read)

    private fun ScreenRuleEngine.run(read: VisualRead?, at: Long = 1_200L, gen: Long = 0) = evaluate(listOf(rule), snapWith(read, at, gen), at)

    @Test
    fun aConfidentFreshReadOfTheTextSendsTheAppBack() {
        val e = engine()
        assertTrue(e.run(Tree.read("סרטוני ריקוד" to 92)).single() is ScreenAction.GoBack)
        val st = e.statusOf("r1")!!
        assertEquals(EnfState.ENFORCED_UNCERTAIN, st.state) // executed, not yet proven
        assertEquals(VisualOutcome.FOUND, st.visual)
    }

    @Test
    fun withoutAnyReadNothingHappensAndTheRuleSaysItIsWaiting() {
        val e = engine()
        assertTrue(e.run(null).isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.statusOf("r1")!!.state)
        assertEquals(VisualOutcome.WAITING, e.statusOf("r1")!!.visual)
    }

    @Test
    fun aSmudgedReadNeverBlocks() {
        val e = engine()
        assertTrue(e.run(Tree.read("ריקוד" to 45)).isEmpty())
        assertEquals(VisualOutcome.UNCERTAIN, e.statusOf("r1")!!.visual)
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.statusOf("r1")!!.state)
    }

    @Test
    fun aFailedOcrNeverBlocks() {
        val e = engine()
        assertTrue(e.run(Tree.read(status = OcrStatus.FAILED)).isEmpty())
        assertEquals(VisualOutcome.UNAVAILABLE, e.statusOf("r1")!!.visual)
    }

    @Test
    fun aStaleReadNeverBlocks() {
        val e = engine()
        assertTrue(e.run(Tree.read("ריקוד" to 99, at = 1_000L), at = 1_000L + VisualText.MAX_AGE_MS + 100).isEmpty())
        assertEquals(VisualOutcome.STALE, e.statusOf("r1")!!.visual)
    }

    @Test
    fun aReadTakenBeforeTheScreenChangedNeverBlocks() {
        val e = engine()
        assertTrue(e.run(Tree.read("ריקוד" to 99, generation = 1), gen = 2).isEmpty())
        assertEquals(VisualOutcome.STALE, e.statusOf("r1")!!.visual)
    }

    @Test
    fun textThatIsNotThereIsNotDetectedAndNothingHappens() {
        val e = engine()
        assertTrue(e.run(Tree.read("חדשות" to 95)).isEmpty())
        assertEquals(EnfState.NOT_DETECTED, e.statusOf("r1")!!.state)
        assertEquals(VisualOutcome.ABSENT, e.statusOf("r1")!!.visual)
    }

    @Test
    fun theTextOnAScreenWithAnotherStructureDoesNothing() {
        val e = engine()
        val out = e.evaluate(listOf(rule), Tree.snap(Tree.home(), at = 1_200L, visual = Tree.read("ריקוד" to 99)), 1_200L)
        assertTrue(out.isEmpty())
        assertEquals(EnfState.NOT_DETECTED, e.statusOf("r1")!!.state)
    }

    @Test
    fun anUnconfirmedOrDisabledRuleIgnoresTheTextToo() {
        val unconfirmed = Tree.visualRule(verified = false)
        val e = engine()
        assertTrue(e.evaluate(listOf(unconfirmed), snapWith(Tree.read("ריקוד" to 99)), 1_200L).isEmpty())
        assertEquals(EnfState.UNVERIFIED_RULE, e.statusOf("r1")!!.state)
        val off = rule.copy(enabled = false)
        assertTrue(engine().evaluate(listOf(off), snapWith(Tree.read("ריקוד" to 99)), 1_200L).isEmpty())
    }

    @Test
    fun protectedAppsAreNeverBlockedByText() {
        val magen = Tree.visualRule().let { ScreenRule("m", "app.magen.lock", it.kind, it.label, it.signature, null, it.fallback, true, true) }
        val e = engine()
        val s = Tree.snap(Tree.reels(), pkg = "app.magen.lock", at = 1_200L, visual = Tree.read("ריקוד" to 99, pkg = "app.magen.lock"))
        assertTrue(e.evaluate(listOf(magen), s, 1_200L).isEmpty())
        assertEquals(EnfState.EXCLUDED, e.statusOf("m")!!.state)
    }

    @Test
    fun afterTheBackTheStateIsVerifiedOnlyWhenTheTextIsReadAsGone() {
        val e = engine()
        e.run(Tree.read("ריקוד" to 92))
        // The same screen comes back with a new, good read that no longer has the text.
        e.run(Tree.read("חדשות" to 92, at = 2_000L), at = 2_100L)
        val st = e.statusOf("r1")!!
        assertEquals(EnfState.ENFORCED_VERIFIED, st.state)
        assertEquals(VisualOutcome.ABSENT, st.visual)
    }

    @Test
    fun anUnreadableScreenAfterTheBackIsNotProof() {
        val e = engine()
        e.run(Tree.read("ריקוד" to 92))
        e.run(Tree.read(status = OcrStatus.BLANK_IMAGE, at = 2_000L), at = 2_100L)
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.statusOf("r1")!!.state)
    }

    @Test
    fun aTextThatKeepsComingBackIsStoppedLikeAnyScreenRule() {
        val e = engine()
        var backs = 0
        for (i in 0 until 8) {
            val at = 1_200L + i * 1_000L
            backs += e.evaluate(listOf(rule), snapWith(Tree.read("ריקוד" to 92, at = at - 200), at), at).count { it is ScreenAction.GoBack }
        }
        assertEquals(ScreenRuleEngine.MAX_ATTEMPTS, backs)
    }

    @Test
    fun theLastProofOfAnEnforcementIsKeptUntilTheScreenComesBack() {
        val e = engine()
        e.run(Tree.read("ריקוד" to 92))
        e.run(Tree.read("חדשות" to 92, at = 2_000L), at = 2_100L)
        e.evaluate(listOf(rule), Tree.snap(Tree.home(), at = 3_000L), 3_000L)
        assertEquals(EnfState.ENFORCED_VERIFIED, e.statusOf("r1")!!.state)
    }
}
