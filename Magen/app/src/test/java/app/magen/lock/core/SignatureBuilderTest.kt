package app.magen.lock.core

import app.magen.lock.core.Tree.snap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureBuilderTest {
    @Test
    fun aComponentWithAUniqueIdIsAUsableCandidateAndMakesARuleThatRecognisesItsOwnScreen() {
        val s = snap(Tree.reels())
        val c = SignatureBuilder.candidates(s).first { it.node.viewId!!.endsWith("share_button") }
        assertTrue(c.usable)
        val rule = SignatureBuilder.componentRule("n1", s, c, "Share")
        assertNotNull(rule)
        assertTrue(rule!!.problems().isEmpty())
        assertEquals(MatchKind.MATCH, rule.signature.evaluate(s).kind)
        assertFalse("never starts enforcing before the person confirms", rule.verified)
    }

    @Test
    fun theProposedComponentRuleDoesNotMatchTheOtherScreen() {
        val s = snap(Tree.reels())
        val rule = SignatureBuilder.componentRule("n1", s, SignatureBuilder.candidates(s).first { it.usable && it.node.viewId!!.endsWith("share_button") }, "Share")!!
        assertFalse(rule.signature.evaluate(snap(Tree.home(), activity = "com.example.social.MainActivity")).kind == MatchKind.MATCH)
    }

    @Test
    fun aComponentWithoutAViewIdIsReportedUnusableNotInvented() {
        val nodes = listOf(Tree.node(0, depth = 0, id = null), Tree.node(1, 0, 1, id = null, desc = "Like", clickable = true, l = 10, t = 10, r = 100, b = 100))
        val c = SignatureBuilder.candidates(snap(nodes)).single { it.node.index == 1 }
        assertFalse(c.usable)
        assertTrue(c.problems.single().contains("view id"))
    }

    @Test
    fun anIdThatAppearsManyTimesIsDisambiguatedByLabelOrRefused() {
        val items = listOf(
            Tree.node(0, depth = 0), Tree.node(1, 0, 1, "a.b:id/item", text = "One", clickable = true, l = 0, t = 0, r = 100, b = 50),
            Tree.node(2, 0, 1, "a.b:id/item", text = "Two", clickable = true, l = 0, t = 60, r = 100, b = 110),
        )
        val cs = SignatureBuilder.candidates(snap(items)).filter { it.node.viewId == "a.b:id/item" }
        assertTrue(cs.all { it.usable })
        assertEquals(setOf("One", "Two"), cs.map { it.target!!.text }.toSet())
        val twins = listOf(Tree.node(0, depth = 0), Tree.node(1, 0, 1, "a.b:id/item", clickable = true, l = 0, t = 0, r = 100, b = 50), Tree.node(2, 0, 1, "a.b:id/item", clickable = true, l = 0, t = 60, r = 100, b = 110))
        assertTrue(SignatureBuilder.candidates(snap(twins)).filter { it.node.viewId == "a.b:id/item" }.none { it.usable })
    }

    @Test
    fun aScreenRuleIsProposedFromUniqueIdsAndRecognisesItsScreen() {
        val s = snap(Tree.reels())
        val rule = SignatureBuilder.screenRule("s1", s, "Reels")
        assertNotNull(rule)
        assertEquals(RuleKind.SCREEN, rule!!.kind)
        assertEquals(MatchKind.MATCH, rule.signature.evaluate(s).kind)
    }

    @Test
    fun anAppThatExposesNoIdsYieldsNoScreenRule() {
        val nodes = listOf(Tree.node(0, depth = 0), Tree.node(1, 0, 1, text = "Hello", clickable = true))
        assertNull(SignatureBuilder.screenRule("s1", snap(nodes), "x"))
        assertTrue(SignatureBuilder.candidates(snap(nodes)).none { it.usable })
    }

    @Test
    fun noRuleIsProposedForAnUnknownWindow() {
        assertNull(SignatureBuilder.screenRule("s1", snap(Tree.reels(), pkg = null, eventPkg = null), "x"))
    }
}
