package app.magen.lock.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Magen (and its Keeper) must be impossible to block through any rule source or enforcement path. */
class SelfGuardTest {
    private val self = SelfGuard.DEFAULT_PACKAGE
    private val keeper = SelfGuard.KEEPER_PACKAGE
    private val other = "com.example.game"
    private val min = 60_000L
    private val hour = 3_600_000L
    private val off = 2 * hour
    private val day = CivilDate.toEpochDay(2026, 11, 3)
    private val noonUtc = day * CivilDate.MS_PER_DAY + 10 * hour

    @After
    fun restore() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
    }

    private val zeroQuota = QuotaDef(QuotaPlan(0))

    @Test
    fun protectedPackagesAreMagenAndKeeperAndNothingElse() {
        assertTrue(SelfGuard.isProtected(self))
        assertTrue(SelfGuard.isProtected(keeper))
        assertFalse(SelfGuard.isProtected(other))
        assertFalse(SelfGuard.isProtected(null))
        assertFalse(SelfGuard.isProtected(""))
    }

    @Test
    fun aBuildVariantWithASuffixProtectsTheMatchingKeeperToo() {
        SelfGuard.packageName = "app.magen.lock.debug"
        assertEquals("app.magen.keeper.debug", SelfGuard.keeperPackage())
        assertTrue(SelfGuard.isProtected("app.magen.keeper.debug"))
        assertTrue("the release Keeper name stays protected", SelfGuard.isProtected(keeper))
        assertTrue(SelfGuard.protectedPackages().containsAll(setOf("app.magen.lock.debug", "app.magen.keeper.debug", keeper)))
    }

    @Test
    fun blanksAroundThePackageDoNotHideIt() {
        assertTrue(SelfGuard.isProtectedLoose("  $self\n"))
        assertTrue(SelfGuard.refuses(" $keeper "))
    }

    @Test
    fun thePackageNameFollowsTheRunningApplication() {
        SelfGuard.packageName = "app.magen.lock.debug"
        assertTrue(SelfGuard.isProtected("app.magen.lock.debug"))
        assertFalse(SelfGuard.isProtected(self))
    }

    @Test
    fun filtersRemoveProtectedPackagesFromMapsSetsAndLists() {
        assertEquals(mapOf(other to 1), SelfGuard.withoutProtected(mapOf(self to 0, other to 1, keeper to 2)))
        assertEquals(setOf(other), SelfGuard.withoutProtected(setOf(self, other, " $keeper")))
        assertEquals(listOf(other), SelfGuard.withoutProtected(listOf(self, other)))
    }

    // ---- rule configuration: every way a rule can be written -----------------------------------------

    @Test
    fun withAppRefusesARuleForMagen() {
        val c = RuleConfig().withApp(self, AppRule(null, zeroQuota, null))
        assertTrue(c.apps.isEmpty())
        assertTrue(RuleConfig().withApp(keeper, AppRule(null, zeroQuota, null)).apps.isEmpty())
    }

    @Test
    fun groupMembershipForMagenIsRefused() {
        val c = RuleConfig(groups = mapOf("g" to GroupRule("G", zeroQuota))).withGroupMembership(self, "g")
        assertTrue(c.apps.isEmpty())
    }

    @Test
    fun anImportedConfigWithARuleForMagenIsCleanedBySanitized() {
        val imported = RuleConfig(apps = mapOf(self to AppRule(null, zeroQuota, null), other to AppRule(null, zeroQuota, null)))
        val clean = imported.sanitized()
        assertEquals(setOf(other), clean.apps.keys)
    }

    @Test
    fun policyForMagenIsAlwaysEssentialEvenIfTheCallerSaysOtherwise() {
        val c = RuleConfig(apps = mapOf(self to AppRule(null, zeroQuota, null)))
        val p = c.policyFor(self, essential = false, permanent = true, customRuleActive = true)
        assertTrue(p.essential)
        val d = BlockEngine.decide(p, EvalContext(0, 0, personalUsedMs = Long.MAX_VALUE / 2, shabbatActive = true))
        assertFalse("Shabbat, quota, permanent and custom rule together still cannot block Magen", d.blocked)
    }

    @Test
    fun theRunnerNeverBlocksOrCountsMagenEvenWithAStoredQuotaShabbatAndAFalseEssentialFlag() {
        val c = RuleConfig(
            apps = mapOf(self to AppRule(null, zeroQuota, null)),
            shabbat = ShabbatConfig(enabled = true, latitude = 31.7, longitude = 35.2),
        )
        val r = RuleRunner(c)
        var wall = noonUtc
        var elapsed = 0L
        repeat(20) {
            val s = r.step(wall, elapsed, 1, off, self, essential = false, customActive = true)
            assertFalse(s.decision.blocked)
            wall += 5_000
            elapsed += 5_000
        }
        assertEquals(0L, r.ledger.personalUsed(self))
    }

    @Test
    fun deviceWideSchedulesDoNotBlockMagen() {
        val dow = CivilDate.dayOfWeek(day)
        val c = RuleConfig(deviceSchedule = BlockSchedule(listOf(BlockSchedule.Window(dow, 0, 24 * 60 - 1))))
        val s = RuleRunner(c).step(noonUtc, 0, 1, off, self, essential = false)
        assertFalse(s.decision.blocked)
        val other = RuleRunner(c).step(noonUtc, 0, 1, off, other, essential = false)
        assertTrue("the same schedule still blocks an ordinary app", other.decision.blocked)
    }

    // ---- focus, places ------------------------------------------------------------------------------

    @Test
    fun focusNeverBlocksMagen() {
        val session = FocusSession(startMs = 0, endMs = 10 * hour, allowed = emptySet())
        assertFalse(Focus.blocks(session, 1 * hour, self, essential = false))
        assertFalse(Focus.blocks(session, 1 * hour, keeper, essential = false))
        assertTrue(Focus.blocks(session, 1 * hour, other, essential = false))
    }

    @Test
    fun placeRulesNeverBlockMagenInEitherMode() {
        val allExcept = PlaceRule("home", blockAllExceptAllowed = true, allowed = emptySet(), blocked = emptySet())
        val listed = PlaceRule("work", blockAllExceptAllowed = false, allowed = emptySet(), blocked = setOf(self))
        assertFalse(allExcept.blocks(self, false))
        assertFalse(listed.blocks(self, false))
        assertTrue(allExcept.blocks(other, false))
    }
}
