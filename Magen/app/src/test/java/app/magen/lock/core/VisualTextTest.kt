package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualTextTest {
    private fun find(phrase: String, vararg lines: Pair<String, Int>, min: Int = 75) =
        VisualText.find(VisualAnchor(phrase, min), Tree.read(*lines))

    // ---- text recognition rules -------------------------------------------------------------------------

    @Test fun aConfidentWholeWordInHebrewIsFound() = assertEquals(VisualFind.FOUND, find("ריקוד", "סרטוני ריקוד חדשים" to 90))
    @Test fun aConfidentWholeWordInEnglishIsFound() = assertEquals(VisualFind.FOUND, find("Dance", "New dance videos" to 88))
    @Test fun mixedHebrewAndEnglishLinesWork() = assertEquals(VisualFind.FOUND, find("שורטס", "Shorts שורטס tab" to 91))
    @Test fun caseAndSpacesDoNotMatter() = assertEquals(VisualFind.FOUND, find("new  DANCE", "  New dance videos " to 90))
    @Test fun nikudAndDirectionMarksAreIgnored() = assertEquals(VisualFind.FOUND, find("ריקוד", "\u200Fרִקּוּד\u200F ריקוד".replace("רִקּוּד", "ריקוד") to 90))
    @Test fun finalLettersDoNotBreakTheMatch() = assertEquals(VisualFind.FOUND, find("מהלך", "מהלכ חדש" to 90))
    @Test fun lowConfidenceIsOnlyUncertain() = assertEquals(VisualFind.UNCERTAIN, find("ריקוד", "ריקוד" to 60))
    @Test fun theThresholdIsInclusive() = assertEquals(VisualFind.FOUND, find("ריקוד", "ריקוד" to 75))
    @Test fun aPhraseInsideALongerWordIsOnlyUncertain() = assertEquals(VisualFind.UNCERTAIN, find("dance", "dancers" to 95))
    @Test fun oneWrongCharacterIsOnlyUncertain() = assertEquals(VisualFind.UNCERTAIN, find("shorts feed", "shorts fead" to 95))
    @Test fun aPartialPhraseIsNotFound() = assertEquals(VisualFind.UNCERTAIN, find("ריקודים", "ריקודי" to 95))
    @Test fun unrelatedTextIsAbsent() = assertEquals(VisualFind.ABSENT, find("ריקוד", "חדשות היום" to 95, "Settings" to 95))
    @Test fun anEmptyReadIsAbsent() = assertEquals(VisualFind.ABSENT, find("ריקוד"))
    @Test fun aShortPhraseNeverMatches() = assertEquals(VisualFind.UNCERTAIN, find("אב", "אב" to 99))

    @Test
    fun aGoodLineBeatsABadOneForTheSamePhrase() =
        assertEquals(VisualFind.FOUND, find("ריקוד", "ריקוד" to 40, "ריקוד" to 90))

    @Test
    fun normalizeKeepsLettersAndDigits() {
        assertEquals("שלומ 123", VisualText.normalize("  שלום\u200F   123 "))
        assertEquals("", VisualText.normalize(null))
    }

    @Test
    fun nearestDistanceIsAnApproximateSubstringSearch() {
        assertEquals(0, VisualText.nearestDistance("abc", "xxabcxx"))
        assertEquals(1, VisualText.nearestDistance("abcd", "xxabxdxx"))
        assertTrue(VisualText.nearestDistance("abcdef", "zzzzzz") >= 5)
    }

    // ---- anchors ------------------------------------------------------------------------------------------

    @Test
    fun anAnchorNeedsAnOrdinaryPhrase() {
        assertTrue(VisualAnchor("ריקוד").problems().isEmpty())
        assertTrue(VisualAnchor("אב").problems().isNotEmpty())
        assertTrue(VisualAnchor("שורה\nשנייה").problems().isNotEmpty())
        assertTrue(VisualAnchor("ריקוד", 20).problems().isNotEmpty())
    }

    // ---- freshness and screen match -------------------------------------------------------------------------

    private fun snapOf(read: VisualRead?, at: Long = 1_200L, gen: Long = 0, activity: String? = "com.example.social.ReelsActivity") =
        Tree.snap(Tree.reels(), at = at, generation = gen, visual = read, activity = activity)

    @Test
    fun aCurrentReadOfTheSameScreenIsUsable() = assertNull(VisualText.staleReason(Tree.read("ריקוד" to 90), snapOf(Tree.read("ריקוד" to 90))))

    @Test
    fun anOldReadIsStale() {
        val s = snapOf(null, at = 1_000L + VisualText.MAX_AGE_MS + 1)
        assertNotNull(VisualText.staleReason(Tree.read("ריקוד" to 90), s))
    }

    @Test
    fun aReadFromTheFutureIsStale() = assertNotNull(VisualText.staleReason(Tree.read(at = 5_000L), snapOf(null, at = 1_000L)))

    @Test
    fun aReadOfAnotherActivityIsStale() =
        assertNotNull(VisualText.staleReason(Tree.read(activity = "com.example.social.HomeActivity"), snapOf(null)))

    @Test
    fun aReadOfAnotherAppIsStale() = assertNotNull(VisualText.staleReason(Tree.read(pkg = "com.other"), snapOf(null)))

    @Test
    fun aScreenChangeSinceTheReadMakesItStale() = assertNotNull(VisualText.staleReason(Tree.read(generation = 3), snapOf(null, gen = 4)))

    @Test
    fun aRotationMakesTheReadStale() = assertNotNull(VisualText.staleReason(Tree.read(w = Tree.H, h = Tree.W), snapOf(null)))

    // ---- the combined outcome -------------------------------------------------------------------------------

    private fun outcome(read: VisualRead?, vararg anchors: VisualAnchor) =
        VisualText.evaluate(anchors.toList(), read, snapOf(read)).first

    @Test fun noReadMeansWaiting() = assertEquals(VisualOutcome.WAITING, outcome(null, VisualAnchor("ריקוד")))
    @Test fun aFailedReadIsUnavailable() = assertEquals(VisualOutcome.UNAVAILABLE, outcome(Tree.read(status = OcrStatus.FAILED), VisualAnchor("ריקוד")))
    @Test fun aBlankPictureIsUnavailable() = assertEquals(VisualOutcome.UNAVAILABLE, outcome(Tree.read(status = OcrStatus.BLANK_IMAGE), VisualAnchor("ריקוד")))
    @Test fun noPictureIsUnavailable() = assertEquals(VisualOutcome.UNAVAILABLE, outcome(Tree.read(status = OcrStatus.NO_IMAGE), VisualAnchor("ריקוד")))
    @Test fun aGoodReadWithTheTextIsFound() = assertEquals(VisualOutcome.FOUND, outcome(Tree.read("ריקוד" to 90), VisualAnchor("ריקוד")))
    @Test fun aGoodReadWithoutTheTextIsAbsent() = assertEquals(VisualOutcome.ABSENT, outcome(Tree.read("חדשות" to 90), VisualAnchor("ריקוד")))
    @Test fun aSmudgedReadIsUncertain() = assertEquals(VisualOutcome.UNCERTAIN, outcome(Tree.read("ריקוד" to 50), VisualAnchor("ריקוד")))

    @Test
    fun everyAnchorMustBeFound() {
        val read = Tree.read("ריקוד" to 90, "שורטס" to 90)
        assertEquals(VisualOutcome.FOUND, outcome(read, VisualAnchor("ריקוד"), VisualAnchor("שורטס")))
        assertEquals(VisualOutcome.ABSENT, outcome(read, VisualAnchor("ריקוד"), VisualAnchor("מוזיקה")))
    }

    @Test
    fun aBlankImageDetectionIsConservative() {
        assertTrue(VisualText.looksBlank(IntArray(500) { 0 }))
        assertTrue(VisualText.looksBlank(IntArray(500) { 128 }))
        assertTrue(VisualText.looksBlank(IntArray(0)))
        assertFalse(VisualText.looksBlank(IntArray(500) { if (it % 2 == 0) 20 else 230 }))
    }

    // ---- inside a signature and a rule ------------------------------------------------------------------------

    @Test
    fun ocrNeverMakesAWeakSignatureStrong() {
        val weak = Signature(listOf(Matcher(text = "Reels")), "com.example.social.ReelsActivity", listOf(VisualAnchor("ריקוד")))
        assertTrue(weak.problems().any { it.contains("view id") })
        val noActivity = Signature(Tree.reelsSignature.anchors, null, listOf(VisualAnchor("ריקוד")))
        assertTrue(noActivity.problems().any { it.contains("Activity") })
        assertTrue(Tree.visualRule().problems().isEmpty())
    }

    @Test
    fun theTextAloneNeverMatchesAScreenWhoseStructureDoesNot() {
        val r = Tree.visualRule()
        val read = Tree.read("ריקוד" to 99)
        val m = r.signature.evaluate(Tree.snap(Tree.home(), visual = read))
        assertEquals(MatchKind.NO_MATCH, m.kind)
        assertEquals(VisualOutcome.NOT_USED, m.visual)
    }

    @Test
    fun aComponentRuleCannotCarryAnOcrCondition() {
        val c = Tree.componentRule()
        val bad = ScreenRule(c.id, c.pkg, c.kind, c.label, Signature(c.signature.anchors, c.signature.activity, listOf(VisualAnchor("ריקוד"))), c.target, c.fallback, true, true)
        assertTrue(bad.problems().any { it.contains("OCR") })
    }

    @Test
    fun changingTheOcrTextAsksForConfirmationAgain() {
        assertFalse(Tree.screenRule().withVisual(listOf(VisualAnchor("ריקוד"))).verified)
    }

    // ---- codec -------------------------------------------------------------------------------------------------

    @Test
    fun ocrConditionsSurviveSaveAndLoad() {
        val r = Tree.visualRule("ריקוד; חדש, | ok", 80)
        val back = ScreenRuleCodec.decode(ScreenRuleCodec.encode(listOf(r)))!!.single()
        assertEquals("ריקוד; חדש, | ok", back.signature.visual.single().text)
        assertEquals(80, back.signature.visual.single().minConfidence)
        assertTrue(back.verified)
    }

    @Test
    fun anOlderRuleWithoutTheOcrFieldStillLoads() {
        val line = ScreenRuleCodec.encode(listOf(Tree.screenRule())).substringBeforeLast(";")
        val back = ScreenRuleCodec.decode(line)!!.single()
        assertTrue(back.signature.visual.isEmpty())
    }

    @Test
    fun aBrokenOcrFieldIsRejectedAsAWhole() {
        val line = ScreenRuleCodec.encode(listOf(Tree.visualRule())).substringBeforeLast(";") + ";ריקוד@abc"
        assertNull(ScreenRuleCodec.decode(line))
    }

    @Test
    fun importedOcrRulesAreNotTrusted() {
        val back = ScreenRuleCodec.decode(ScreenRuleCodec.encode(listOf(Tree.visualRule())), trusted = false)!!.single()
        assertFalse(back.verified)
    }
}
