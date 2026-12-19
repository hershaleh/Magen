package app.magen.lock.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guard for the design rules of screen blocking: one accessibility service, and no dependence on Device
 * Owner or suspension. It reads the real files; behaviour on a device is covered by the emulator test.
 */
class ScreenWiringTest {
    private fun file(rel: String): File {
        val c = listOf("src/main/$rel", "app/src/main/$rel", "Magen/app/src/main/$rel").map { File(it) }
        return c.firstOrNull { it.exists() } ?: throw AssertionError("not found: $rel from ${File(".").absolutePath}")
    }

    @Test
    fun thereIsExactlyOneAccessibilityService() {
        val manifest = file("AndroidManifest.xml").readText()
        assertEquals(1, Regex("android.accessibilityservice.AccessibilityService").findAll(manifest).count())
        val kt = File(file("java/app/magen/lock/GuardService.kt").parentFile.path).walkTopDown().filter { it.extension == "kt" }
        val subclasses = kt.filter { Regex(":\\s*AccessibilityService\\(\\)").containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals(listOf("GuardService.kt"), subclasses)
    }

    @Test
    fun screenBlockingDoesNotTouchDeviceOwnerOrSuspension() {
        for (name in listOf("ScreenGuard.kt", "ScreenRuleStore.kt")) {
            val t = file("java/app/magen/lock/$name").readText()
            assertFalse("$name must not use Policy", t.contains("Policy."))
            assertFalse("$name must not suspend", t.contains("setPackagesSuspended") || t.contains("AppSuspender"))
            assertFalse("$name must not use DevicePolicyManager", t.contains("DevicePolicyManager"))
        }
    }

    @Test
    fun screenBlockingIsPausedWithTheRestOfBlocking() {
        val svc = file("java/app/magen/lock/GuardService.kt").readText()
        assertTrue(svc.contains("if (Store.blockingEnabled) runCatching { screenGuard.onEvent"))
        assertTrue(svc.contains("screenGuard.clear()"))
    }

    @Test
    fun noRuleActionBlocksAWholeApp() {
        val t = file("java/app/magen/lock/ScreenGuard.kt").readText()
        // The only global actions are back and home, and home only comes from an explicit fallback in the engine.
        assertEquals(setOf("GLOBAL_ACTION_BACK", "GLOBAL_ACTION_HOME"), Regex("GLOBAL_ACTION_[A-Z_]+").findAll(t).map { it.value }.toSet())
        assertFalse(t.contains("BlockActivity") || t.contains("LockActivity"))
    }
}
