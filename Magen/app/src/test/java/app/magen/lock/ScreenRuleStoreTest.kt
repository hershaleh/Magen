package app.magen.lock

import android.content.Context
import app.magen.lock.core.Fallback
import app.magen.lock.core.Matcher
import app.magen.lock.core.RuleKind
import app.magen.lock.core.ScreenRule
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** ScreenRuleStore against real (Robolectric) SharedPreferences. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenRuleStoreTest {
    private lateinit var ctx: Context

    private fun sig() = Signature(listOf(Matcher(viewId = "com.x:id/a"), Matcher(viewId = "com.x:id/b")), "com.x.Main")
    private fun rule(id: String = "r1", pkg: String = "com.x") = ScreenRule(id, pkg, RuleKind.SCREEN, "Reels", sig(), null, Fallback.NONE, true, true)

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("magen_screen_rules", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("magen_rules", Context.MODE_PRIVATE).edit().clear().commit()
        RuleStore.readOnly = false
        RuleStore.init(ctx)
        ScreenRuleStore.init(ctx)
    }

    @Test
    fun aSavedRuleSurvivesAReload() {
        assertTrue(ScreenRuleStore.add(rule()))
        ScreenRuleStore.init(ctx)
        assertEquals(listOf("r1"), ScreenRuleStore.rules.map { it.id })
        assertTrue(ScreenRuleStore.rules[0].verified)
    }

    @Test
    fun aRuleForMagenOrItsKeeperCannotBeStored() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        assertFalse(ScreenRuleStore.add(rule("m", SelfGuard.DEFAULT_PACKAGE)))
        assertFalse(ScreenRuleStore.add(rule("k", SelfGuard.KEEPER_PACKAGE)))
        assertTrue(ScreenRuleStore.rules.isEmpty())
    }

    @Test
    fun aWeakRuleIsRefused() {
        val weak = ScreenRule("w", "com.x", RuleKind.SCREEN, "x", Signature(listOf(Matcher(text = "Reels")), null), null, Fallback.NONE, true, true)
        assertFalse(ScreenRuleStore.add(weak))
    }

    @Test
    fun aDuplicateIdIsRefused() {
        assertTrue(ScreenRuleStore.add(rule()))
        assertFalse(ScreenRuleStore.add(rule()))
    }

    @Test
    fun changesAreRefusedWhileReadOnlyButTheEngineMayStillSwitchABrokenRuleOff() {
        assertTrue(ScreenRuleStore.add(rule()))
        RuleStore.readOnly = true
        assertFalse(ScreenRuleStore.add(rule("r2")))
        assertFalse(ScreenRuleStore.setEnabled("r1", false))
        assertFalse(ScreenRuleStore.remove("r1"))
        assertTrue(ScreenRuleStore.rules[0].enabled)
        assertTrue(ScreenRuleStore.setEnabled("r1", false, force = true))
        assertFalse(ScreenRuleStore.rules[0].enabled)
    }

    @Test
    fun damagedStoredTextIsKeptForDiagnosisAndTheStoreStartsEmpty() {
        ctx.getSharedPreferences("magen_screen_rules", Context.MODE_PRIVATE).edit().putString("rules", "garbage;;").commit()
        ScreenRuleStore.init(ctx)
        assertTrue(ScreenRuleStore.rules.isEmpty())
        assertEquals("garbage;;", ctx.getSharedPreferences("magen_screen_rules", Context.MODE_PRIVATE).getString("rules.unreadable", null))
    }

    @Test
    fun removingARuleRemovesItFromStorage() {
        ScreenRuleStore.add(rule())
        assertTrue(ScreenRuleStore.remove("r1"))
        ScreenRuleStore.init(ctx)
        assertTrue(ScreenRuleStore.rules.isEmpty())
    }
}
