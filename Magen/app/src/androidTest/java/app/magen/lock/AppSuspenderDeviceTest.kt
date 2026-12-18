package app.magen.lock

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.magen.lock.core.SafetyDiagnostics
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.Verdict
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a real Android (the CI emulator), where Magen is NOT Device Owner. It checks the honest "not available"
 * path against the real DevicePolicyManager and PackageManager. It never enables a restriction or suspends an app.
 * The Device Owner path needs a device that was provisioned for it and is listed as a manual test.
 */
@RunWith(AndroidJUnit4::class)
class AppSuspenderDeviceTest {
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun withoutDeviceOwnerSuspensionIsUnavailableAndSaysWhy() {
        assertFalse(Policy.isOwner(ctx))
        val cap = AppSuspender.capability(ctx)
        assertFalse(cap.available)
        assertNotNull(cap.reason)
        assertTrue(Policy.strongProtectionVerdict(ctx) is Verdict.Refused)
    }

    @Test
    fun resumingWhenNothingWasSuspendedReportsNothingRemaining() {
        assertEquals(emptyList<String>(), AppSuspender.resumeAll(ctx))
        assertEquals(emptyList<String>(), AppSuspender.remaining(ctx))
    }

    @Test
    fun aForcedSyncDoesNotCrashAndStampsItsTime() {
        AppSuspender.sync(ctx, accessibilityRunning = false, force = true)
        assertNotNull(AppSuspender.ageMs())
        assertTrue(AppSuspender.ageMs()!! < 60_000L)
    }

    @Test
    fun diagnosticsWithoutDeviceOwnerNeverShowSuccess() {
        Policy.apply()
        AppSuspender.sync(ctx, accessibilityRunning = false, force = true)
        val snap = Policy.diagnose(ctx)
        assertFalse(snap.isOwner)
        assertFalse(SafetyDiagnostics.allOk(SafetyDiagnostics.build(snap)))
    }

    @Test
    fun theBackgroundSyncRunsToCompletionOffTheMainThread() {
        val done = CountDownLatch(1)
        AppSuspender.requestSync(ctx) { done.countDown() }
        assertTrue(done.await(20, TimeUnit.SECONDS))
    }

    @Test
    fun theSyncReceiverIsDeclaredAndNotExported() {
        val info = ctx.packageManager.getReceiverInfo(ComponentName(ctx, SyncReceiver::class.java), 0)
        assertFalse(info.exported)
        assertTrue(info.isEnabled)
    }

    @Test
    fun theBootReceiverIsStillDeclared() {
        val info = ctx.packageManager.getReceiverInfo(ComponentName(ctx, BootReceiver::class.java), PackageManager.GET_RESOLVED_FILTER)
        assertTrue(info.isEnabled)
    }

    @Test
    fun essentialPackagesIncludeMagenTheKeeperAndALauncher() {
        val e = AppSuspender.essentialPackages(ctx)
        assertTrue(ctx.packageName in e)
        assertTrue(SelfGuard.KEEPER_PACKAGE in e)
        assertTrue("settings stay reachable", Catalog.SETTINGS.all { it in e })
        assertTrue(e.size > SelfGuard.protectedPackages().size)
    }
}
