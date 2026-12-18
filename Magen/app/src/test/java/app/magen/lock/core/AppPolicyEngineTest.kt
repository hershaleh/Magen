package app.magen.lock.core

import app.magen.lock.core.BlockSchedule.Window
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One policy engine: schedule, personal rule, group and quota agree between the foreground check and whole-device enforcement. */
class AppPolicyEngineTest {
    private val min = 60_000L
    private val hour = 3_600_000L
    private val off = 2 * hour
    private val day = CivilDate.toEpochDay(2026, 11, 3)
    private val noonUtc = day * CivilDate.MS_PER_DAY + 10 * hour // 12:00 local
    private val dow = CivilDate.dayOfWeek(day)
    private val a = "com.example.a"
    private val b = "com.example.b"
    private val none = { _: String -> false }

    private val allDay = BlockSchedule((0..6).map { Window(it, 0, 1440) })
    private val never = BlockSchedule(listOf(Window(dow, 3 * 60, 4 * 60)))

    private fun blocked(r: RuleRunner, pkgs: Collection<String>, essential: (String) -> Boolean = none) =
        AppPolicyEngine.blocked(r, pkgs, noonUtc, 0L, 1, off, essential)

    private fun use(r: RuleRunner, pkg: String, ms: Long) {
        var t = 0L
        while (t <= ms) { r.step(noonUtc + t, t, 1, off, pkg, false); t += 5_000 }
    }

    @Test
    fun aBlockingScheduleBlocksAndAnotherWindowDoesNot() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(schedule = allDay), b to AppRule(schedule = never))))
        val out = blocked(r, listOf(a, b))
        assertEquals(listOf(BlockSource.SCHEDULE), out[a])
        assertFalse(b in out)
    }

    @Test
    fun anAppWithoutARuleIsNotInTheResult() {
        assertTrue(blocked(RuleRunner(RuleConfig()), listOf(a)).isEmpty())
    }

    @Test
    fun overlappingSourcesAreAllReportedAndNoneHidesAnother() {
        val cfg = RuleConfig(
            apps = mapOf(a to AppRule(allDay, QuotaDef(QuotaPlan(1)), "g")),
            groups = mapOf("g" to GroupRule("G", QuotaDef(QuotaPlan(1)))),
        )
        val r = RuleRunner(cfg)
        use(r, a, 3 * min)
        val sources = blocked(r, listOf(a))[a]!!
        assertTrue(BlockSource.SCHEDULE in sources)
        assertTrue(BlockSource.PERSONAL_QUOTA in sources)
        assertTrue(BlockSource.GROUP_QUOTA in sources)
    }

    @Test
    fun aPersonalQuotaBlocksOnlyThatApp() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(quota = QuotaDef(QuotaPlan(1))), b to AppRule(quota = QuotaDef(QuotaPlan(60))))))
        use(r, a, 3 * min)
        val out = blocked(r, listOf(a, b))
        assertEquals(listOf(BlockSource.PERSONAL_QUOTA), out[a])
        assertFalse(b in out)
    }

    @Test
    fun aGroupQuotaBlocksEveryMemberEvenIfOnlyOneWasUsed() {
        val cfg = RuleConfig(
            apps = mapOf(a to AppRule(groupId = "g"), b to AppRule(groupId = "g")),
            groups = mapOf("g" to GroupRule("G", QuotaDef(QuotaPlan(1)))),
        )
        val r = RuleRunner(cfg)
        use(r, a, 3 * min)
        val out = blocked(r, listOf(a, b))
        assertEquals(listOf(BlockSource.GROUP_QUOTA), out[a])
        assertEquals(listOf(BlockSource.GROUP_QUOTA), out[b])
    }

    @Test
    fun whole_deviceDecisionMatchesTheForegroundDecision() {
        val cfg = RuleConfig(apps = mapOf(a to AppRule(allDay)))
        val r = RuleRunner(cfg)
        val fg = r.step(noonUtc, 0L, 1, off, a, false).decision
        val all = blocked(r, listOf(a))[a]
        assertEquals(fg.sources, all)
    }

    @Test
    fun askingForTheWholeDeviceNeverCountsUsage() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(quota = QuotaDef(QuotaPlan(60))))))
        repeat(50) { blocked(r, listOf(a)) }
        assertTrue(r.ledger.personalMs.isEmpty())
    }

    @Test
    fun removingTheRuleLiftsTheBlock() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(allDay))))
        assertTrue(a in blocked(r, listOf(a)))
        r.config = r.config.withApp(a, AppRule())
        assertFalse(a in blocked(r, listOf(a)))
    }

    @Test
    fun essentialAppsAreNeverBlocked() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(allDay))))
        assertTrue(blocked(r, listOf(a)) { it == a }.isEmpty())
    }

    @Test
    fun magenAndKeeperAreNeverBlockedEvenWhenAStoredRuleNamesThem() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        // Built directly, as an import or an older save might: the constructor does not filter.
        val cfg = RuleConfig(apps = mapOf(
            SelfGuard.DEFAULT_PACKAGE to AppRule(allDay),
            SelfGuard.KEEPER_PACKAGE to AppRule(allDay),
            " ${SelfGuard.DEFAULT_PACKAGE} " to AppRule(allDay),
            a to AppRule(allDay),
        ))
        val r = RuleRunner(cfg)
        val out = blocked(r, cfg.apps.keys)
        assertEquals(setOf(a), out.keys)
        assertTrue(r.decideFor(noonUtc, 0L, 1, off, SelfGuard.KEEPER_PACKAGE, false).sources.isEmpty())
    }

    @Test
    fun theDeviceWideScheduleBlocksAppsThatHaveARule() {
        val r = RuleRunner(RuleConfig(apps = mapOf(a to AppRule(quota = QuotaDef(QuotaPlan(600)))), deviceSchedule = allDay))
        assertEquals(listOf(BlockSource.SCHEDULE), blocked(r, listOf(a))[a])
    }
}
