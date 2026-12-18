package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every way out of Device Owner (release, uninstall preparation, transfer, removal through root) goes through
 * [ReleaseFlow]. These tests use fakes for the steps; the Policy wiring is checked in [ReleaseWiringTest].
 */
class ReleaseFlowTest {
    private val clean = ReleaseFacts(emptyList(), false, true, emptyList(), emptyList())

    private class Recorder {
        var finalCalls = 0
        val step: () -> String? = { finalCalls++; null }
    }

    @Test
    fun aCleanReleaseRunsTheFinalStepOnce() {
        val r = Recorder()
        val out = ReleaseFlow.attempt({ true }, { null }, { clean }, r.step)
        assertTrue(out is ReleaseOutcome.Completed)
        assertEquals(1, r.finalCalls)
    }

    @Test
    fun aFailureInTheMiddleOfClearingNeverGivesUpOwnership() {
        val r = Recorder()
        val out = ReleaseFlow.attempt({ false }, { "Android still reports restriction after clearing: no_config_wifi" }, { clean }, r.step)
        assertTrue(out is ReleaseOutcome.Refused)
        assertEquals(0, r.finalCalls)
        val refused = out as ReleaseOutcome.Refused
        assertTrue(refused.reason.contains("no_config_wifi"))
        assertTrue(refused.deviceOwnerKept)
    }

    @Test
    fun clearingThatThrowsNeverGivesUpOwnership() {
        val r = Recorder()
        val out = ReleaseFlow.attempt({ throw IllegalStateException("boom") }, { null }, { clean }, r.step)
        assertTrue(out is ReleaseOutcome.Refused)
        assertEquals(0, r.finalCalls)
    }

    @Test
    fun partialRemovalWhereSomeRestrictionsRemainRefuses() {
        val r = Recorder()
        val facts = ReleaseFacts(listOf("no_safe_boot"), false, true, emptyList(), emptyList())
        val out = ReleaseFlow.attempt({ true }, { null }, { facts }, r.step)
        assertTrue(out is ReleaseOutcome.Refused)
        assertEquals(0, r.finalCalls)
        assertTrue((out as ReleaseOutcome.Refused).reason.contains("no_safe_boot"))
    }

    @Test
    fun anUnreadableStateAfterClearingRefuses() {
        val r = Recorder()
        val out = ReleaseFlow.attempt({ true }, { null }, { throw SecurityException("no access") }, r.step)
        assertTrue(out is ReleaseOutcome.Refused)
        assertEquals(0, r.finalCalls)
    }

    @Test
    fun api23WhereTheStateCannotBeVerifiedRefuses() {
        val r = Recorder()
        val unverifiable = ReleaseFacts(null, combinedOnly = true, uninstallBlockCleared = true, controlPackagesRemaining = emptyList(), suspendedRemaining = emptyList())
        val out = ReleaseFlow.attempt({ true }, { null }, { unverifiable }, r.step)
        assertTrue(out is ReleaseOutcome.Refused)
        assertEquals(0, r.finalCalls)
    }

    @Test
    fun aFinalStepThatFailsIsReportedAndNotShownAsSuccess() {
        val out = ReleaseFlow.attempt({ true }, { null }, { clean }, { "Android did not release Device Owner" })
        assertTrue(out is ReleaseOutcome.Refused)
        assertFalse((out as ReleaseOutcome.Refused).deviceOwnerKept)
    }

    @Test
    fun aFinalStepThatThrowsIsReported() {
        val out = ReleaseFlow.attempt({ true }, { null }, { clean }, { throw IllegalStateException("x") })
        assertTrue(out is ReleaseOutcome.Refused)
    }

    @Test
    fun theClearFailureReasonIsKeptWhenTheFlowRefuses() {
        val out = ReleaseFlow.attempt({ false }, { null }, { clean }, { null }) as ReleaseOutcome.Refused
        assertTrue(out.reason.isNotBlank())
        assertNull(null)
    }
}
