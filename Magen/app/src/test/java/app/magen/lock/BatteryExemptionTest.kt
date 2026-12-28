package app.magen.lock

import android.app.Application
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Issue #7: every "exclude Magen from battery optimisation" button opens the direct request, not the list of all apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatteryExemptionTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test fun theRequestNamesMagenAndIsNotTheGeneralList() {
        val i = BatteryExemption.requestIntent(app)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, i.action)
        assertEquals("package:${app.packageName}", i.dataString)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, BatteryExemption.listIntent().action)
    }

    @Test fun openStartsTheDirectRequest() {
        assertTrue(BatteryExemption.open(app))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, started.action)
        assertEquals("package:${app.packageName}", started.dataString)
    }
}
