package app.magen.lock.core

/**
 * Matching of a keyword against the texts of a Settings screen (stage 9.4, issue #8).
 *
 * The default is "contains": the keyword "נקודה חמה" matches the title "הגדרות נקודה חמה ניידת". Pure Kotlin, no Android.
 * Used only for the user's own keywords and the built-in category keywords. The self-protection and installer checks
 * (admin pages, unknown sources, Magen's own names, the accessibility page) deliberately do NOT use it.
 *
 * Rules:
 *  - both sides are normalised ([normalize]);
 *  - a keyword shorter than [MIN_CONTAINS_LENGTH] after normalising matches only a text equal to it (the old behaviour);
 *  - there are no hard word boundaries, so Hebrew prefixes work ("ונקודה חמה", "בנקודה חמה"), but a match must still be
 *    a whole word with at most [MAX_AFFIX] Hebrew letters around it (prefix letters only from [PREFIXES]); a Latin keyword
 *    must be a whole word. So "ads" does not match "Downloads" and "שיר" does not match "שירותי".
 */
object KeywordMatch {
    const val MIN_CONTAINS_LENGTH = 3
    const val MAX_AFFIX = 2
    private const val PREFIXES = "והבכלמש"

    private val BIDI_AND_SPACES = Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069\\u00a0\\u200b\\u2007\\u202f]")
    private val NIQQUD = Regex("[\\u0591-\\u05bd\\u05bf\\u05c1\\u05c2\\u05c4\\u05c5\\u05c7]")
    private val JOINING_DASH = Regex("[\\u2010\\u2011\\u2012\\u2013\\u2014\\u2212\\u05be-]")
    private val DROPPED = Regex("['\"\\u05f3\\u05f4\\u2018\\u2019\\u201c\\u201d\\u00b4`]")
    private val NOT_TEXT = Regex("[^\\p{L}\\p{N}\\s]")
    private val SPACES = Regex("\\s+")

    fun normalize(s: String): String =
        s.lowercase()
            .replace(BIDI_AND_SPACES, " ")
            .replace(NIQQUD, "")
            .replace(JOINING_DASH, "")
            .replace(DROPPED, "")
            .replace(NOT_TEXT, " ")
            .replace(SPACES, " ")
            .trim()

    /** True when [keyword] is too short for "contains" and is therefore compared to the whole text only. */
    fun isShort(keyword: String): Boolean = normalize(keyword).length < MIN_CONTAINS_LENGTH

    fun matches(keyword: String, text: String): Boolean = matchesNormalized(normalize(keyword), normalize(text))

    fun matchesAny(keyword: String, texts: Collection<String>): Boolean {
        val k = normalize(keyword)
        if (k.isEmpty()) return false
        return texts.any { matchesNormalized(k, normalize(it)) }
    }

    private fun matchesNormalized(k: String, t: String): Boolean {
        if (k.isEmpty() || t.isEmpty()) return false
        if (t == k) return true
        if (k.length < MIN_CONTAINS_LENGTH) return false
        if (containsBounded(t, k)) return true
        // "wi fi" typed by a person against the title "Wi‑Fi" (joined by the dash), and the reverse.
        val kc = k.replace(" ", "")
        if (kc != k && kc.length >= MIN_CONTAINS_LENGTH && containsBounded(t, kc)) return true
        return false
    }

    private fun isHebrew(c: Char) = c in '\u05d0'..'\u05ea'

    private fun containsBounded(t: String, k: String): Boolean {
        var from = 0
        while (true) {
            val i = t.indexOf(k, from)
            if (i < 0) return false
            if (leftOk(t, i, k.first()) && rightOk(t, i + k.length, k.last())) return true
            from = i + 1
        }
    }

    private fun leftOk(t: String, i: Int, first: Char): Boolean {
        if (i == 0 || t[i - 1] == ' ') return true
        if (!isHebrew(first)) return false
        var j = i
        while (j > 0 && t[j - 1] != ' ') j--
        val run = t.substring(j, i)
        return run.length <= MAX_AFFIX && run.all { it in PREFIXES }
    }

    private fun rightOk(t: String, end: Int, last: Char): Boolean {
        if (end == t.length || t[end] == ' ') return true
        if (!isHebrew(last)) return false
        var j = end
        while (j < t.length && t[j] != ' ') j++
        val run = t.substring(end, j)
        return run.length <= MAX_AFFIX && run.all { isHebrew(it) }
    }
}
