package app.magen.lock.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guard: every call that gives up or hands over Device Owner sits inside [ReleaseFlow.attempt]'s
 * final step, so no path can skip the clear-and-verify gate. The release paths themselves need a device to run.
 */
class ReleaseWiringTest {
    private fun policySource(): String {
        val candidates = listOf(
            "src/main/java/app/magen/lock/Policy.kt",
            "app/src/main/java/app/magen/lock/Policy.kt",
            "Magen/app/src/main/java/app/magen/lock/Policy.kt",
        )
        val f = candidates.map { File(it) }.firstOrNull { it.exists() }
            ?: throw AssertionError("Policy.kt not found from ${File(".").absolutePath}")
        return f.readText()
    }

    private fun allIndexes(text: String, needle: String): List<Int> {
        val out = ArrayList<Int>()
        var i = text.indexOf(needle)
        while (i >= 0) { out += i; i = text.indexOf(needle, i + 1) }
        return out
    }

    /** For each occurrence, the nearest earlier attempt( must come before a finalStep = that also precedes it. */
    private fun assertInsideFinalStep(src: String, needle: String, expected: Int) {
        val hits = allIndexes(src, needle)
        assertEquals("occurrences of $needle", expected, hits.size)
        for (h in hits) {
            val attempt = src.lastIndexOf("ReleaseFlow.attempt(", h)
            assertTrue("$needle must be inside ReleaseFlow.attempt", attempt >= 0)
            val finalStep = src.indexOf("finalStep", attempt)
            assertTrue("$needle must be in the finalStep of that attempt", finalStep in attempt until h)
        }
    }

    @Test
    fun everyPathUsesTheSameFlow() {
        val src = policySource()
        assertEquals("release, uninstall preparation, transfer and root removal", 4, allIndexes(src, "ReleaseFlow.attempt(").size)
    }

    @Test
    fun givingUpOwnershipHappensOnlyInsideTheFinalStep() {
        val src = policySource()
        assertInsideFinalStep(src, ".clearDeviceOwnerApp(", 2)
        assertInsideFinalStep(src, ".transferOwnership(", 1)
        assertInsideFinalStep(src, "mv ${'$'}file ${'$'}backup", 1)
    }

    @Test
    fun noPathStillUsesTheOldUncheckedFlow() {
        val src = policySource()
        assertEquals(0, allIndexes(src, "releaseVerdict(").size)
    }

    @Test
    fun theClearStepResumesSuspendedAppsAndTheFactsReadThemBack() {
        val src = policySource()
        assertTrue(src.contains("AppSuspender.resumeAll(ctx)"))
        assertTrue(src.contains("AppSuspender.remaining(ctx)"))
        val clear = src.indexOf("private fun clearOwnerRestrictions")
        assertTrue(src.indexOf("AppSuspender.resumeAll(ctx)") > clear)
    }

    @Test
    fun suspensionIsGatedByTheSameStrongProtectionVerdict() {
        val f = File(listOf("src/main/java/app/magen/lock/AppSuspender.kt", "app/src/main/java/app/magen/lock/AppSuspender.kt", "Magen/app/src/main/java/app/magen/lock/AppSuspender.kt").first { File(it).exists() })
        val t = f.readText()
        assertTrue(t.contains("Policy.strongProtectionVerdict(ctx)"))
        assertTrue(t.contains("Policy.isOwner(ctx)"))
        assertEquals("one place calls the real suspend API", 1, allIndexes(t, ".setPackagesSuspended(").size)
    }

    @Test
    fun noSuspensionCanStartWhileOwnershipIsBeingGivenUp() {
        val f = File(listOf("src/main/java/app/magen/lock/AppSuspender.kt", "app/src/main/java/app/magen/lock/AppSuspender.kt", "Magen/app/src/main/java/app/magen/lock/AppSuspender.kt").first { File(it).exists() })
        val t = f.readText()
        // Checked twice: when deciding, and again inside the call that reaches Android (a sync that began earlier).
        assertEquals(2, allIndexes(t, "ownerRemovalPending").size)
        assertTrue(t.contains("suspended && Policy.ownerRemovalPending"))
        val policy = policySource()
        assertTrue(policy.contains("@Volatile\n    var ownerRemovalPending"))
    }
}
