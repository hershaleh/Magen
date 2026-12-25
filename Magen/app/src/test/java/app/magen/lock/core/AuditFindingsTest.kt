package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression tests for the ten findings of the Google AI Studio review (stage 9). */
class AuditFindingsTest {
    private fun file(rel: String): File {
        var d: File? = File("").absoluteFile
        while (d != null) {
            for (c in listOf(rel, "app/$rel", "Magen/$rel")) { val f = File(d, c); if (f.exists()) return f }
            d = d.parentFile
        }
        throw AssertionError("missing $rel")
    }
    private fun main(rel: String) = file("src/main/java/app/magen/lock/$rel").readText()
    private fun fn(src: String, header: String, until: String): String = src.substringAfter(header).substringBefore(until)

    // 1
    @Test fun blockScreenCannotBeDismissedWithBack() {
        val s = main("BlockActivity.kt")
        assertTrue(s.contains("onBackPressedDispatcher.addCallback"))
        assertTrue("same guard as the lock screen", main("LockActivity.kt").contains("onBackPressedDispatcher.addCallback"))
    }

    // 2
    @Test fun keeperLockoutUsesTheMonotonicClockAndTheSharedCredentialCheck() {
        val k = file("../keeper/src/main/java/app/magen/keeper/KeeperStore.kt").readText()
        assertTrue(k.contains("SystemClock.elapsedRealtime()")); assertTrue(k.contains("Deadline"))
        assertTrue(k.contains("Credential.matches"))
        assertFalse("no raw wall-clock comparison for the lockout", Regex("lockUntil\\W*[<>]").containsMatchIn(k))
        assertTrue(k.contains("IllegalArgumentException"))                       // damaged Base64 is a failed attempt, not a crash
        val gradle = file("../keeper/build.gradle.kts").readText()
        assertTrue(gradle.contains("Credential.kt") && gradle.contains("Deadline.kt"))
    }

    @Test fun credentialRejectsMissingOrDamagedData() {
        val h = { p: String, s: ByteArray -> p + s.size }
        assertFalse(Credential.matches("1234", null, "x", h)); assertFalse(Credential.matches("1234", ByteArray(0), "x", h))
        assertFalse(Credential.matches("1234", ByteArray(4), null, h)); assertFalse(Credential.matches("1234", ByteArray(4), "", h))
        assertTrue(Credential.matches("1234", ByteArray(4), "12344", h))
    }

    // 3
    @Test fun readbackOfAClearedRestrictionOnlyFailsWhereItIsAttributable() {
        assertTrue(ReleaseGate.clearReadbackFailed(stillActive = true, combinedOnly = false))
        assertFalse("API 23: may be another admin's", ReleaseGate.clearReadbackFailed(stillActive = true, combinedOnly = true))
        assertFalse(ReleaseGate.clearReadbackFailed(stillActive = false, combinedOnly = false))
        assertTrue(main("Policy.kt").contains("ReleaseGate.clearReadbackFailed"))
    }

    // 4
    @Test fun restoreAsksTheClocksNotAStaleFlag() {
        val restore = fn(main("Backups.kt"), "fun restore", "create(ctx, \"beforerestore\")")
        assertTrue(restore.contains("RuleRuntime.lockedNow()"))
        assertTrue(main("RuleRuntime.kt").contains("fun lockedNow"))
        assertTrue("a running commitment makes the rules read-only from startup", fn(main("ExtrasStore.kt"), "commitUntil = sp.getLong", "\n        partner").contains("RuleStore.readOnly = true"))
    }

    // 5
    @Test fun updatesAreFetchedAndVerifiedFailClosed() {
        val u = main("Updater.kt")
        assertTrue(u.contains("GET_SIGNING_CERTIFICATES")); assertTrue(u.contains("UpdateCheck.sameSigner"))
        assertFalse("no fail-open on empty signatures", u.contains("if (b.isEmpty()) return true") || u.contains("a.isEmpty() ||"))
        assertTrue("a failed download is deleted", fn(u, "fun download", "fun install").contains("delete()"))
        assertTrue(UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/releases/download/build-9/Magen.apk"))
        assertFalse(UpdateCheck.isTrustedApkUrl("https://github.com/someone/Magen/releases/download/build-9/Magen.apk"))
    }

    // 6
    @Test fun videoScanRecyclesNodesAndUsesTheSleepProofClock() {
        val g = main("GuardService.kt")
        val scan = fn(g, "private fun scanVideo", "private fun tickRules")
        assertTrue(scan.contains("releaseNode")); assertTrue(scan.contains("SystemClock.elapsedRealtime()"))
        assertFalse(scan.contains("uptimeMillis"))
        assertTrue(g.contains("elapsedRealtime() - videoSeenAt"))
        assertTrue("the scan stays bounded", scan.contains("700") && scan.contains("depth > 25"))
        assertTrue(g.contains("VIDEO_SCAN_MS = 600L"))
    }

    // 7 (superseded in stage 9.2): extra time lifts only the source it was approved for; see ExtraPolicyTest.
    @Test fun extraTimeIsScopedToTheApprovedSource() {
        val g = main("GuardService.kt")
        val whenBlock = fn(g, "val remaining = ExtrasStore.remainingSources", "private fun enforceExtra")
        assertTrue(whenBlock.contains("remaining.isNotEmpty() -> enforceBlock"))
        assertTrue("focus and place rules are no longer lifted by extra time", whenBlock.indexOf("remaining.isNotEmpty()") < whenBlock.indexOf("Focus.blocks"))
        assertFalse(g.contains("hasExtra"))
        assertTrue(main("AppSuspender.kt").contains("ExtrasStore.remainingSources"))
    }

    // 8
    @Test fun trustedNowDoesNotTouchStorageOnceItIsKnown() {
        var reads = 0
        assertEquals(500L, TrustedNow.pick(500L, { reads++; 400L }, 900L)); assertEquals(0, reads)
        assertEquals(400L, TrustedNow.pick(0L, { reads++; 400L }, 900L)); assertEquals(1, reads)
        assertEquals(900L, TrustedNow.pick(0L, { 0L }, 900L))
    }

    // 9 (superseded in stage 9.2): the child phone stores a PUBLIC key only, so there is no secret to hide on screen.
    @Test fun childPhoneStoresOnlyAPublicKeyAndCreatesNoSecret() {
        val e = main("ExtrasStore.kt")
        assertFalse("no code that can sign is created on this phone", e.contains("newPairingSecret") || e.contains("pairingCodeVisible"))
        assertTrue(e.contains("fun pairWithPublicKey") && e.contains("fun upgradeLegacy"))
        assertTrue("an existing pairing is not replaced during a commitment", fn(e, "fun pairWithPublicKey", "partnerKey = code").contains("commitmentActive()"))
        val ui = file("src/main/java/app/magen/lock/ui/ExtrasScreens.kt").readText()
        assertFalse("the old secret is never displayed", Regex("ExtrasStore\\.partnerSecret,\\s*Modifier").containsMatchIn(ui))
    }

    // 10
    @Test fun oneWorkflowUsingTheWrapper() {
        val root = file("../.github/workflows/build.yml").readText()
        assertTrue(root.contains("./gradlew :app:lintDebug"))
        assertFalse("the nested workflow never ran and is gone", File(file("../.github/workflows/build.yml").parentFile.parentFile.parentFile, "Magen/.github/workflows/build.yml").exists())
    }
}
