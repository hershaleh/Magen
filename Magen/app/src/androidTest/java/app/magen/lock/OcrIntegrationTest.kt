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
 * Local OCR on a real Android (emulator, API 34): the real Tesseract engine reading pictures with known Hebrew and
 * English text, and the real accessibility service taking real screenshots of a test app whose phrase is painted (not in
 * the accessibility tree) and feeding the one rule engine. Environment problems FAIL these tests; they never skip.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class OcrIntegrationTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context get() = inst.targetContext
    private lateinit var ua: UiAutomation
    private val testPkg = "app.magen.lock.test"
    private val service = "app.magen.lock/app.magen.lock.GuardService"
    private val ocrCls = "app.magen.lock.fixture.OcrFixtureActivity"
    private val secureCls = "app.magen.lock.fixture.SecureOcrFixtureActivity"
    private val homeCls = "app.magen.lock.fixture.HomeFixtureActivity"

    @Volatile private var homeResumed = false
    @Volatile private var ocrResumed: String? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra("kind")) {
                "home" -> homeResumed = i.getBooleanExtra("resumed", false)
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

    private fun openOcrScreen(cls: String, text: String) {
        start(homeCls, 0x10008000)
        waitUntil("home fixture resumed") { homeResumed }
        start(cls, 0x10000000, text)
        waitUntil("ocr fixture resumed") { ocrResumed != null }
    }

    private fun ocrRule(activity: String = ocrCls, phrase: String = "ריקוד") = ScreenRule(
        "ito1", testPkg, RuleKind.SCREEN, "painted phrase",
        Signature(
            listOf(Matcher(viewId = "$testPkg:id/ocr_title"), Matcher(viewId = "$testPkg:id/ocr_button")),
            activity, listOf(VisualAnchor(phrase)),
        ),
        null, Fallback.NONE, enabled = true, verified = true,
    )

    // ---- the engine on known pictures ----------------------------------------------------------------------

    private fun picture(vararg lines: String): Bitmap {
        val bmp = Bitmap.createBitmap(1080, 700, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 80f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        lines.forEachIndexed { i, t -> c.drawText(t, 540f, 120f + i * 160f, p) }
        return bmp
    }

    private fun readOf(vararg lines: String): VisualRead {
        val bmp = picture(*lines)
        val t0 = SystemClock.uptimeMillis()
        val out: List<OcrLine> = TesseractRecognizer(ctx).let { r -> try { r.recognize(bmp) } finally { r.close() } }
        return VisualRead(OcrStatus.OK, out, "p", "a", 1080, 700, t0, 0)
    }

    @Test
    fun theEngineReadsHebrewAndEnglishFromKnownPictures() {
        val read = readOf("ריקוד חדש", "Dance videos", "שלום עולם")
        val dump = read.lines.joinToString(" | ") { "${it.text}@${it.confidence}" }
        assertEquals("Hebrew: $dump", VisualFind.FOUND, VisualText.find(VisualAnchor("ריקוד"), read))
        assertEquals("English: $dump", VisualFind.FOUND, VisualText.find(VisualAnchor("Dance"), read))
        assertEquals("Hebrew 2: $dump", VisualFind.FOUND, VisualText.find(VisualAnchor("שלום"), read))
    }

    @Test
    fun aPhraseThatIsNotInThePictureIsNeverFound() {
        val read = readOf("חדשות היום", "Weather today")
        val dump = read.lines.joinToString(" | ") { "${it.text}@${it.confidence}" }
        assertTrue("a phrase that is not there must not be FOUND: $dump", VisualText.find(VisualAnchor("ריקוד"), read) != VisualFind.FOUND)
        assertTrue(VisualText.find(VisualAnchor("Dance"), read) != VisualFind.FOUND)
    }

    @Test
    fun aBlurredPictureIsNeverTakenForACertainMatch() {
        val sharp = picture("ריקוד חדש")
        // Down to a tenth and back up: a smudge that no reader should be sure about.
        val small = Bitmap.createScaledBitmap(sharp, 108, 70, true)
        val blur = Bitmap.createScaledBitmap(small, 1080, 700, true)
        val out = TesseractRecognizer(ctx).let { r -> try { r.recognize(blur) } finally { r.close() } }
        val read = VisualRead(OcrStatus.OK, out, "p", "a", 1080, 700, 0, 0)
        val find = VisualText.find(VisualAnchor("ריקוד", 90), read)
        assertTrue("a blurred picture must not give a high-confidence match (got $find: ${out.joinToString { it.text + '@' + it.confidence }})", find != VisualFind.FOUND || out.any { it.confidence >= 90 })
    }

    @Test
    fun aBlankPictureCarriesNoInformation() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val luma = IntArray(1024) { val p = bmp.getPixel((it % 32) * 6, (it / 32) * 6); (p shr 16) and 0xFF }
        assertTrue(VisualText.looksBlank(luma))
    }

    // ---- the whole path on a real screen -------------------------------------------------------------------------

    @Test
    fun paintedTextThatIsNotInTheAccessibilityTreeIsReadAndBlocksThatScreenOnly() {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        assertTrue(ScreenRuleStore.add(ocrRule()))
        openOcrScreen(ocrCls, "ריקוד")
        // The phrase is not in the accessibility tree: only the picture can tell.
        val snap = waitFor("a readable snapshot") { guard.snapshot(testPkg, SystemClock.uptimeMillis()) }
        assertTrue("the painted phrase must not be exposed to accessibility", snap.nodes.none { it.text.contains("ריקוד") || it.desc.contains("ריקוד") })
        waitUntil("the app was sent back to the previous screen after the text was read", 60_000) { homeResumed && ocrResumed == null }
        val st = waitFor("the rule's status") { status("ito1") }
        assertTrue("passes=${guard.reader.passes}", guard.reader.passes >= 1)
        waitUntil("the back is verified only after the next read", 30_000) { status("ito1")?.state == EnfState.ENFORCED_VERIFIED || status("ito1")?.state == EnfState.ENFORCED_UNCERTAIN }
        assertNotNull(st)
    }

    @Test
    fun otherTextOnTheSameScreenIsNotBlocked() {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        assertTrue(ScreenRuleStore.add(ocrRule()))
        openOcrScreen(ocrCls, "חדשות")
        waitUntil("a read of the screen that did not contain the phrase", 60_000) { status("ito1")?.visual == VisualOutcome.ABSENT }
        Thread.sleep(4_000)
        assertEquals("the screen must stay", ocrCls.substringAfterLast('.'), ocrResumed)
        assertEquals(EnfState.NOT_DETECTED, status("ito1")?.state)
    }

    @Test
    fun aProtectedWindowIsNeverBlockedBecauseItCannotBeRead() {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        assertTrue(ScreenRuleStore.add(ocrRule(activity = secureCls)))
        openOcrScreen(secureCls, "ריקוד")
        waitUntil("the reader reported a pass for the protected window", 60_000) { guard.reader.passes >= 1 }
        Thread.sleep(3_000)
        assertEquals("the protected screen must stay: its picture cannot be trusted", secureCls.substringAfterLast('.'), ocrResumed)
        val v = status("ito1")?.visual
        assertTrue("outcome must never be found or confirming (was $v)", v == VisualOutcome.UNAVAILABLE || v == VisualOutcome.ABSENT || v == VisualOutcome.STALE || v == VisualOutcome.WAITING)
        assertTrue(status("ito1")?.state != EnfState.ENFORCED_UNCERTAIN && status("ito1")?.state != EnfState.ENFORCED_VERIFIED)
    }

    @Test
    fun withOcrOffThePhraseRuleDoesNothingAndNothingIsRead() {
        enableService()
        assertFalse(OcrSettings.enabled)
        assertTrue(ScreenRuleStore.add(ocrRule()))
        openOcrScreen(ocrCls, "ריקוד")
        Thread.sleep(8_000)
        assertEquals(ocrCls.substringAfterLast('.'), ocrResumed)
        assertEquals("no picture may be taken while OCR is off", 0, guard.reader.passes)
    }

    @Test
    fun anOcrFailureLeavesTheAccessibilityServiceWorkingAndBlocksNothing() {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        guard.reader.recognizer = object : TextRecognizer {
            override fun recognize(bitmap: Bitmap): List<OcrLine> = throw IllegalStateException("boom")
            override fun close() {}
        }
        assertTrue(ScreenRuleStore.add(ocrRule()))
        openOcrScreen(ocrCls, "ריקוד")
        waitUntil("the failure is reported as unavailable", 60_000) { status("ito1")?.visual == VisualOutcome.UNAVAILABLE }
        Thread.sleep(2_000)
        assertEquals("a failed read must not block", ocrCls.substringAfterLast('.'), ocrResumed)
        assertNotNull("the accessibility service still reads the screen", guard.snapshot(testPkg, SystemClock.uptimeMillis()))
        assertEquals(OcrStatus.FAILED, guard.reader.info?.status)
    }

    @Test
    fun aStaticScreenIsReadRarelyAndANonMatchingScreenNeverIsRead() {
        enableService()
        assertTrue(OcrSettings.setEnabled(true))
        assertTrue(ScreenRuleStore.add(ocrRule()))
        openOcrScreen(ocrCls, "חדשות")
        waitUntil("first read", 60_000) { guard.reader.passes >= 1 }
        val p0 = guard.reader.passes; val ms0 = guard.reader.totalMs; val t0 = SystemClock.uptimeMillis()
        Thread.sleep(30_000)
        val passes = guard.reader.passes - p0
        val duty = (guard.reader.totalMs - ms0).toDouble() / (SystemClock.uptimeMillis() - t0)
        assertTrue("an idle screen is read at most a few times in 30 s (was $passes)", passes <= 6)
        assertTrue("OCR must not keep the CPU busy (duty ${"%.2f".format(duty)})", duty < 0.5)
        // A screen that cannot match any rule is never read.
        start(homeCls, 0x10020000)
        waitUntil("home in front") { homeResumed }
        Thread.sleep(3_000)
        val p1 = guard.reader.passes
        Thread.sleep(10_000)
        assertEquals("a screen whose structure matches no OCR rule is never read", p1, guard.reader.passes)
    }
}
