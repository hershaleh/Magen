package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text in moving content (captions): only a consistent run of reads, on different frames, may ever act. */
class VideoSequenceTest {
    private val anchor = VisualAnchor("ריקוד", 75, VisualAnchor.VIDEO_CONFIRMATIONS)
    private val rule = Tree.visualRule(confirmations = VisualAnchor.VIDEO_CONFIRMATIONS)
    private val yes = "כתובית ריקוד חדש" to 90
    private val no = "חדשות היום" to 90

    private fun r(line: Pair<String, Int>, at: Long, fp: Long = at, gen: Long = 0, status: OcrStatus = OcrStatus.OK) =
        Tree.read(line, at = at, fingerprint = fp, generation = gen, status = status)

    /** A snapshot taken just after the newest read of [reads]. */
    private fun snap(reads: List<VisualRead>, gen: Long = 0, nowOffset: Long = 100) =
        Tree.snap(Tree.reels(), at = (reads.last().capturedAtMs + nowOffset), generation = gen, visual = reads.last(), history = reads)

    private fun outcome(reads: List<VisualRead>, gen: Long = 0, nowOffset: Long = 100) =
        VisualText.evaluate(listOf(anchor), reads.last(), snap(reads, gen, nowOffset)).first

    private fun engine() = ScreenRuleEngine { false }
    private fun ScreenRuleEngine.run(reads: List<VisualRead>) = evaluate(listOf(rule), snap(reads), reads.last().capturedAtMs + 100)

    @Test fun oneFrameIsNeverEnough() = assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000))))
    @Test fun twoFramesAreNotEnough() = assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000), r(yes, 3_500))))

    @Test
    fun threeConsistentReadsOnDifferentFramesAreFound() =
        assertEquals(VisualOutcome.FOUND, outcome(listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000))))

    @Test
    fun aFrozenPictureIsNotACorroboration() =
        assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000, fp = 7), r(yes, 3_500, fp = 7), r(yes, 6_000, fp = 7))))

    @Test
    fun twoDifferentFramesInTheRunAreEnough() =
        assertEquals(VisualOutcome.FOUND, outcome(listOf(r(yes, 1_000, fp = 7), r(yes, 3_500, fp = 7), r(yes, 6_000, fp = 8))))

    @Test
    fun aCaptionThatFlashedAndWentIsNotBlocked() {
        assertEquals(VisualOutcome.ABSENT, outcome(listOf(r(no, 1_000), r(no, 3_500), r(no, 6_000))))
        assertEquals(VisualOutcome.UNCERTAIN, outcome(listOf(r(yes, 1_000), r(no, 3_500), r(no, 6_000))))
    }

    @Test
    fun anAlternatingCaptionIsInconsistentAndNotBlocked() =
        assertEquals(VisualOutcome.UNCERTAIN, outcome(listOf(r(yes, 1_000), r(no, 3_500), r(yes, 6_000))))

    @Test
    fun oneSmudgedReadInTheRunMakesItUncertain() =
        assertEquals(VisualOutcome.UNCERTAIN, outcome(listOf(r(yes, 1_000), r("כתובית ריקוד" to 50, 3_500, 3_500), r(yes, 6_000))))

    @Test
    fun aFailedPassInTheRunBreaksIt() =
        assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000), r(yes, 3_500, status = OcrStatus.FAILED), r(yes, 6_000))))

    @Test
    fun theNewestReadMustStillBeFresh() {
        val reads = listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000))
        assertEquals(VisualOutcome.STALE, outcome(reads, nowOffset = VisualText.MAX_AGE_MS + 200))
    }

    @Test
    fun aRunStretchedOverTooLongIsNotARun() =
        assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000), r(yes, 9_000), r(yes, 14_000))))

    @Test
    fun aScreenChangeMidRunBreaksIt() =
        assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000, gen = 0), r(yes, 3_500, gen = 1), r(yes, 6_000, gen = 1)), gen = 1))

    @Test
    fun readsOfAnotherScreenAreNotUsed() {
        val other = Tree.read(yes, at = 3_500, fingerprint = 3, activity = "com.example.social.OtherActivity")
        assertEquals(VisualOutcome.CONFIRMING, outcome(listOf(r(yes, 1_000), other, r(yes, 6_000))))
    }

    @Test
    fun whenTheContentChangesAfterARunTheNewestReadWins() {
        val reads = listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000), r(no, 8_500))
        assertEquals(VisualOutcome.UNCERTAIN, outcome(reads)) // the last three disagree
        val more = reads + r(no, 11_000) + r(no, 13_500)
        assertEquals(VisualOutcome.ABSENT, outcome(more))
    }

    @Test
    fun ordinaryAndMovingConditionsCombine() {
        val reads = listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000))
        val s = snap(reads)
        val both = listOf(anchor, VisualAnchor("כתובית"))
        assertEquals(VisualOutcome.FOUND, VisualText.evaluate(both, reads.last(), s).first)
        assertEquals(VisualOutcome.ABSENT, VisualText.evaluate(both + VisualAnchor("מוזיקה"), reads.last(), s).first)
    }

    // ---- through the one engine -----------------------------------------------------------------------------------

    @Test
    fun aConsistentRunSendsTheAppBackThroughTheOrdinaryEngine() {
        val e = engine()
        val reads = listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000))
        assertTrue(e.run(reads.take(1)).isEmpty())
        assertEquals(VisualOutcome.CONFIRMING, e.statusOf("r1")!!.visual)
        assertTrue(e.run(reads.take(2)).isEmpty())
        assertTrue(e.run(reads).single() is ScreenAction.GoBack)
        assertEquals(VisualOutcome.FOUND, e.statusOf("r1")!!.visual)
        assertEquals(EnfState.ENFORCED_UNCERTAIN, e.statusOf("r1")!!.state)
    }

    @Test
    fun inconsistentOrOldReadsNeverAct() {
        val e = engine()
        assertTrue(e.run(listOf(r(yes, 1_000), r(no, 3_500), r(yes, 6_000))).isEmpty())
        assertEquals(EnfState.DETECTED_UNCERTAIN, e.statusOf("r1")!!.state)
        assertTrue(e.evaluate(listOf(rule), snap(listOf(r(yes, 1_000), r(yes, 3_500), r(yes, 6_000)), nowOffset = 9_000), 15_000).isEmpty())
    }

    // ---- rules and storage ------------------------------------------------------------------------------------------

    @Test
    fun confirmationsStayInTheAllowedRange() {
        assertTrue(VisualAnchor("ריקוד", 75, 3).problems().isEmpty())
        assertTrue(VisualAnchor("ריקוד", 75, 0).problems().isNotEmpty())
        assertTrue(VisualAnchor("ריקוד", 75, 9).problems().isNotEmpty())
        assertFalse(VisualAnchor("ריקוד").isSequence)
        assertTrue(anchor.isSequence)
    }

    @Test
    fun theRunLengthSurvivesSaveAndLoad() {
        val back = ScreenRuleCodec.decode(ScreenRuleCodec.encode(listOf(rule)))!!.single().signature.visual.single()
        assertEquals(3, back.confirmations)
        assertEquals(75, back.minConfidence)
        val odd = ScreenRuleCodec.decode(ScreenRuleCodec.encode(listOf(Tree.visualRule("a@80 b", 80, true, 2))))!!.single().signature.visual.single()
        assertEquals("a@80 b", odd.text); assertEquals(80, odd.minConfidence); assertEquals(2, odd.confirmations)
    }

    @Test
    fun aRuleSavedByTheOcrStageStillLoadsAsASingleRead() {
        val line = ScreenRuleCodec.encode(listOf(Tree.visualRule())).replace("@75@1", "@75")
        val a = ScreenRuleCodec.decode(line)!!.single().signature.visual.single()
        assertEquals(1, a.confirmations)
    }
}
