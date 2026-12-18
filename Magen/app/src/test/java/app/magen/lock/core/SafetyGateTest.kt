package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Staged release, recovery-path and desired-versus-actual checks. Failures must refuse, never claim success. */
class SafetyGateTest {
    private fun refusedReason(v: Verdict) = (v as Verdict.Refused).reason

    private fun facts(
        remaining: List<String>? = emptyList(),
        combinedOnly: Boolean = false,
        uninstallCleared: Boolean? = true,
        control: List<String>? = emptyList(),
        suspended: List<String>? = emptyList(),
    ) = ReleaseFacts(remaining, combinedOnly, uninstallCleared, control, suspended)

    // ---- ReleaseGate -----------------------------------------------------------------------------

    @Test
    fun ownerMayBeGivenUpOnlyWhenEverythingIsVerifiedClear() {
        assertTrue(ReleaseGate.mayGiveUpOwner(facts()).ok)
    }

    @Test
    fun someRestrictionsRemovedAndSomeLeftRefusesAndNamesTheRemainingOnes() {
        val v = ReleaseGate.mayGiveUpOwner(facts(remaining = listOf("no_safe_boot", "no_factory_reset")))
        assertFalse(v.ok)
        assertTrue(refusedReason(v).contains("no_safe_boot"))
        assertTrue(refusedReason(v).contains("no_factory_reset"))
    }

    @Test
    fun anUnreadableRestrictionStateRefuses() {
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(remaining = null)).ok)
    }

    @Test
    fun api23WithAnUnreadableCombinedStateRefuses() {
        val v = ReleaseGate.mayGiveUpOwner(facts(remaining = null, combinedOnly = true))
        assertFalse(v.ok)
    }

    @Test
    fun api23WithAnyRestrictionStillActiveRefusesBecauseItCannotBeAttributedToMagen() {
        val v = ReleaseGate.mayGiveUpOwner(facts(remaining = listOf("no_config_wifi"), combinedOnly = true))
        assertFalse(v.ok)
        assertTrue("explains the Android 6 limit", refusedReason(v).contains("אנדרואיד 6"))
        assertTrue(refusedReason(v).contains("no_config_wifi"))
    }

    @Test
    fun api23WithAnEmptyCombinedReadingIsRealProofAndAllows() {
        assertTrue(ReleaseGate.mayGiveUpOwner(facts(remaining = emptyList(), combinedOnly = true)).ok)
    }

    @Test
    fun anUnknownOrActiveUninstallBlockRefuses() {
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(uninstallCleared = null)).ok)
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(uninstallCleared = false)).ok)
    }

    @Test
    fun protectedPackageListsThatAreUnknownOrNotEmptyRefuse() {
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(control = null)).ok)
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(control = listOf("app.magen.lock"))).ok)
    }

    @Test
    fun appsStillSuspendedOrUnreadableRefuseTheRelease() {
        val v = ReleaseGate.mayGiveUpOwner(facts(suspended = listOf("com.example.game")))
        assertFalse(v.ok)
        assertTrue(refusedReason(v).contains("com.example.game"))
        assertFalse(ReleaseGate.mayGiveUpOwner(facts(suspended = null)).ok)
    }

    // ---- ProtectionGate ----------------------------------------------------------------------------

    @Test
    fun strongProtectionNeedsARecoveryPathWhenACodeIsSet() {
        assertFalse(ProtectionGate.mayEnableStrongProtection(true, credentialSetNeedsRecovery = true, hasRecoveryCode = false, hasPartnerPath = false).ok)
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, true, hasRecoveryCode = true, hasPartnerPath = false).ok)
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, true, hasRecoveryCode = false, hasPartnerPath = true).ok)
    }

    @Test
    fun noCodeMeansNothingCanBeLockedOutSoNoRecoveryCodeIsNeeded() {
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, credentialSetNeedsRecovery = false, hasRecoveryCode = false, hasPartnerPath = false).ok)
    }

    @Test
    fun anUnavailableReleasePathRefusesStrongProtectionEvenWithEveryRecoveryOption() {
        assertFalse(ProtectionGate.mayEnableStrongProtection(ownerReleasable = false, credentialSetNeedsRecovery = false, hasRecoveryCode = true, hasPartnerPath = true).ok)
    }

    @Test
    fun anUndeterminedReleasePathIsNeverAssumedToWork() {
        val v = ProtectionGate.mayEnableStrongProtection(ownerReleasable = null, credentialSetNeedsRecovery = false, hasRecoveryCode = true, hasPartnerPath = true)
        assertFalse(v.ok)
    }

    @Test
    fun protectionRefusesWhenMagenIsNotExcludedFromItself() {
        assertFalse(ProtectionGate.mayEnableStrongProtection(true, false, true, true, selfExcluded = false).ok)
    }

    // ---- which restrictions need the check ---------------------------------------------------------

    @Test
    fun everyRestrictionThatCanHinderRecoveryOrAccessNeedsTheRecoveryCheck() {
        val strong = listOf(
            "no_safe_boot", "no_factory_reset", "no_debugging_features", "no_control_apps", "no_install_unknown_sources",
            "no_install_unknown_sources_globally", "no_config_credentials", "no_modify_accounts", "no_config_wifi",
            "no_config_mobile_networks", "no_config_vpn", "no_config_private_dns", "no_config_tethering", "no_add_user",
            "no_config_date_time",
        )
        strong.forEach { assertTrue("$it must require a recovery path", ProtectionGate.requiresRecoveryPath(it)) }
    }

    @Test
    fun anUnknownFutureRestrictionRequiresTheCheckByDefault() {
        assertTrue(ProtectionGate.requiresRecoveryPath("no_some_new_restriction"))
    }

    @Test
    fun onlyPurelyCosmeticRestrictionsSkipTheCheck() {
        assertFalse(ProtectionGate.requiresRecoveryPath("no_config_brightness"))
        assertFalse(ProtectionGate.requiresRecoveryPath("no_set_wallpaper"))
    }

    @Test
    fun withoutARecoveryPathEveryStrongRestrictionIsRefusedAndCosmeticOnesStillPass() {
        val refused = ProtectionGate.mayEnableStrongProtection(false, false, true, true)
        assertFalse(ProtectionGate.mayApply("no_safe_boot", refused).ok)
        assertFalse(ProtectionGate.mayApply("no_control_apps", refused).ok)
        assertFalse(ProtectionGate.mayApply("no_install_unknown_sources", refused).ok)
        assertTrue(ProtectionGate.mayApply("no_set_wallpaper", refused).ok)
    }

    // ---- EnforcementReport ---------------------------------------------------------------------------

    @Test
    fun desiredAndActualInSyncIsTheOnlySuccess() {
        val r = EnforcementReport(mapOf("a" to true, "b" to false), setOf("a"))
        assertTrue(r.inSync)
    }

    @Test
    fun aFailedEnforcementIsReportedAsMissing() {
        val r = EnforcementReport(mapOf("a" to true, "b" to true), setOf("a"))
        assertFalse(r.inSync)
        assertEquals(listOf("b"), r.missing)
    }

    @Test
    fun aLeftoverRestrictionIsReported() {
        val r = EnforcementReport(mapOf("a" to false), setOf("a"))
        assertFalse(r.inSync)
        assertEquals(listOf("a"), r.leftover)
    }

    @Test
    fun anUnreadableStateIsNeverSuccess() {
        val r = EnforcementReport(mapOf("a" to true), null)
        assertTrue(r.unknown)
        assertFalse(r.inSync)
    }
}
