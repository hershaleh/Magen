package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The safety screen must never show success for a failed, partial or unknown reading. */
class SafetyDiagnosticsTest {
    private fun snap(
        owner: Boolean = true,
        report: EnforcementReport? = EnforcementReport(mapOf("a" to true, "b" to false), setOf("a")),
        error: String? = null,
        withheld: List<String> = emptyList(),
        releasable: Boolean? = true,
        recovery: Verdict? = Verdict.Allowed,
        api: Int = 34,
        apps: List<AppBlockStatus> = emptyList(),
        appError: String? = null,
        suspendUnavailable: String? = null,
    ) = SafetySnapshot(owner, owner, report, error, withheld, releasable, recovery, hasPin = true, hasRecoveryCode = true, hasPartner = false, apiLevel = api, apps = apps, appError = appError, suspendUnavailable = suspendUnavailable)

    private fun item(items: List<DiagItem>, title: String) = items.first { it.title.startsWith(title) }

    @Test
    fun aFullySyncedVerifiedStateIsTheOnlyOk() {
        val items = SafetyDiagnostics.build(snap())
        assertTrue(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun notBeingDeviceOwnerIsNeverOk() {
        val items = SafetyDiagnostics.build(snap(owner = false, report = null, releasable = false, recovery = Verdict.Refused("x")))
        assertFalse(SafetyDiagnostics.allOk(items))
        assertEquals(DiagLevel.WARN, item(items, "Device Owner").level)
    }

    @Test
    fun aMissingRestrictionIsAProblemAndNamed() {
        val items = SafetyDiagnostics.build(snap(report = EnforcementReport(mapOf("a" to true, "b" to true), setOf("a"))))
        val e = item(items, "מצב רצוי")
        assertEquals(DiagLevel.BAD, e.level)
        assertTrue(e.detail.contains("לא הופעלו: b"))
        assertFalse(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun aLeftoverRestrictionIsAProblemAndNamed() {
        val items = SafetyDiagnostics.build(snap(report = EnforcementReport(mapOf("a" to false), setOf("a"))))
        val e = item(items, "מצב רצוי")
        assertEquals(DiagLevel.BAD, e.level)
        assertTrue(e.detail.contains("נשארו למרות שאינן רצויות: a"))
    }

    @Test
    fun anUnreadableStateIsUnknownNotOk() {
        val items = SafetyDiagnostics.build(snap(report = EnforcementReport(mapOf("a" to true), null)))
        assertEquals(DiagLevel.UNKNOWN, item(items, "מצב רצוי").level)
        assertFalse(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun noCheckYetIsUnknownNotOk() {
        val items = SafetyDiagnostics.build(snap(report = null))
        assertEquals(DiagLevel.UNKNOWN, item(items, "מצב רצוי").level)
    }

    @Test
    fun anEnforcementErrorWinsOverAnOldGoodReport() {
        val items = SafetyDiagnostics.build(snap(error = "IllegalStateException: Android did not apply restriction: no_safe_boot"))
        val e = item(items, "מצב רצוי")
        assertEquals(DiagLevel.BAD, e.level)
        assertTrue(e.detail.contains("no_safe_boot"))
    }

    @Test
    fun withheldRestrictionsAreShownAsAWarningWithTheirNames() {
        val items = SafetyDiagnostics.build(snap(withheld = listOf("no_safe_boot", "no_control_apps"), recovery = Verdict.Refused("אין מסלול")))
        val w = item(items, "הגבלות שלא הופעלו")
        assertEquals(DiagLevel.WARN, w.level)
        assertTrue(w.detail.contains("no_safe_boot"))
        assertFalse(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun aMissingRecoveryPathIsAProblem() {
        val items = SafetyDiagnostics.build(snap(recovery = Verdict.Refused("אין קוד שחזור")))
        assertEquals(DiagLevel.BAD, item(items, "מסלול שחרור").level)
    }

    @Test
    fun anUndeterminedReleaseCapabilityIsUnknown() {
        val items = SafetyDiagnostics.build(snap(releasable = null, recovery = Verdict.Refused("לא ניתן לאמת")))
        assertEquals(DiagLevel.UNKNOWN, item(items, "האם ניתן לשחרר").level)
    }

    @Test
    fun api23ExplainsItsLimitOnTheReleaseLine() {
        val items = SafetyDiagnostics.build(snap(api = 23))
        assertTrue(item(items, "האם ניתן לשחרר").detail.contains("אנדרואיד 6"))
    }

    @Test
    fun safeReleaseIsOkOnlyWithReleasableAndRecovery() {
        assertEquals(DiagLevel.OK, item(SafetyDiagnostics.build(snap()), "האם ניתן לשחרר").level)
        assertEquals(DiagLevel.WARN, item(SafetyDiagnostics.build(snap(recovery = Verdict.Refused("x"))), "האם ניתן לשחרר").level)
        assertEquals(DiagLevel.BAD, item(SafetyDiagnostics.build(snap(releasable = false)), "האם ניתן לשחרר").level)
    }

    @Test
    fun anEmptyListIsNeverOk() {
        assertFalse(SafetyDiagnostics.allOk(emptyList()))
    }

    private fun app(v: Verification, m: Mechanism, note: String? = null) =
        AppBlockStatus("com.example.game", listOf(BlockSource.SCHEDULE), m, v, note)

    @Test
    fun aVerifiedBlockedAppIsOkAndNamesTheMechanismAndReason() {
        val items = SafetyDiagnostics.build(snap(apps = listOf(app(Verification.VERIFIED, Mechanism.DEVICE_OWNER_SUSPEND))))
        val i = item(items, "חסימת אפליקציה")
        assertEquals(DiagLevel.OK, i.level)
        assertTrue(i.detail.contains("לוח זמנים"))
        assertTrue(i.detail.contains("Device Owner"))
        assertTrue(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun anUnverifiedBlockedAppIsNeverOk() {
        val items = SafetyDiagnostics.build(snap(apps = listOf(app(Verification.UNVERIFIED, Mechanism.ACCESSIBILITY, "ללא הוכחה")), suspendUnavailable = "מגן אינה Device Owner"))
        assertEquals(DiagLevel.UNKNOWN, item(items, "חסימת אפליקציה").level)
        assertTrue(items.any { it.title.startsWith("השעיית אפליקציות לא זמינה") })
        assertFalse(SafetyDiagnostics.allOk(items))
    }

    @Test
    fun aFailedBlockedAppIsAProblem() {
        val items = SafetyDiagnostics.build(snap(apps = listOf(app(Verification.FAILED, Mechanism.NONE))))
        assertEquals(DiagLevel.BAD, item(items, "חסימת אפליקציה").level)
    }

    @Test
    fun anAppEnforcementErrorIsAProblemEvenWithNothingBlocked() {
        val items = SafetyDiagnostics.build(snap(appError = "שחרור השעיה נכשל"))
        assertEquals(DiagLevel.BAD, item(items, "אכיפת אפליקציות").level)
        assertFalse(SafetyDiagnostics.allOk(items))
    }
}
