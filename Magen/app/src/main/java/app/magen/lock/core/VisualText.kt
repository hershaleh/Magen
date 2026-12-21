package app.magen.lock.core

import java.text.Normalizer

/**
 * Text read from a picture of the screen (OCR). Pure data and pure logic, so it runs on the JVM.
 *
 * What OCR is allowed to be here (spec section 10): an extra condition on a screen rule that already has a stable
 * structural match (a view id and an activity). It never identifies a screen alone. A read is only used when it is
 * confident, complete, taken of the screen that is in front now, and young; anything doubtful means "not sure",
 * and "not sure" never blocks.
 */

/** One line of text with the engine's own confidence (0..100) and where it was on the screenshot. */
class OcrLine(val text: String, val confidence: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

enum class OcrStatus {
    /** The picture was read. The lines may still be empty (a picture without text). */
    OK,
    /** The OCR engine failed or timed out. */
    FAILED,
    /** The picture was blank or nearly uniform (a protected window, a black frame): nothing can be said about it. */
    BLANK_IMAGE,
    /** No picture could be taken (protected window, too soon, Android too old, service not allowed). */
    NO_IMAGE,
}

/**
 * One OCR pass. [pkg], [activity], [generation] and the screen size describe the screen as it was when the picture
 * was taken, so a read can be matched to the screen the person is looking at now. [generation] counts events that mean
 * "the screen changed" (window change, scroll, an action Magen took).
 */
class VisualRead(
    val status: OcrStatus,
    val lines: List<OcrLine>,
    val pkg: String?,
    val activity: String?,
    val screenWidth: Int,
    val screenHeight: Int,
    val capturedAtMs: Long,
    val generation: Long,
    val detail: String = "",
    val durationMs: Long = 0,
)

/** A phrase that must be visible on the screen. The match is conservative: whole words only, no guessing. */
class VisualAnchor(val text: String, val minConfidence: Int = DEFAULT_MIN_CONFIDENCE) {
    fun problems(): List<String> {
        val p = ArrayList<String>()
        if (VisualText.normalize(text).length < MIN_CHARS) p += "טקסט OCR קצר מדי (לפחות $MIN_CHARS תווים)"
        if (text.contains('\n') || text.contains('\r')) p += "טקסט OCR חייב להיות בשורה אחת"
        if (minConfidence !in 50..99) p += "סף ביטחון OCR מחוץ לטווח"
        return p
    }

    companion object {
        const val DEFAULT_MIN_CONFIDENCE = 75
        const val MIN_CHARS = 3
    }
}

enum class VisualFind {
    /** Whole phrase, whole words, confident. */
    FOUND,
    /** Something close: low confidence, part of a longer word, or one or two characters off. Never enough. */
    UNCERTAIN,
    /** A usable read without the phrase. */
    ABSENT,
}

/** What the visual part of a rule said, for the diagnostics. Recognition and enforcement are reported separately. */
enum class VisualOutcome {
    /** The rule has no OCR condition. */
    NOT_USED,
    /** OCR is off, or the rule's structure did not match so no picture was needed. */
    NOT_NEEDED,
    /** No read of this screen yet. */
    WAITING,
    /** The latest read is of another screen, or too old. */
    STALE,
    /** No usable picture (engine failure, blank or protected picture, no screenshot possible). */
    UNAVAILABLE,
    /** Text close to the phrase was seen but not with enough certainty. Nothing is blocked. */
    UNCERTAIN,
    /** A usable read without the phrase. */
    ABSENT,
    /** The phrase was read with enough confidence on the current screen. */
    FOUND,
}

object VisualText {
    /** How long a picture stays valid, counted from the moment it was taken. */
    const val MAX_AGE_MS = 3_500L

    private val BIDI_AND_FORMAT = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val HEBREW_MARKS = Regex("[\\u0591-\\u05C7]") // cantillation and niqqud
    private val FINALS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')

    /** Text as OCR and people spell it differently: no marks, no direction characters, one case, one quote style. */
    fun normalize(s: String?): String {
        if (s == null) return ""
        var t = Normalizer.normalize(s, Normalizer.Form.NFKC)
        t = BIDI_AND_FORMAT.replace(t, "")
        t = HEBREW_MARKS.replace(t, "")
        val sb = StringBuilder(t.length)
        for (ch in t.lowercase()) {
            sb.append(
                when (ch) {
                    '\u05F3', '\u2018', '\u2019', '\u201A', '\u201B' -> '\''
                    '\u05F4', '\u201C', '\u201D', '\u201E', '\u201F' -> '"'
                    '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u05BE' -> '-'
                    else -> FINALS[ch] ?: ch
                },
            )
        }
        return t.let { sb.toString() }.trim().replace(Regex("\\s+"), " ")
    }

    private fun isWord(c: Char) = Character.isLetterOrDigit(c)

    private fun boundedAt(line: String, i: Int, len: Int): Boolean {
        val before = i == 0 || !isWord(line[i - 1]) || !isWord(line[i])
        val after = i + len == line.length || !isWord(line[i + len]) || !isWord(line[i + len - 1])
        return before && after
    }

    /** Smallest edit distance between [p] and any part of [line] (approximate substring search). */
    internal fun nearestDistance(p: String, line: String): Int {
        if (p.isEmpty()) return 0
        var prev = IntArray(p.length + 1) { it }
        var best = prev[p.length]
        for (ch in line) {
            val cur = IntArray(p.length + 1)
            cur[0] = 0 // a match may start anywhere in the line
            for (j in 1..p.length) {
                cur[j] = minOf(prev[j - 1] + if (p[j - 1] == ch) 0 else 1, prev[j] + 1, cur[j - 1] + 1)
            }
            best = minOf(best, cur[p.length])
            prev = cur
        }
        return best
    }

    /** What one read says about one phrase. Only meaningful for a read that is [OcrStatus.OK]. */
    fun find(anchor: VisualAnchor, read: VisualRead): VisualFind {
        val p = normalize(anchor.text)
        if (p.length < VisualAnchor.MIN_CHARS) return VisualFind.UNCERTAIN
        var uncertain = false
        for (line in read.lines) {
            val l = normalize(line.text)
            if (l.isEmpty()) continue
            var from = 0
            var found = false
            while (true) {
                val i = l.indexOf(p, from)
                if (i < 0) break
                found = true
                if (boundedAt(l, i, p.length)) {
                    if (line.confidence >= anchor.minConfidence) return VisualFind.FOUND
                    uncertain = true // right words, doubtful reading
                } else {
                    uncertain = true // inside a longer word
                }
                from = i + 1
            }
            // Near miss: one slip in a longer phrase looks like a smudged read of it, never a sure one.
            if (!found && p.length >= 5 && nearestDistance(p, l) <= 1) uncertain = true
        }
        return if (uncertain) VisualFind.UNCERTAIN else VisualFind.ABSENT
    }

    /** Why a read cannot be used for the screen in [snap] (null when it can). */
    fun staleReason(read: VisualRead, snap: ScreenSnapshot): String? = when {
        read.pkg == null || read.pkg != snap.pkg -> "הקריאה החזותית היא של אפליקציה אחרת"
        read.activity != snap.activity -> "הקריאה החזותית היא של מסך אחר"
        read.generation != snap.screenGeneration -> "המסך השתנה (חלון, גלילה או פעולה) מאז הצילום"
        read.screenWidth != snap.screenWidth || read.screenHeight != snap.screenHeight -> "גודל המסך השתנה (סיבוב) מאז הצילום"
        snap.capturedAtMs - read.capturedAtMs !in 0..MAX_AGE_MS -> "הקריאה החזותית ישנה"
        else -> null
    }

    /**
     * Combines every visual anchor of a signature with the current read. All anchors must be found; any doubt is
     * doubt. Returns the outcome and a short Hebrew reason.
     */
    fun evaluate(anchors: List<VisualAnchor>, read: VisualRead?, snap: ScreenSnapshot): Pair<VisualOutcome, String> {
        if (read == null) return VisualOutcome.WAITING to "טרם בוצעה קריאה חזותית של המסך"
        staleReason(read, snap)?.let { return VisualOutcome.STALE to it }
        if (read.status != OcrStatus.OK) {
            val why = when (read.status) {
                OcrStatus.BLANK_IMAGE -> "התמונה ריקה או חסומה (ייתכן חלון מוגן)"
                OcrStatus.NO_IMAGE -> "לא ניתן היה לצלם את המסך"
                else -> "זיהוי הטקסט נכשל"
            }
            return VisualOutcome.UNAVAILABLE to (why + if (read.detail.isNotBlank()) ": ${read.detail}" else "")
        }
        var uncertain = false
        var absent = false
        for (a in anchors) when (find(a, read)) {
            VisualFind.FOUND -> Unit
            VisualFind.UNCERTAIN -> uncertain = true
            VisualFind.ABSENT -> absent = true
        }
        return when {
            absent -> VisualOutcome.ABSENT to "הטקסט לא נמצא בקריאה"
            uncertain -> VisualOutcome.UNCERTAIN to "נראה טקסט דומה אך לא בביטחון מספיק (חלקי, מטושטש או ביטחון נמוך)"
            else -> VisualOutcome.FOUND to "הטקסט נקרא בביטחון על המסך הנוכחי"
        }
    }

    /** True for a picture that carries no information: a protected window comes back black or flat. */
    fun looksBlank(luma: IntArray): Boolean {
        if (luma.isEmpty()) return true
        val mean = luma.average()
        var v = 0.0
        for (x in luma) v += (x - mean) * (x - mean)
        return Math.sqrt(v / luma.size) < BLANK_STDDEV
    }

    const val BLANK_STDDEV = 3.0
}
