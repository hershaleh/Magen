package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Staged release, recovery-path and desired-versus-actual checks. Failures must refuse, never claim success. */
class SafetyGateTest {
    private fun refusedReason(v: Verdict) = (v as Verdict.Refused).reason

    // ---- ReleaseGate -----------------------------------------------------------------------------

    @Test
    fun ownerMayBeGivenUpOnlyWhenEverythingIsVerifiedClear() {
        assertTrue(ReleaseGate.mayGiveUpOwner(emptyList(), true, emptyList()).ok)
    }

    @Test
    fun someRestrictionsRemovedAndSomeLeftRefuses() {
        val v = ReleaseGate.mayGiveUpOwner(listOf("no_safe_boot"), true, emptyList())
        assertFalse(v.ok)
        assertTrue(refusedReason(v).contains("no_safe_boot"))
    }

    @Test
    fun anUnreadableRestrictionStateRefuses() {
        assertFalse(ReleaseGate.mayGiveUpOwner(null, true, emptyList()).ok)
    }

    @Test
    fun anUnknownOrActiveUninstallBlockRefuses() {
        assertFalse(ReleaseGate.mayGiveUpOwner(emptyList(), null, emptyList()).ok)
        assertFalse(ReleaseGate.mayGiveUpOwner(emptyList(), false, emptyList()).ok)
    }

    @Test
    fun protectedPackageListsThatAreUnknownOrNotEmptyRefuse() {
        assertFalse(ReleaseGate.mayGiveUpOwner(emptyList(), true, null).ok)
        assertFalse(ReleaseGate.mayGiveUpOwner(emptyList(), true, listOf("app.magen.lock")).ok)
    }

    // ---- ProtectionGate ----------------------------------------------------------------------------

    @Test
    fun strongProtectionNeedsARecoveryPathWhenACodeIsSet() {
        assertFalse(ProtectionGate.mayEnableStrongProtection(true, credentialSetNeedsRecovery = true, hasRecoveryCode = false, hasPartnerPath = false).ok)
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, true, hasRecoveryCode = true, hasPartnerPath = false).ok)
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, true, hasRecoveryCode = false, hasPartnerPath = true).ok)
    }

    @Test
    fun noCodeMeansNothingCanBeLockedOutSoNoRecoveryIsNeeded() {
        assertTrue(ProtectionGate.mayEnableStrongProtection(true, credentialSetNeedsRecovery = false, hasRecoveryCode = false, hasPartnerPath = false).ok)
    }

    @Test
    fun protectionRefusesWhenTheReleasePathDoesNotWorkOrMagenIsNotExcluded() {
        assertFalse(ProtectionGate.mayEnableStrongProtection(ownerReleasable = false, credentialSetNeedsRecovery = false, hasRecoveryCode = true, hasPartnerPath = true).ok)
        assertFalse(ProtectionGate.mayEnableStrongProtection(true, false, true, true, selfExcluded = false).ok)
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
