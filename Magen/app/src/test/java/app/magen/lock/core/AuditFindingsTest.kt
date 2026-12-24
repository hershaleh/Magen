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

    // 7: extra time is a partner-approved exception to every block except Shabbat; the screen and the engine agree on that.
    @Test fun extraTimeNeverLiftsShabbatAndIsOfferedOnEveryOtherBlockScreen() {
        val g = main("GuardService.kt")
        val whenBlock = fn(g, "when {\n                    // Shabbat is never lifted", "Focus.blocks")
        assertTrue(whenBlock.indexOf("BlockSource.SHABBAT in d.sources") in 0 until whenBlock.indexOf("hasExtra(pkg)"))
        assertTrue(file("src/main/java/app/magen/lock/ui/Screens.kt").readText().contains("reason != R.string.blocked_shabbat"))
    }

    // 8
    @Test fun trustedNowDoesNotTouchStorageOnceItIsKnown() {
        var reads = 0
        assertEquals(500L, TrustedNow.pick(500L, { reads++; 400L }, 900L)); assertEquals(0, reads)
        assertEquals(400L, TrustedNow.pick(0L, { reads++; 400L }, 900L)); assertEquals(1, reads)
        assertEquals(900L, TrustedNow.pick(0L, { 0L }, 900L))
    }

    // 9: the code must not be readable on screen later (it would let the holder approve their own requests).
    @Test fun pairingCodeIsShownOnlyRightAfterItIsCreated() {
        val e = main("ExtrasStore.kt")
        assertTrue(e.contains("var pairingCodeVisible"))
        assertFalse("never restored from disk as visible", Regex("pairingCodeVisible\\s*=\\s*sp\\.").containsMatchIn(e))
        val ui = file("src/main/java/app/magen/lock/ui/ExtrasScreens.kt").readText()
        val shown = Regex("ExtrasStore\\.partnerSecret,\\s*Modifier").findAll(ui).toList()
        assertEquals(1, shown.size)
        assertTrue(ui.substring(0, shown[0].range.first).substringAfterLast("else if").startsWith(" (ExtrasStore.pairingCodeVisible)"))
        assertTrue("an existing pairing is not replaced during a commitment", fn(e, "fun newPairingSecret", "partnerSecret = Accountability").contains("commitmentActive()"))
    }

    // 10
    @Test fun oneWorkflowUsingTheWrapper() {
        val root = file("../.github/workflows/build.yml").readText()
        assertTrue(root.contains("./gradlew :app:lintDebug"))
        assertFalse("the nested workflow never ran and is gone", File(file("../.github/workflows/build.yml").parentFile.parentFile.parentFile, "Magen/.github/workflows/build.yml").exists())
    }
}
