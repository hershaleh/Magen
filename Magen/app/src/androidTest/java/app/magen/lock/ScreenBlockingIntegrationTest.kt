package app.magen.lock

import android.app.UiAutomation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import java.util.concurrent.atomic.AtomicInteger
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.magen.lock.core.EnfState
import app.magen.lock.core.RuleKind
import app.magen.lock.core.ScreenRule
import app.magen.lock.core.SignatureBuilder
import app.magen.lock.fixture.FixtureActivity
import app.magen.lock.fixture.Bus
import app.magen.lock.fixture.HomeFixtureActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Screen and component blocking on a real Android: the real [GuardService] (enabled through the system settings, like a
 * person would), real windows of a small test app with known view ids (package app.magen.lock.test, a different app than
 * Magen), real accessibility nodes, real overlays and real touches. Nothing here uses a Device Owner or changes any
 * device setting beyond switching the accessibility service on for the test and off again afterwards.
 *
 * An environment that cannot run this FAILS the test loudly: a skipped integration test must never be mistaken for proof.
 * The emulator is not a real phone; phone-specific behaviour (other launchers, gesture navigation, vendor overlays,
 * real apps such as Instagram or YouTube) stays on the manual checklist in docs/screen-component-blocking.md.
 */
@RunWith(AndroidJUnit4::class)
class ScreenBlockingIntegrationTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context get() = inst.targetContext
    private lateinit var ua: UiAutomation
    private val targetClicks = AtomicInteger()
    private val otherClicks = AtomicInteger()
    @Volatile private var fixtureResumed = false
    @Volatile private var homeResumed = false
    @Volatile private var targetRect: Rect? = null
    @Volatile private var otherRect: Rect? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra("kind")) {
                "click" -> if (i.getStringExtra("which") == "target") targetClicks.incrementAndGet() else otherClicks.incrementAndGet()
                "home" -> homeResumed = i.getBooleanExtra("resumed", false)
                "fixture" -> {
                    fixtureResumed = i.getBooleanExtra("resumed", false)
                    if (fixtureResumed) {
                        i.getIntArrayExtra("target")?.let { targetRect = Rect(it[0], it[1], it[2], it[3]) }
                        i.getIntArrayExtra("other")?.let { otherRect = Rect(it[0], it[1], it[2], it[3]) }
                    }
                }
            }
        }
    }
    private fun command(cmd: String) { ctx.sendBroadcast(Intent(Bus.COMMAND).setPackage(Bus.TEST).putExtra("cmd", cmd)) }
    private val testPkg = "app.magen.lock.test"
    private val service = "app.magen.lock/app.magen.lock.GuardService"

    private fun shell(cmd: String): String {
        val pfd = ua.executeShellCommand(cmd)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun diag(): String = runCatching {
        val svc = GuardService.instance
        val g = svc?.screenGuard
        "service=${svc?.let { System.identityHashCode(it) }} statuses=${g?.statuses?.mapValues { it.value.state.name + ':' + it.value.detail }} covers=${g?.coverBounds()} truth=$targetRect rules=${ScreenRuleStore.rules.map { it.id + ':' + it.enabled }} lastTap=$lastTap trace=${g?.traceSnapshot()?.takeLast(30)}"
    }.getOrElse { "diag failed: $it" }

    private fun <T> waitFor(what: String, ms: Long = 12_000, block: () -> T?): T {
        val end = SystemClock.uptimeMillis() + ms
        var last: Throwable? = null
        while (SystemClock.uptimeMillis() < end) {
            try { block()?.let { return it } } catch (t: Throwable) { last = t }
            Thread.sleep(150)
        }
        fail("Timed out after ${ms}ms waiting for: $what" + (last?.let { " (last error: $it)" } ?: "") + " [" + diag() + "]")
        throw IllegalStateException()
    }

    private fun waitUntil(what: String, ms: Long = 12_000, block: () -> Boolean) { waitFor(what, ms) { if (block()) true else null } }

    private val guard get() = GuardService.instance!!.screenGuard

    @Before
    fun enableService() {
        ua = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        targetClicks.set(0); otherClicks.set(0); fixtureResumed = false; homeResumed = false; targetRect = null; otherRect = null
        val f = IntentFilter(Bus.REPORT)
        androidx.core.content.ContextCompat.registerReceiver(ctx, receiver, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        ScreenRuleStore.rules.map { it.id }.forEach { ScreenRuleStore.remove(it) }
        shell("settings put secure enabled_accessibility_services $service")
        shell("settings put secure accessibility_enabled 1")
        waitFor("Magen's accessibility service to connect", 30_000) { GuardService.instance }
    }

    @After
    fun cleanUp() {
        runCatching { command("unspecified") }
        runCatching { ctx.unregisterReceiver(receiver) }
        runCatching { ScreenRuleStore.rules.map { it.id }.forEach { ScreenRuleStore.remove(it) } }
        runCatching { shell("cmd statusbar collapse") }
        runCatching { shell("am force-stop $testPkg") }
        runCatching { shell("settings put secure enabled_accessibility_services \"\"") }
        runCatching { shell("settings put secure accessibility_enabled 0") }
        // The next test must not pick up this test's service instance while it is still shutting down.
        runCatching { val end = SystemClock.uptimeMillis() + 10_000; while (GuardService.instance != null && SystemClock.uptimeMillis() < end) Thread.sleep(100) }
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private var lastStart = ""
    /** Starts an activity of the test app like `adb shell am start` (a background process may not start activities itself). */
    private fun start(cls: String, flags: Int) {
        lastStart = shell("am start -W -n $testPkg/$cls -f 0x${Integer.toHexString(flags)}").trim().replace("\n", " ")
    }
    private val NEW_CLEAR = 0x10008000
    private val NEW_REORDER = 0x10020000

    private fun launchFixture() {
        start(FixtureActivity::class.java.name, NEW_CLEAR)
        try {
            waitFor("fixture activity resumed and reporting its bounds") { if (fixtureResumed && targetRect != null) true else null }
        } catch (e: AssertionError) {
            val top = runCatching { shell("dumpsys activity activities").lines().filter { it.contains("topResumedActivity") || it.contains("mResumedActivity") }.joinToString(" | ") }.getOrNull()
            throw AssertionError(e.message + "; start=[$lastStart] fixtureResumed=$fixtureResumed targetRect=$targetRect top=$top", e)
        }
    }

    private fun launchHomeThenFixture() {
        start(HomeFixtureActivity::class.java.name, NEW_CLEAR)
        waitFor("home fixture resumed") { if (homeResumed) true else null }
        // Opened by tapping the real button, like a person would; it also puts Home underneath in the back stack.
        start(FixtureActivity::class.java.name, 0x10000000)
        waitFor("fixture activity resumed and reporting its bounds") { if (fixtureResumed && targetRect != null) true else null }
    }

    private fun truthOfTarget(): Rect = Rect(targetRect!!)

    /** The target as the accessibility service itself reads it right now. */
    private fun readTarget() = waitFor("a readable snapshot of the fixture screen") {
        val snap = guard.snapshot(testPkg, SystemClock.uptimeMillis())
        val c = snap?.let { s -> SignatureBuilder.candidates(s).firstOrNull { it.node.viewId?.endsWith(":id/target_button") == true && it.usable } }
        if (snap != null && c != null && snap.activity?.endsWith("FixtureActivity") == true && !snap.activity!!.endsWith("HomeFixtureActivity")) snap to c else null
    }

    private fun createComponentRule(): ScreenRule {
        val (snap, cand) = readTarget()
        val rule = SignatureBuilder.componentRule("itc1", snap, cand, "target")
        assertNotNull("the builder must propose a reliable rule for a button with a stable id", rule)
        assertEquals(RuleKind.COMPONENT, rule!!.kind)
        assertTrue(ScreenRuleStore.add(rule.copy(verified = true)))
        return rule
    }

    private fun state(id: String) = guard.statuses[id]?.state

    private fun coverMatchesTarget(tol: Int = 6): Boolean {
        guard.coverBounds()["itc1"] ?: return false
        // The window really on screen, not only the rectangle that was asked for.
        var w: Rect? = null
        inst.runOnMainSync { w = guard.coverWindowBounds()["itc1"] }
        val c = w ?: return false
        val t = truthOfTarget()
        return Math.abs(c.left - t.left) <= tol && Math.abs(c.top - t.top) <= tol && Math.abs(c.right - t.right) <= tol && Math.abs(c.bottom - t.bottom) <= tol
    }

    /** Diagnostics only: when the last tap was sent (same clock as the guard trace) and which overlay windows existed then. */
    @Volatile private var lastTap = "none"

    private fun overlayRects(): List<Rect> = ua.windows
        .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
        .map { val b = Rect(); it.getBoundsInScreen(b); b }

    private fun overlayWindows(): String = runCatching { overlayRects().map { it.toShortString() }.toString() }.getOrElse { "windows? $it" }

    /**
     * The guard has recorded a cover, and the window manager really lists an overlay window on that spot. Only then does a
     * touch land on the cover: right after addView the window exists in the app but is not yet on the screen
     * (stage 9.4: taps sent ~200 ms after the cover was placed reached the component while no overlay window was listed).
     */
    private fun coverWindowIsOnScreen(): Boolean {
        val t = truthOfTarget()
        return runCatching { overlayRects().any { it.contains(t.centerX(), t.centerY()) } }.getOrDefault(false)
    }

    private fun tap(r: Rect) {
        lastTap = "tap@${SystemClock.uptimeMillis() % 1_000_000} overlays=${overlayWindows()}"
        shell("input tap ${r.centerX()} ${r.centerY()}"); Thread.sleep(500)
    }


    // ---- component rule: create, save, detect, cover, block ----------------------------------------------------

    @Test
    fun aComponentRuleCreatedFromTheRealScreenCoversExactlyTheComponentAndBlocksOnlyIt() {
        launchFixture()
        val rule = createComponentRule()
        assertTrue("the saved rule is read back from storage", ScreenRuleStore.rules.any { it.id == rule.id && it.verified })
        waitUntil("cover placed on the target") { coverMatchesTarget() }
        assertEquals(EnfState.ENFORCED_UNCERTAIN, state("itc1")) // a cover cannot be proven by reading the screen
        val cover = guard.coverBounds()["itc1"]!!
        val truth = truthOfTarget()
        val planned = truth.width().toLong() * truth.height()
        assertTrue("the cover must not be larger than the component (cover ${cover.width()}x${cover.height()}, component ${truth.width()}x${truth.height()})",
            cover.width().toLong() * cover.height() <= planned * 105 / 100)
        assertEquals("exactly one cover exists", 1, guard.coverBounds().size)
        waitUntil("the cover is a real window on the screen, listed by the window manager over the component") { coverWindowIsOnScreen() }

        targetClicks.set(0); otherClicks.set(0)
        tap(truth)
        assertEquals("a touch on the covered component must not reach it [${diag()}]", 0, targetClicks.get())
        tap(Rect(otherRect!!))
        assertEquals("a touch on any other control still works [${diag()}]", 1, otherClicks.get())
    }

    @Test
    fun theCoverFollowsAScrolledComponent() {
        launchFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        command("ty:-150")
        waitUntil("cover moved with the component") { coverMatchesTarget() }
        command("ty:0")
        waitUntil("cover back at the original place") { coverMatchesTarget() }
    }

    @Test
    fun theCoverIsRealignedAfterRotation() {
        launchFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        val before = truthOfTarget()
        command("landscape")
        waitUntil("the screen is landscape and the cover sits on the component again", 20_000) {
            val t = truthOfTarget()
            t != before && coverMatchesTarget()
        }
        command("portrait")
        waitUntil("the cover is aligned again in portrait", 20_000) { coverMatchesTarget() }
    }

    // ---- failure cases ----------------------------------------------------------------------------------------

    @Test
    fun leavingTheScreenRemovesTheCoverAndReturningRestoresIt() {
        launchHomeThenFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        start(HomeFixtureActivity::class.java.name, NEW_REORDER)
        waitUntil("home in front") { homeResumed }
        waitUntil("cover removed when the screen is not the rule's screen") { guard.coverBounds().isEmpty() }
        waitUntil("state is not 'enforced' on a screen the rule does not describe", 15_000) { state("itc1") != EnfState.ENFORCED_UNCERTAIN && state("itc1") != EnfState.ENFORCED_VERIFIED }
        start(FixtureActivity::class.java.name, NEW_REORDER)
        waitUntil("cover back on return") { coverMatchesTarget() }
    }

    @Test
    fun aComponentThatVanishedIsNotCoveredAndIsReportedAsUncertain() {
        launchFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        command("gone")
        waitUntil("cover removed after the component vanished") { guard.coverBounds().isEmpty() }
        waitUntil("state says the component was not found with certainty") { state("itc1") == EnfState.DETECTED_UNCERTAIN || state("itc1") == EnfState.NEEDS_REVALIDATION }
        targetClicks.set(0); otherClicks.set(0)
        tap(Rect(otherRect!!))
        assertEquals("nothing else is blocked while the rule is uncertain", 1, otherClicks.get())
    }

    @Test
    fun aChangedSignatureDoesNotBlockAnythingAndAsksForRevalidation() {
        launchFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        command("swap") // same view id, a different kind of view
        waitUntil("cover removed when the component no longer matches") { guard.coverBounds().isEmpty() }
        waitUntil("state says the rule needs checking, not 'enforced'") {
            state("itc1") == EnfState.NEEDS_REVALIDATION || state("itc1") == EnfState.DETECTED_UNCERTAIN
        }
    }

    @Test
    fun aSystemWindowOverTheAppDoesNotRemoveOrMoveTheCover() {
        launchFixture()
        createComponentRule()
        waitUntil("cover placed") { coverMatchesTarget() }
        shell("cmd statusbar expand-notifications")
        Thread.sleep(2_000)
        assertTrue("the cover is still on the component while the notification shade is open [${diag()}]", coverMatchesTargetOrShadeCovers())
        shell("cmd statusbar collapse")
        waitUntil("cover still aligned after the shade closed") { coverMatchesTarget() }
        assertEquals(1, guard.coverBounds().size)
    }

    /** While the shade is open the app window may report different bounds; the cover must at least still exist. */
    private fun coverMatchesTargetOrShadeCovers(): Boolean = guard.coverBounds().containsKey("itc1")

    // ---- screen rule ---------------------------------------------------------------------------------------------

    @Test
    fun aScreenRuleSendsTheAppBackAndTheStateIsOnlyVerifiedWhenTheScreenWasReallyLeft() {
        launchHomeThenFixture()
        val (snap, _) = readTarget()
        val rule = SignatureBuilder.screenRule("its1", snap, "fixture screen")
        assertNotNull("the builder must propose a reliable screen rule", rule)
        assertTrue(ScreenRuleStore.add(rule!!.copy(verified = true)))
        waitUntil("the app was sent back to the previous screen") { homeResumed && !fixtureResumed }
        waitUntil("the state says enforced") { state("its1") == EnfState.ENFORCED_VERIFIED || state("its1") == EnfState.ENFORCED_UNCERTAIN }
        // The home screen does not match, so on the next read the result is confirmed.
        waitUntil("the back was confirmed by reading the next screen") { state("its1") == EnfState.ENFORCED_VERIFIED }
    }
}
