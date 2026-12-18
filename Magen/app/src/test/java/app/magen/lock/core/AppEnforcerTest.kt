package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppEnforcerTest {
    private val a = "com.example.a"
    private val b = "com.example.b"
    private val src = listOf(BlockSource.SCHEDULE)
    private val none = { _: String -> false }

    /** A device whose suspension state is a plain set; each failure mode can be switched on. */
    private class FakeApi : SuspendApi {
        val suspended = HashSet<String>()
        val foreign = HashSet<String>() // suspended by someone else
        val calls = ArrayList<Pair<List<String>, Boolean>>()
        var refuse: Set<String> = emptySet()
        var throwOnCall = false
        var lie = false // says success but does nothing
        var unreadable = false
        var onCall: (() -> Unit)? = null
        val uninstalled = HashSet<String>()

        override fun isInstalled(pkg: String): Boolean = pkg !in uninstalled

        override fun setSuspended(pkgs: List<String>, suspended: Boolean): List<String> {
            calls += pkgs to suspended
            onCall?.invoke()
            if (throwOnCall) throw SecurityException("not owner")
            val failed = pkgs.filter { it in refuse }
            if (!lie) pkgs.filter { it !in refuse }.forEach { if (suspended) this.suspended += it else this.suspended -= it }
            return failed
        }

        override fun isSuspended(pkg: String): Boolean? = if (unreadable) null else (pkg in suspended || pkg in foreign)
    }

    private class Saved {
        var set: Set<String> = emptySet()
        val history = ArrayList<Set<String>>()
        var fail = false
        fun persist(s: Set<String>): Boolean { if (fail) return false; set = s; history += s; return true }
    }

    private fun enforcer(api: FakeApi, saved: Saved = Saved(), initial: Set<String> = emptySet()) = AppEnforcer(api, initial, saved::persist)

    private fun status(r: SyncResult, pkg: String) = r.statuses.first { it.pkg == pkg }

    // ---- suspend and verify ----------------------------------------------------------------------

    @Test
    fun aSuspendedAndReadBackAppIsVerified() {
        val api = FakeApi(); val saved = Saved()
        val r = enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertEquals(Verification.VERIFIED, status(r, a).verification)
        assertEquals(Mechanism.DEVICE_OWNER_SUSPEND, status(r, a).mechanism)
        assertTrue(a in api.suspended)
        assertEquals(setOf(a), saved.set)
    }

    @Test
    fun aCallThatReportsSuccessButSuspendsNothingIsNotReportedAsBlocked() {
        val api = FakeApi().apply { lie = true }
        val saved = Saved()
        val r = enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        val s = status(r, a)
        assertEquals(Verification.FAILED, s.verification)
        assertEquals(Mechanism.ACCESSIBILITY, s.mechanism)
        assertTrue(saved.set.isEmpty()) // not suspended, so not Magen's to resume
    }

    @Test
    fun anAppAndroidRefusesFallsBackToAccessibilityAsFailedNotSuccess() {
        val api = FakeApi().apply { refuse = setOf(a) }
        val r = enforcer(api).sync(mapOf(a to src, b to src), none, SuspendCapability.ok(), true)
        assertEquals(Verification.FAILED, status(r, a).verification)
        assertEquals(Mechanism.ACCESSIBILITY, status(r, a).mechanism)
        assertEquals(Verification.VERIFIED, status(r, b).verification) // one failure does not spoil the others
    }

    @Test
    fun withoutAccessibilityAndAFailedSuspendThereIsNoMechanismAtAll() {
        val api = FakeApi().apply { refuse = setOf(a) }
        val s = status(enforcer(api).sync(mapOf(a to src), none, SuspendCapability.ok(), false), a)
        assertEquals(Mechanism.NONE, s.mechanism)
        assertEquals(Verification.FAILED, s.verification)
    }

    @Test
    fun theWholeCallFailingIsReportedAndNothingIsClaimed() {
        val api = FakeApi().apply { throwOnCall = true }
        val r = enforcer(api).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertNotNull(r.error)
        assertEquals(Verification.FAILED, status(r, a).verification)
    }

    @Test
    fun anUnreadableStateIsUnverifiedNotVerified() {
        val api = FakeApi()
        val e = enforcer(api)
        api.unreadable = true
        val r = e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertEquals(Verification.UNVERIFIED, status(r, a).verification)
        assertTrue("still remembered so it can be resumed", a in e.managedPackages)
    }

    @Test
    fun suspensionUnavailableMeansAccessibilityUnverifiedWithTheReason() {
        val api = FakeApi()
        val r = enforcer(api).sync(mapOf(a to src), none, SuspendCapability.unavailable("מגן אינה Device Owner"), true)
        val s = status(r, a)
        assertEquals(Mechanism.ACCESSIBILITY, s.mechanism)
        assertEquals(Verification.UNVERIFIED, s.verification)
        assertTrue(s.note!!.contains("Device Owner"))
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun neitherMechanismAvailableIsShownAsUnavailableNotSuccess() {
        val s = status(enforcer(FakeApi()).sync(mapOf(a to src), none, SuspendCapability.unavailable("x"), false), a)
        assertEquals(Mechanism.NONE, s.mechanism)
        assertNotEquals(Verification.VERIFIED, s.verification)
    }

    private fun assertNotEquals(x: Any, y: Any) = assertFalse(x == y)

    // ---- SelfGuard and essential --------------------------------------------------------------------

    @Test
    fun magenAndKeeperAreNeverPassedToAndroid() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val api = FakeApi()
        val r = enforcer(api).sync(
            mapOf(SelfGuard.DEFAULT_PACKAGE to src, SelfGuard.KEEPER_PACKAGE to src, " app.magen.lock " to src, a to src),
            none, SuspendCapability.ok(), true,
        )
        assertTrue(api.calls.flatMap { it.first }.none { SelfGuard.isProtectedLoose(it) })
        assertEquals(listOf(a), api.calls.single().first)
        assertFalse(r.statuses.filter { SelfGuard.isProtectedLoose(it.pkg) }.any { it.blockedByPolicy })
    }

    @Test
    fun aCorruptedSavedListNamingMagenNeverResumesOrTouchesIt() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val api = FakeApi()
        val e = enforcer(api, initial = setOf(SelfGuard.DEFAULT_PACKAGE, SelfGuard.KEEPER_PACKAGE))
        assertTrue(e.managedPackages.isEmpty())
        e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun essentialPackagesAreNeverSuspended() {
        val api = FakeApi()
        val r = enforcer(api).sync(mapOf(a to src, b to src), { it == b }, SuspendCapability.ok(), true)
        assertEquals(listOf(a), api.calls.single().first)
        assertFalse(status(r, b).blockedByPolicy)
    }

    // ---- rollback --------------------------------------------------------------------------------------

    @Test
    fun aRuleThatNoLongerBlocksResumesOnlyThatApp() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src, b to src), none, SuspendCapability.ok(), true)
        e.sync(mapOf(b to src), none, SuspendCapability.ok(), true)
        assertFalse(a in api.suspended)
        assertTrue(b in api.suspended)
        assertEquals(setOf(b), e.managedPackages)
    }

    @Test
    fun anAppSuspendedBySomeoneElseIsNeverResumedByMagen() {
        val api = FakeApi().apply { foreign += "com.other.suspended" }
        val e = enforcer(api)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertTrue("com.other.suspended" in api.foreign)
        assertTrue(api.calls.flatMap { it.first }.none { it == "com.other.suspended" })
    }

    @Test
    fun anAppAlreadySuspendedByAnotherPartyIsNotClaimed() {
        val api = FakeApi().apply { foreign += a }
        val saved = Saved()
        val r = enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertNotEquals(Verification.VERIFIED, status(r, a).verification)
        assertTrue(saved.set.isEmpty())
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun whenSuspensionBecomesUnavailableEverythingMagenSuspendedIsResumed() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src, b to src), none, SuspendCapability.ok(), true)
        val r = e.sync(mapOf(a to src, b to src), none, SuspendCapability.unavailable("אין מסלול שחרור"), true)
        assertTrue(api.suspended.isEmpty())
        assertTrue(e.managedPackages.isEmpty())
        assertEquals(Mechanism.ACCESSIBILITY, status(r, a).mechanism)
    }

    @Test
    fun aResumeThatFailsKeepsTheAppRememberedAndRetries() {
        val api = FakeApi(); val saved = Saved(); val e = enforcer(api, saved)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        api.refuse = setOf(a)
        val r = e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertEquals(setOf(a), r.resumeFailed)
        assertEquals(setOf(a), saved.set)
        api.refuse = emptySet()
        val r2 = e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertTrue(r2.resumeFailed.isEmpty())
        assertTrue(saved.set.isEmpty())
    }

    @Test
    fun aResumeThatThrowsKeepsEverythingRemembered() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        api.throwOnCall = true
        val r = e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertEquals(setOf(a), e.managedPackages)
        assertNotNull(r.error)
    }

    @Test
    fun aResumeThatSaysYesButLeavesTheAppSuspendedIsNotForgotten() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        api.lie = true
        val r = e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertEquals(setOf(a), r.resumeFailed)
        assertEquals(setOf(a), e.managedPackages)
    }

    @Test
    fun theManagedListIsSavedBeforeTheAppIsSuspended() {
        val api = FakeApi(); val saved = Saved()
        var savedAtCall: Set<String>? = null
        api.onCall = { savedAtCall = saved.set }
        enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertEquals(setOf(a), savedAtCall)
    }

    @Test
    fun ifTheListCannotBeSavedNothingIsSuspended() {
        val api = FakeApi(); val saved = Saved().apply { fail = true }
        val r = enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertTrue(api.calls.isEmpty())
        assertNotNull(r.error)
        assertEquals(Verification.FAILED, status(r, a).verification)
    }

    @Test
    fun aRestartRemembersWhatWasSuspendedSoRollbackStillWorks() {
        val api = FakeApi(); val saved = Saved()
        enforcer(api, saved).sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        val restarted = enforcer(api, saved, initial = saved.set)
        restarted.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertTrue(api.suspended.isEmpty())
    }

    @Test
    fun anAppSomeoneUnsuspendedBehindOurBackIsSuspendedAgain() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        api.suspended.clear()
        val r = e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertEquals(Verification.VERIFIED, status(r, a).verification)
        assertTrue(a in api.suspended)
    }

    // ---- a saved list that no longer matches the device ------------------------------------------------------

    @Test
    fun anAppSuspendedButNotOnTheListIsReportedAndNeverResumed() {
        val api = FakeApi().apply { suspended += a } // list lost, app still suspended
        val r = enforcer(api).sync(emptyMap(), none, SuspendCapability.ok(), true, known = listOf(a, b))
        assertEquals(setOf(a), r.unmanagedSuspended)
        assertTrue(api.calls.isEmpty())
        assertTrue(a in api.suspended)
    }

    @Test
    fun aListedAppThatAndroidDoesNotHaveSuspendedIsDroppedWithoutHarm() {
        val api = FakeApi(); val saved = Saved()
        val e = enforcer(api, saved, initial = setOf(a))
        val r = e.sync(emptyMap(), none, SuspendCapability.ok(), true)
        assertTrue(e.managedPackages.isEmpty())
        assertTrue(r.resumeFailed.isEmpty())
        assertTrue(saved.set.isEmpty())
    }

    @Test
    fun aListedAppThatIsReallySuspendedIsResumedWhenItsRuleEnds() {
        val api = FakeApi().apply { suspended += a }
        val e = enforcer(api, initial = setOf(a))
        e.sync(emptyMap(), none, SuspendCapability.ok(), true, known = listOf(a))
        assertFalse(a in api.suspended)
    }

    @Test
    fun protectedPackagesInTheKnownListAreNeverReportedOrTouched() {
        SelfGuard.packageName = SelfGuard.DEFAULT_PACKAGE
        val api = FakeApi().apply { suspended += SelfGuard.KEEPER_PACKAGE }
        val r = enforcer(api).sync(emptyMap(), none, SuspendCapability.ok(), true, known = listOf(SelfGuard.KEEPER_PACKAGE))
        assertTrue(r.unmanagedSuspended.isEmpty())
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun repeatedSyncsAreIdempotentAndCallAndroidOnlyWhenSomethingChanged() {
        val api = FakeApi(); val e = enforcer(api)
        repeat(5) { e.sync(mapOf(a to src), none, SuspendCapability.ok(), true) }
        assertEquals(1, api.calls.size)
        repeat(5) { e.sync(emptyMap(), none, SuspendCapability.ok(), true) }
        assertEquals(2, api.calls.size)
    }

    @Test
    fun aBlockThatEndsAndStartsAgainIsFollowedExactly() {
        val api = FakeApi(); val e = enforcer(api)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), false)
        assertTrue(a in api.suspended)
        e.sync(emptyMap(), none, SuspendCapability.ok(), false) // rule ended while the service was down
        assertFalse(a in api.suspended)
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), false)
        assertTrue(a in api.suspended)
    }

    @Test
    fun aRestartAfterAnInterruptedSuspendStillKnowsWhatToResume() {
        // The list was saved, the process died before Android was called or before the result was recorded.
        val api = FakeApi().apply { suspended += a }
        val saved = Saved().also { it.set = setOf(a, b) }
        val e = enforcer(api, saved, initial = saved.set)
        e.sync(emptyMap(), none, SuspendCapability.ok(), false)
        assertTrue(api.suspended.isEmpty())
        assertTrue(saved.set.isEmpty())
    }

    // ---- an app that was uninstalled while suspended ------------------------------------------------------------

    @Test
    fun anUninstalledSuspendedAppIsForgottenInsteadOfBlockingEveryLaterResume() {
        val api = FakeApi(); val saved = Saved(); val e = enforcer(api, saved)
        e.sync(mapOf(a to src, b to src), none, SuspendCapability.ok(), true)
        api.uninstalled += a; api.suspended -= a
        api.refuse = setOf(a) // Android would list the unknown package as failed
        val r = e.sync(mapOf(b to src), none, SuspendCapability.ok(), true)
        assertTrue(r.resumeFailed.isEmpty())
        assertEquals(setOf(b), e.managedPackages)
        assertEquals(setOf(b), saved.set)
        assertTrue(api.calls.none { it.first.contains(a) && !it.second })
    }

    @Test
    fun theLastUninstalledAppLeavesNothingToWatchOrToBlockARelease() {
        val api = FakeApi(); val e = enforcer(api, initial = setOf(a))
        api.uninstalled += a
        e.sync(emptyMap(), none, SuspendCapability.unavailable("שחרור"), false)
        assertTrue(e.managedPackages.isEmpty())
    }

    @Test
    fun aFailedInstalledLookupNeverDropsAnApp() {
        val api = object : SuspendApi {
            val inner = FakeApi()
            override fun setSuspended(pkgs: List<String>, suspended: Boolean) = inner.setSuspended(pkgs, suspended)
            override fun isSuspended(pkg: String) = inner.isSuspended(pkg)
            override fun isInstalled(pkg: String): Boolean = throw IllegalStateException("lookup failed")
        }
        val e = AppEnforcer(api, setOf(a)) { true }
        e.sync(mapOf(a to src), none, SuspendCapability.ok(), true)
        assertTrue(a in e.managedPackages)
    }
}
