package app.magen.lock

import android.content.Context
import app.magen.lock.core.AppRule
import app.magen.lock.core.QuotaDef
import app.magen.lock.core.QuotaPlan
import app.magen.lock.core.RuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Magen cannot get into any stored blocking list: not through the setter, not through saved or restored
 * preferences (a crash, a restart, an app update, an imported backup), not through the rule store.
 * Robolectric, not a real device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelfProtectStoreTest {
    private lateinit var ctx: Context
    private val self = "app.magen.lock"

    private fun prefs() = ctx.getSharedPreferences("magen", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        prefs().edit().clear().commit()
        ctx.getSharedPreferences("magen_rules", Context.MODE_PRIVATE).edit().clear().commit()
        app.magen.lock.core.SelfGuard.packageName = self
        Store.init(ctx)
        RuleStore.init(ctx)
    }

    @Test
    fun theSetterRefusesToLockMagen() {
        Store.setMode(self, LockMode.PIN)
        assertFalse(self in Store.locked)
        assertFalse(prefs().getStringSet("locked", emptySet())!!.any { it.startsWith("$self:") })
    }

    @Test
    fun theSetterRefusesTheKeeperToo() {
        Store.setMode("app.magen.keeper", LockMode.PIN)
        assertTrue(Store.locked.isEmpty())
    }

    @Test
    fun anOrdinaryAppCanStillBeLocked() {
        Store.setMode("com.example.game", LockMode.PIN)
        assertEquals(LockMode.PIN, Store.locked["com.example.game"])
    }

    @Test
    fun aSavedListThatContainsMagenIsRepairedAtStartAndOnDisk() {
        prefs().edit().putStringSet("locked", setOf("$self:PIN", "com.example.game:PIN")).commit()
        Store.init(ctx) // what a restart, a crash recovery or an app update does
        assertEquals(setOf("com.example.game"), Store.locked.keys)
        assertEquals(setOf("com.example.game:PIN"), prefs().getStringSet("locked", emptySet()))
    }

    @Test
    fun aRestoredBackupWithMagenInTheListIsRepairedWhenStoreReloads() {
        prefs().edit().putStringSet("locked", setOf("$self:MAIN")).commit()
        Store.init(ctx)
        assertTrue(Store.locked.isEmpty())
    }

    @Test
    fun theRuleStoreDropsAnyRuleThatTargetsMagen() {
        val ok = RuleStore.updateConfig {
            RuleConfig(apps = mapOf(self to AppRule(null, QuotaDef(QuotaPlan(0)), null), "com.example.game" to AppRule(null, QuotaDef(QuotaPlan(5)), null)))
        }
        assertTrue(ok)
        assertEquals(setOf("com.example.game"), RuleStore.config.apps.keys)
    }

    @Test
    fun restoringAConfigThroughTheRuleStoreIsSanitisedToo() {
        RuleStore.restoreConfig(RuleConfig(apps = mapOf(self to AppRule(null, QuotaDef(QuotaPlan(0)), null))))
        assertTrue(RuleStore.config.apps.isEmpty())
    }
}
