package app.magen.lock

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.magen.lock.core.OcrStatus
import app.magen.lock.core.ScreenSnapshot
import app.magen.lock.core.VisualRead
import app.magen.lock.core.VisualText
import java.util.concurrent.Executors

/** What the diagnostics may show about the last pass. Counts only: never the text and never the picture. */
class VisualInfo(val status: OcrStatus, val lines: Int, val atMs: Long, val durationMs: Long, val detail: String)

/**
 * Takes a screenshot through the accessibility service's own, permitted call (AccessibilityService.takeScreenshot,
 * Android 11+, needs canTakeScreenshot in the service config), reads it locally and keeps the result in memory only.
 * No screen-recording API, no root, no other way around Android's limits: a protected window (FLAG_SECURE) simply gives no
 * usable picture, and that is reported as such.
 *
 * Load control: one pass at a time on one low-priority thread; a minimum gap between passes that grows with how long a
 * pass took; exponential back-off after failures; passes only for a screen whose structure already matches a rule that
 * has an OCR condition; nothing while the screen is off or blocking is paused; the engine is freed after a minute idle.
 * All calls except the worker body arrive on the main thread.
 */
class VisualReader(private val svc: GuardService, @Volatile internal var recognizer: TextRecognizer = TesseractRecognizer(svc)) {
    private val main = Handler(Looper.getMainLooper())
    private var executor = newExecutor()
    private var busy = false
    private var nextAllowedAt = 0L
    private var failures = 0
    private var lastUsedAt = 0L

    /**
     * The last few passes, oldest first: readings (text, confidence, a fingerprint), never pictures. Held in memory for
     * matching only; capped, and dropped when the screen changes, blocking pauses or the service stops.
     */
    private val history = ArrayDeque<VisualRead>()
    private var previousPassAt = ArrayDeque<Long>()

    val latest: VisualRead? get() = history.lastOrNull()
    val recent: List<VisualRead> get() = history.toList()

    var info by mutableStateOf<VisualInfo?>(null)
        private set

    /** For tests and the load check: how many passes ran and how long they took in total. */
    @Volatile var passes = 0
        private set
    @Volatile var totalMs = 0L
        private set

    /** Passes that found the same frame as the one before and reused its reading instead of running OCR again. */
    @Volatile var reuses = 0
        private set

    private fun newExecutor() = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "magen-ocr")
    }

    /**
     * Asks for a pass of the screen described by [snap], if one is due. [generation] is the guard's counter of screen
     * changes; a pass is due when the screen changed since the last one, or the last one is getting old.
     */
    fun maybeCapture(snap: ScreenSnapshot, generation: Long, fast: Boolean = false, onDone: () -> Unit) {
        if (!OcrSettings.enabled || !OcrSettings.supported || busy) return
        val now = SystemClock.uptimeMillis()
        if (now < nextAllowedAt) return
        val last = latest
        // Moving content (captions) is sampled every few seconds, but only within a budget per minute: a long video must
        // not keep the CPU busy. When the budget is used up the pace drops to the idle one until it recovers.
        while (previousPassAt.isNotEmpty() && now - previousPassAt.first() > BUDGET_WINDOW_MS) previousPassAt.removeFirst()
        val pace = if (fast && previousPassAt.size < FAST_BUDGET) FAST_REFRESH_MS else REFRESH_MS
        val due = last == null || last.pkg != snap.pkg || last.generation != generation || now - last.capturedAtMs > pace
        if (!due) return
        val pm = svc.getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return
        busy = true
        lastUsedAt = now
        previousPassAt.addLast(now)
        if (Build.VERSION.SDK_INT >= 30) request(snap, generation, now, last, onDone) else busy = false
    }

    @RequiresApi(30)
    private fun request(snap: ScreenSnapshot, generation: Long, startedAt: Long, previous: VisualRead?, onDone: () -> Unit) {
        val fail = { code: String ->
            finish(VisualRead(OcrStatus.NO_IMAGE, emptyList(), snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation, code), startedAt, onDone)
        }
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    val buffer = r.hardwareBuffer
                    val space = r.colorSpace
                    runCatching {
                        executor.execute { process(buffer, space, snap, generation, startedAt, previous, onDone) }
                    }.onFailure { runCatching { buffer.close() }; fail("worker") }
                }

                override fun onFailure(errorCode: Int) = fail("screenshot error $errorCode")
            })
        } catch (e: Throwable) {
            fail("screenshot call failed")
        }
    }

    /** Worker thread: picture to lines. Everything is released before the result is handed over. */
    @RequiresApi(30)
    private fun process(buffer: android.hardware.HardwareBuffer, space: ColorSpace?, snap: ScreenSnapshot, generation: Long, startedAt: Long, previous: VisualRead?, onDone: () -> Unit) {
        var bmp: Bitmap? = null
        var scaled: Bitmap? = null
        val t0 = SystemClock.uptimeMillis()
        val read: VisualRead = try {
            val hw = Bitmap.wrapHardwareBuffer(buffer, space)
            bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
            hw?.recycle()
            if (bmp == null) {
                VisualRead(OcrStatus.NO_IMAGE, emptyList(), snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation, "no bitmap")
            } else {
                scaled = shrink(bmp)
                if (VisualText.looksBlank(sampleLuma(scaled))) {
                    VisualRead(OcrStatus.BLANK_IMAGE, emptyList(), snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation)
                } else {
                    val fp = fingerprint(scaled)
                    val prev = previous
                    if (prev != null && fp != 0L && prev.fingerprint == fp && prev.status == OcrStatus.OK && prev.pkg == snap.pkg && prev.activity == snap.activity) {
                        // The same frame as the last pass (a paused video, a still screen): same reading, no OCR.
                        VisualRead(OcrStatus.OK, prev.lines, snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation, "", 0, fp, true)
                    } else {
                        val lines = recognizer.recognize(scaled)
                        // Boxes back to screen pixels, so they can be compared with accessibility bounds.
                        val k = bmp.width.toFloat() / scaled.width
                        val mapped = lines.map { app.magen.lock.core.OcrLine(it.text, it.confidence, (it.left * k).toInt(), (it.top * k).toInt(), (it.right * k).toInt(), (it.bottom * k).toInt()) }
                        VisualRead(OcrStatus.OK, mapped, snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation, "", 0, fp, false)
                    }
                }
            }
        } catch (e: Throwable) {
            VisualRead(OcrStatus.FAILED, emptyList(), snap.pkg, snap.activity, snap.screenWidth, snap.screenHeight, startedAt, generation, e.javaClass.simpleName)
        } finally {
            runCatching { buffer.close() }
            if (scaled != null && scaled !== bmp) runCatching { scaled.recycle() }
            runCatching { bmp?.recycle() }
        }
        val took = SystemClock.uptimeMillis() - t0
        main.post { finish(VisualRead(read.status, read.lines, read.pkg, read.activity, read.screenWidth, read.screenHeight, read.capturedAtMs, read.generation, read.detail, took, read.fingerprint, read.reused), startedAt, onDone) }
    }

    private fun shrink(src: Bitmap): Bitmap {
        val longSide = maxOf(src.width, src.height)
        if (longSide <= MAX_LONG_SIDE) return src
        val k = MAX_LONG_SIDE.toFloat() / longSide
        return Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true)
    }

    /**
     * A fingerprint of 48x48 sampled, coarsely quantised brightness values of the middle of the screen. The top and
     * bottom 8% (status bar with its clock, navigation bar) are left out, so a clock tick or a notification icon does
     * not make a frozen picture look like a moving one. Equal only for a (nearly) identical frame.
     */
    private fun fingerprint(b: Bitmap): Long {
        val n = 48
        var h = -3750763034362895579L
        val top = (b.height * 0.08).toInt()
        val span = (b.height * 0.84).toInt().coerceAtLeast(n)
        for (y in 0 until n) for (x in 0 until n) {
            val p = b.getPixel((x * (b.width - 1)) / (n - 1), (top + (y * (span - 1)) / (n - 1)).coerceAtMost(b.height - 1))
            val l = ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            h = (h xor (l shr 2).toLong()) * 1099511628211L
        }
        return if (h == 0L) 1L else h
    }

    private fun sampleLuma(b: Bitmap): IntArray {
        val n = 32
        val out = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val p = b.getPixel((x * (b.width - 1)) / (n - 1), (y * (b.height - 1)) / (n - 1))
            out[y * n + x] = ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
        return out
    }

    private fun finish(read: VisualRead, startedAt: Long, onDone: () -> Unit) {
        busy = false
        val now = SystemClock.uptimeMillis()
        if (read.reused) reuses++ else passes++
        totalMs += read.durationMs
        val ok = read.status == OcrStatus.OK || read.status == OcrStatus.BLANK_IMAGE
        failures = if (ok) 0 else (failures + 1).coerceAtMost(6)
        // The gap grows with the cost of a pass (at most about a quarter of the time spent on OCR) and with failures.
        val gap = maxOf(MIN_INTERVAL_MS, read.durationMs * 3) * (1L shl failures)
        nextAllowedAt = now + gap.coerceAtMost(MAX_BACKOFF_MS)
        history.addLast(read)
        while (history.size > HISTORY_SIZE) history.removeFirst()
        info = VisualInfo(read.status, read.lines.size, now, read.durationMs, read.detail)
        runCatching { onDone() }
    }

    /** Frees the engine when it has not been needed for a while. Called from the service tick. */
    fun idleCheck() {
        if (!busy && lastUsedAt != 0L && SystemClock.uptimeMillis() - lastUsedAt > IDLE_CLOSE_MS) {
            lastUsedAt = 0L
            executor.execute { recognizer.close() }
        }
    }

    /** Drops the latest read (the screen changed or blocking paused). The next pass is taken when due. */
    fun forget() { history.clear() }

    /** Blocking is paused or the service stops: no pass, no memory held. */
    fun stop() {
        history.clear()
        previousPassAt.clear()
        info = null
        busy = false
    }

    fun shutdown() {
        stop()
        runCatching { executor.execute { recognizer.close() }; executor.shutdown() }
        executor = newExecutor()
    }

    companion object {
        const val MIN_INTERVAL_MS = 2_500L
        const val REFRESH_MS = 8_000L
        const val FAST_REFRESH_MS = 2_500L
        const val FAST_BUDGET = 16
        const val BUDGET_WINDOW_MS = 60_000L
        const val HISTORY_SIZE = 6
        const val MAX_BACKOFF_MS = 60_000L
        const val IDLE_CLOSE_MS = 60_000L
        const val MAX_LONG_SIDE = 1_600
    }
}
