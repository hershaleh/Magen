package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRuleCodecTest {
    private val rules = listOf(
        Tree.screenRule(fallback = Fallback.HOME),
        ScreenRule(
            "c;1,2", Tree.PKG, RuleKind.COMPONENT, "שיתוף; ו-Q&A | = :", Signature(listOf(Tree.shareTarget.let { Matcher(it.viewId, it.className, "a,b", "d=e", true, "p:id/x") }, Matcher(viewId = "a.b:id/y")), "Act"),
            Matcher(viewId = "a.b:id/t"), Fallback.BACK, enabled = false, verified = true,
        ),
    )

    @Test
    fun rulesSurviveEncodingIncludingAwkwardCharacters() {
        val back = ScreenRuleCodec.decode(ScreenRuleCodec.encode(rules))!!
        assertEquals(2, back.size)
        assertEquals("c;1,2", back[1].id)
        assertEquals("שיתוף; ו-Q&A | = :", back[1].label)
        assertEquals("a,b", back[1].signature.anchors[0].text)
        assertEquals("d=e", back[1].signature.anchors[0].desc)
        assertEquals(true, back[1].signature.anchors[0].clickable)
        assertEquals(Fallback.BACK, back[1].fallback)
        assertFalse(back[1].enabled)
        assertTrue(back[1].verified)
        assertEquals(ScreenRuleCodec.encode(rules), ScreenRuleCodec.encode(back))
    }

    @Test
    fun anImportIsNeverVerifiedSoItCannotEnforceUnreviewed() {
        val back = ScreenRuleCodec.decode(ScreenRuleCodec.encode(rules), trusted = false)!!
        assertTrue(back.none { it.verified })
    }

    @Test
    fun damagedTextGivesNullNotAGuess() {
        assertNull(ScreenRuleCodec.decode("a;b;c"))
        assertNull(ScreenRuleCodec.decode("r;p;NOPE;l;NONE;1;1;;;v=x"))
        assertNull(ScreenRuleCodec.decode("r;p;SCREEN;l;NONE;1;1;;;zz=x"))
    }

    @Test
    fun emptyTextIsNoRules() {
        assertEquals(emptyList<ScreenRule>(), ScreenRuleCodec.decode(""))
    }

    @Test
    fun storedRulesForMagenOrKeeperAreDroppedOnLoad() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val bad = ScreenRule("x", SelfGuard.KEEPER_PACKAGE, RuleKind.SCREEN, "k", Tree.reelsSignature, null, Fallback.NONE, true, true)
        val text = ScreenRuleCodec.encode(listOf(bad, Tree.screenRule()))
        assertEquals(listOf("r1"), ScreenRuleCodec.decode(text)!!.map { it.id })
        assertNotNull(text)
    }
}
