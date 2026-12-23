package app.magen.lock.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structure checks for the OCR feature: what it must never do, read from the source. These are guards against
 * regressions in design (privacy, no second engine, no side channel to the screen); they are not tests of OCR itself,
 * which runs in the emulator tests.
 */
class OcrWiringTest {
    private fun file(rel: String): File {
        val f = listOf(File(rel), File("app/$rel"), File("Magen/app/$rel")).firstOrNull { it.exists() }
        return f ?: error("cannot find $rel from ${File(".").absolutePath}")
    }
    private fun src(rel: String) = file("src/main/java/app/magen/lock/$rel").readText()
    private val ocrFiles = listOf("Ocr.kt", "VisualReader.kt", "OcrSettings.kt", "core/VisualText.kt")

    @Test
    fun ocrNeverTouchesTheNetwork() {
        val banned = listOf("java.net", "HttpURLConnection", "okhttp", "URL(", "Socket", "DownloadManager", "WorkManager", "Updater", "Uri.parse")
        for (f in ocrFiles) { val t = src(f); for (b in banned) assertFalse("$f must not use $b", t.contains(b)) }
    }

    @Test
    fun ocrNeverWritesPicturesOrRecognisedText() {
        val banned = listOf("compress(", "CompressFormat", "MediaStore", "FileOutputStream", "saveBitmap", "Log.", "println", "RuleStore.record", "EventLog", "SharedPreferences", "writeText(\"\${")
        for (f in listOf("VisualReader.kt", "core/VisualText.kt")) { val t = src(f); for (b in banned) assertFalse("$f must not use $b", t.contains(b)) }
        // The recogniser writes only the language data it copies from the app's own assets, and a version marker.
        val ocr = src("Ocr.kt")
        assertFalse(ocr.contains("compress(")); assertFalse(ocr.contains("Log.")); assertFalse(ocr.contains("EventLog"))
        assertTrue(ocr.contains("ctx.assets.open(\"tessdata/\$n\")"))
    }

    @Test
    fun theOnlyWayToSeeTheScreenIsTheAccessibilityScreenshot() {
        val all = (ocrFiles + "ScreenGuard.kt").joinToString("\n") { src(it) }
        for (b in listOf("MediaProjection", "VirtualDisplay", "ImageReader", "screencap", "Runtime.getRuntime().exec", "ProcessBuilder"))
            assertFalse("no side channel to the screen: $b", all.contains(b))
        assertTrue(src("VisualReader.kt").contains("svc.takeScreenshot("))
        assertTrue(file("src/main/res/xml/accessibility_config.xml").readText().contains("canTakeScreenshot=\"true\""))
    }

    @Test
    fun ocrIsOffUntilThePersonTurnsItOn() {
        assertTrue(src("OcrSettings.kt").contains("getBoolean(\"enabled\", false)"))
        assertTrue(src("VisualReader.kt").contains("if (!OcrSettings.enabled"))
    }

    @Test
    fun ocrHasNoEnforcementOfItsOwn() {
        for (f in ocrFiles) { val t = src(f); assertFalse("$f must not act", t.contains("performGlobalAction") || t.contains("GLOBAL_ACTION") || t.contains("addOverlay")) }
        // The reader only hands a read to the guard, which gives it to the one engine.
        assertTrue(src("ScreenGuard.kt").contains("reader.latest"))
        assertEquals(1, Regex("= ScreenRuleEngine").findAll(src("ScreenGuard.kt")).count())
    }

    @Test
    fun aPictureIsTakenOnlyForAScreenWhoseStructureAlreadyMatches() {
        val g = src("ScreenGuard.kt")
        val i = g.indexOf("private fun requestVisualIfNeeded")
        assertTrue(i > 0)
        val body = g.substring(i, g.indexOf("private fun reevaluate"))
        assertTrue(body.contains("MatchKind.MATCH"))
        assertTrue(body.contains("OcrSettings.enabled"))
        assertTrue(body.contains("r.verified") && body.contains("r.enabled"))
    }

    @Test
    fun anOcrFailureCannotReachTheAccessibilityService() {
        val r = src("VisualReader.kt")
        assertTrue("the worker catches everything", r.contains("catch (e: Throwable)"))
        assertTrue("a refused screenshot call is caught", r.contains("svc.takeScreenshot(") && Regex("try \\{\\s+svc\\.takeScreenshot").containsMatchIn(r))
        assertTrue("the guard is already called under runCatching", src("GuardService.kt").contains("runCatching { screenGuard.onEvent("))
        assertTrue(src("GuardService.kt").contains("runCatching { screenGuard.onScroll(pkg) }"))
    }

    @Test
    fun theLoadControlsExist() {
        val r = src("VisualReader.kt")
        for (c in listOf("MIN_INTERVAL_MS", "MAX_BACKOFF_MS", "MAX_LONG_SIDE", "IDLE_CLOSE_MS", "isInteractive", "newSingleThreadExecutor", "THREAD_PRIORITY_BACKGROUND")) assertTrue(c, r.contains(c))
        assertTrue(Regex("MAX_LONG_SIDE = (\\d+)").find(r)!!.groupValues[1].toInt() <= 2000)
        assertTrue(Regex("MIN_INTERVAL_MS = (\\d[\\d_]*)L").find(r)!!.groupValues[1].replace("_", "").toLong() >= 2_000)
    }

    @Test
    fun theLanguageDataShipsInsideTheApp() {
        assertTrue(file("src/main/assets/tessdata/heb.traineddata").length() > 500_000)
        assertTrue(file("src/main/assets/tessdata/eng.traineddata").length() > 1_000_000)
        assertTrue(file("src/main/assets/tessdata/LICENSE.txt").readText().contains("Apache"))
    }

    @Test
    fun ocrDoesNotAddAnotherAccessibilityService() {
        val manifest = file("src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("android.accessibilityservice.AccessibilityService").findAll(manifest).count())
    }

    @Test
    fun videoCaptionsUseTheSameReaderWithBoundedHistoryAndBudget() {
        val r = src("VisualReader.kt")
        assertTrue(Regex("HISTORY_SIZE = (\\d+)").find(r)!!.groupValues[1].toInt() in 3..10)
        assertTrue(Regex("FAST_REFRESH_MS = (\\d[\\d_]*)L").find(r)!!.groupValues[1].replace("_", "").toLong() >= 2_000)
        assertTrue(Regex("FAST_BUDGET = (\\d+)").find(r)!!.groupValues[1].toInt() <= 30)
        for (c in listOf("BUDGET_WINDOW_MS", "fingerprint", "reused")) assertTrue(c, r.contains(c))
        assertTrue("history is dropped when the reader stops", r.substringAfter("fun stop()").substringBefore("fun ").contains("history.clear()"))
        assertEquals("one OCR engine only", 1, Regex("TessBaseAPI\\(").findAll(src("Ocr.kt")).count())
    }

    @Test
    fun fastSamplingStillWaitsForAStructuralMatchAndASequenceAnchor() {
        val g = src("ScreenGuard.kt")
        val body = g.substring(g.indexOf("private fun requestVisualIfNeeded"), g.indexOf("private fun reevaluate"))
        assertTrue(body.contains("isSequence"))
        assertTrue(body.contains("MATCH"))
    }
}
