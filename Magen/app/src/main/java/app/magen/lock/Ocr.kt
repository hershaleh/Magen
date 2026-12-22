package app.magen.lock

import android.content.Context
import android.graphics.Bitmap
import app.magen.lock.core.OcrLine
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * Local text recognition with Tesseract (Apache-2.0), Hebrew and English. The language data ships inside the app
 * (assets/tessdata) and is copied to the app's private folder; nothing is downloaded and nothing leaves the device.
 * The picture and the recognised text exist only in memory for the length of one pass. Not thread-safe by itself:
 * [VisualReader] calls it from one worker thread.
 */
interface TextRecognizer {
    /** Reads the lines of text in [bitmap]. Throws on engine failure; never returns guesses for a failed pass. */
    fun recognize(bitmap: Bitmap): List<OcrLine>

    /** Frees the engine's memory. It is created again on the next call. */
    fun close()
}

class TesseractRecognizer(private val ctx: Context) : TextRecognizer {
    private var api: TessBaseAPI? = null

    private fun dataRoot(): File = File(ctx.filesDir, "ocr")

    private fun installData() {
        val dir = File(dataRoot(), "tessdata").apply { mkdirs() }
        val marker = File(dataRoot(), DATA_VERSION)
        val names = listOf("heb.traineddata", "eng.traineddata")
        if (marker.exists() && names.all { File(dir, it).length() > 0 }) return
        for (n in names) {
            val tmp = File(dir, "$n.tmp")
            ctx.assets.open("tessdata/$n").use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (!tmp.renameTo(File(dir, n))) throw IllegalStateException("could not install $n")
        }
        dataRoot().listFiles()?.filter { it.name.startsWith("data_v") }?.forEach { it.delete() }
        marker.writeText("ok")
    }

    @Synchronized
    private fun engine(): TessBaseAPI {
        api?.let { return it }
        installData()
        val t = TessBaseAPI()
        // The fast models are LSTM-only. Sparse text suits a screen: scattered labels, not a page of paragraphs.
        if (!t.init(dataRoot().absolutePath, "heb+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
            runCatching { t.recycle() }
            throw IllegalStateException("tesseract init failed")
        }
        t.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
        api = t
        return t
    }

    @Synchronized
    override fun recognize(bitmap: Bitmap): List<OcrLine> {
        val t = engine()
        t.setImage(bitmap)
        t.getUTF8Text() // runs the recognition
        val it = t.resultIterator ?: return emptyList()
        val out = ArrayList<OcrLine>()
        try {
            it.begin()
            do {
                val text = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    val r = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                    out += OcrLine(text, it.confidence(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE).toInt().coerceIn(0, 100), r.left, r.top, r.right, r.bottom)
                }
            } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
        } finally {
            runCatching { it.delete() }
            t.clear()
        }
        return out
    }

    @Synchronized
    override fun close() {
        api?.let { runCatching { it.recycle() } }
        api = null
    }

    companion object {
        const val DATA_VERSION = "data_v1"
    }
}
