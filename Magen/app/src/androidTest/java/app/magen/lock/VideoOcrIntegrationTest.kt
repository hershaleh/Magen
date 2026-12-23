package app.magen.lock

import android.app.UiAutomation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.magen.lock.core.EnfState
import app.magen.lock.core.Fallback
import app.magen.lock.core.Matcher
import app.magen.lock.core.OcrLine
import app.magen.lock.core.OcrStatus
import app.magen.lock.core.RuleKind
import app.magen.lock.core.ScreenRule
import app.magen.lock.core.Signature
import app.magen.lock.core.VisualAnchor
import app.magen.lock.core.VisualFind
import app.magen.lock.core.VisualOutcome
import app.magen.lock.core.VisualRead
import app.magen.lock.core.VisualText
import app.magen.lock.fixture.Bus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captions in playing video on a real Android (emulator, API 34): a test app plays short synthetic clips (H.264, painted
 * Hebrew captions) in a VideoView; the real service takes real screenshots at a limited pace and the one rule engine
 * blocks only after a consistent run of confident readings on different frames. Environment problems FAIL these tests.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class VideoOcrIntegrationTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context get() = inst.targetContext
    private lateinit var ua: UiAutomation
    private val testPkg = "app.magen.lock.test"
    private val service = "app.magen.lock/app.magen.lock.GuardService"
    private val videoCls = "app.magen.lock.fixture.VideoFixtureActivity"
    private val homeCls = "app.magen.lock.fixture.HomeFixtureActivity"

    @Volatile private var homeResumed = false
    @Volatile private var homeResumes = 0
    @Volatile private var homeBaseline = 0
    @Volatile private var ocrResumed: String? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra("kind")) {
                "home" -> { homeResumed = i.getBooleanExtra("resumed", false); if (homeResumed) homeResumes++ }
                "ocr" -> ocrResumed = if (i.getBooleanExtra("resumed", false)) i.getStringExtra("cls") else null
            }
        }
    }

    private fun shell(cmd: String): String {
        val pfd = ua.executeShellCommand(cmd)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun <T> waitFor(what: String, ms: Long = 30_000, block: () -> T?): T {
        val end = SystemClock.uptimeMillis() + ms
        var last: Throwable? = null
        while (SystemClock.uptimeMillis() < end) {
            try { block()?.let { return it } } catch (t: Throwable) { last = t }
            Thread.sleep(200)
        }
        fail("Timed out after ${ms}ms waiting for: $what" + (last?.let { " (last error: $it)" } ?: "") + " [" + diag() + "]")
        throw IllegalStateException()
    }

    private fun waitUntil(what: String, ms: Long = 30_000, block: () -> Boolean) { waitFor(what, ms) { if (block()) true else null } }

    private fun diag(): String = runCatching {
        val g = GuardService.instance?.screenGuard
        "statuses=${g?.statuses?.mapValues { it.value.state.name + '/' + it.value.visual.name + ':' + it.value.detail }} info=${g?.reader?.info?.let { it.status.name + ' ' + it.lines + ' ' + it.detail }} passes=${g?.reader?.passes} resumed=$ocrResumed home=$homeResumed"
    }.getOrElse { "diag failed: $it" }

    private val guard get() = GuardService.instance!!.screenGuard
    private fun status(id: String) = guard.statuses[id]

    // ---- setup ---------------------------------------------------------------------------------------------

    @Before
    fun setUp() {
        ua = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        homeResumed = false; ocrResumed = null
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(Bus.REPORT), ContextCompat.RECEIVER_EXPORTED)
        ScreenRuleStore.rules.map { it.id }.forEach { ScreenRuleStore.remove(it) }
    }

    @After
    fun tearDown() {
        runCatching { ScreenRuleStore.rules.map { it.id }.forEach { ScreenRuleStore.remove(it) } }
        runCatching { OcrSettings.setEnabled(false) }
        runCatching { ctx.unregisterReceiver(receiver) }
        runCatching { shell("am force-stop $testPkg") }
        runCatching { shell("settings put secure enabled_accessibility_services \"\"") }
        runCatching { shell("settings put secure accessibility_enabled 0") }
        runCatching { val end = SystemClock.uptimeMillis() + 10_000; while (GuardService.instance != null && SystemClock.uptimeMillis() < end) Thread.sleep(100) }
    }

    private fun enableService() {
        shell("settings put secure enabled_accessibility_services $service")
        shell("settings put secure accessibility_enabled 1")
        waitFor("Magen's accessibility service to connect", 30_000) { GuardService.instance }
    }

    private fun start(cls: String, flags: Int, text: String? = null) {
        // Hebrew does not survive a shell command line reliably, so the phrase travels as hex of its UTF-8 bytes.
        val extra = if (text != null) " --es hex " + text.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) } else ""
        val out = shell("am start -W -n $testPkg/$cls -f 0x${Integer.toHexString(flags)}$extra").trim()
        assertFalse("am start failed: $out", out.contains("Error"))
    }

    private fun command(cmd: String) { ctx.sendBroadcast(Intent(Bus.COMMAND).setPackage(Bus.TEST).putExtra("cmd", cmd)) }

    private fun startVideo(clip: String, paused: Boolean = false) {
        start(homeCls, 0x10008000)
        waitUntil("home fixture resumed") { homeResumed }
        val out = shell("am start -W -n $testPkg/$videoCls -f 0x10000000 --es clip $clip" + if (paused) " --ez paused true" else "").trim()
        assertFalse("am start failed: $out", out.contains("Error"))
        waitUntil("video fixture resumed") { ocrResumed != null }
        Thread.sleep(1_000) // let the late "home paused" report arrive before counting
        homeBaseline = homeResumes
    }

    /** The app was sent back: the home fixture came to the front again after the video screen was shown. */
    private fun sentBack() = homeResumes > homeBaseline && ocrResumed == null

    /** A rule for the video screen: structure (two ids and the activity) plus a caption that must be read as a run. */
    private fun videoRule(confirmations: Int = VisualAnchor.VIDEO_CONFIRMATIONS, activity: String = videoCls) = ScreenRule(
        "itv1", testPkg, RuleKind.SCREEN, "caption",
        Signature(
            listOf(Matcher(viewId = "$testPkg:id/video_title"), Matcher(viewId = "$testPkg:id/video_button")),
            activity, listOf(VisualAnchor("ריקוד", VisualAnchor.DEFAULT_MIN_CONFIDENCE, confirmations)),
        ),
        null, Fallback.NONE, enabled = true, verified = true,
    )

    private val seen = ArrayList<VisualOutcome>()

    /** Watches the rule's visual outcome for [ms] (or until the app was sent back); returns true if it was sent back. */
    private fun observe(ms: Long, stopOnBlock: Boolean = true): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            status("itv1")?.visual?.let { if (seen.lastOrNull() != it) seen += it }
            if (stopOnBlock && sentBack()) return true
            Thread.sleep(100)
        }
        return false
    }

    private fun stays() = assertEquals("the video screen must stay in front", "VideoFixtureActivity", ocrResumed)


    private fun setUpVideo(rule: ScreenRule? = videoRule()) {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        if (rule != null) assertTrue(ScreenRuleStore.add(rule))
    }

    @Test
    fun aCaptionThatStaysIsBlockedOnlyAfterAConsistentRunOnDifferentFrames() {
        setUpVideo()
        startVideo("cap_steady")
        assertTrue("a steady caption must end in a block (outcomes $seen, ${diag()})", observe(90_000))
        assertTrue("one read is never enough: the run must have been collected first ($seen)", seen.isEmpty() || seen.first() != VisualOutcome.FOUND)
        assertTrue("at least three real passes ran (${guard.reader.passes})", guard.reader.passes >= 3)
        assertTrue(VisualOutcome.CONFIRMING in seen || VisualOutcome.UNCERTAIN in seen || VisualOutcome.WAITING in seen)
    }

    @Test
    fun aCaptionThatFlashesAndLeavesIsNotBlocked() {
        setUpVideo()
        startVideo("cap_flash")
        assertFalse("a flashing caption must not block ($seen)", observe(36_000))
        assertFalse(VisualOutcome.FOUND in seen)
        stays()
    }

    @Test
    fun otherCaptionsAreNotBlocked() {
        setUpVideo()
        startVideo("cap_none")
        assertFalse(observe(24_000))
        assertTrue("other captions are read as absent ($seen, ${diag()})", VisualOutcome.ABSENT in seen)
        stays()
    }

    @Test
    fun aPausedVideoIsNeverBlockedAndBlocksOnlyOnceItMovesAgain() {
        setUpVideo(null)
        startVideo("cap_steady", paused = true)
        Thread.sleep(3_000) // the picture is frozen before the rule exists
        assertTrue(ScreenRuleStore.add(videoRule()))
        assertFalse("a frozen frame is one frame: no block ($seen)", observe(25_000))
        assertFalse(VisualOutcome.FOUND in seen)
        assertTrue("the same frame was recognised and reused, not read again (reuses=${guard.reader.reuses})", guard.reader.reuses >= 1)
        stays()
        command("resume")
        assertTrue("once the video moves again the steady caption is blocked ($seen)", observe(90_000))
    }

    @Test
    fun aRapidChangeOfContentIsFollowedAndOnlyTheNewContentCounts() {
        setUpVideo()
        startVideo("cap_none")
        assertFalse("other captions are not blocked ($seen, ${diag()})", observe(10_000))
        stays()
        command("clip:cap_steady")
        assertTrue("once the content settled on the caption it is blocked ($seen, ${diag()})", observe(90_000))
    }

    @Test
    fun withoutARelevantRuleNothingIsProcessed() {
        setUpVideo(videoRule(activity = "app.magen.lock.fixture.SomeOtherActivity"))
        startVideo("cap_steady")
        Thread.sleep(15_000)
        assertEquals("no pass for a screen no rule describes", 0, guard.reader.passes + guard.reader.reuses)
        stays()
    }

    @Test
    fun withOcrOffTheVideoIsNotReadAtAll() {
        enableService()
        assertFalse(OcrSettings.enabled)
        assertTrue(ScreenRuleStore.add(videoRule()))
        startVideo("cap_steady")
        Thread.sleep(12_000)
        assertEquals(0, guard.reader.passes + guard.reader.reuses)
        stays()
    }

    @Test
    fun longVideoPlaybackDoesNotKeepTheCpuBusyOrGrowMemory() {
        setUpVideo()
        startVideo("cap_none")
        waitUntil("first read", 60_000) { guard.reader.passes >= 1 }
        val p0 = guard.reader.passes; val ms0 = guard.reader.totalMs; val t0 = SystemClock.uptimeMillis()
        Thread.sleep(45_000)
        val passes = guard.reader.passes - p0
        val duty = (guard.reader.totalMs - ms0).toDouble() / (SystemClock.uptimeMillis() - t0)
        assertTrue("sampling is bounded by the per-minute budget (passes in 45 s: $passes)", passes <= 20)
        assertTrue("OCR must not keep the CPU busy (duty ${"%.2f".format(duty)})", duty < 0.5)
        assertTrue("only a few readings are ever kept (${guard.reader.recent.size})", guard.reader.recent.size <= VisualReader.HISTORY_SIZE)
        stays()
    }

    @Test
    fun stoppingTheServiceStopsTheProcessingAndDropsTheReadings() {
        setUpVideo()
        startVideo("cap_none")
        waitUntil("a pass ran", 60_000) { guard.reader.passes >= 1 }
        val g = guard
        shell("settings put secure enabled_accessibility_services \"\"")
        shell("settings put secure accessibility_enabled 0")
        waitUntil("the service stopped", 15_000) { GuardService.instance == null }
        val p = g.reader.passes + g.reader.reuses
        Thread.sleep(6_000)
        assertEquals("no pass after the service stopped", p, g.reader.passes + g.reader.reuses)
        assertTrue("no readings kept after the service stopped", g.reader.recent.isEmpty())
    }
}
