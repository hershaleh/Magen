package app.magen.lock.core

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Remote approval of "more time" without a server. The person and the partner share a secret once (the pairing
 * code). A request carries a one-time number; the partner's Magen turns the request into a six-digit answer with
 * the same secret, and only that answer unlocks the extra time. A request can be answered once.
 */
object Accountability {
    private val rnd = SecureRandom()

    /** Legacy (shared-secret) pairing: no new codes are created any more; kept only to read what older versions made. */
    fun newSecret(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..16).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("").chunked(4).joinToString("-")
    }

    /** Id of a request in the public-key protocol: 12 digits, one use. */
    fun newRequestId(): String = (100_000_000_000L + (rnd.nextLong() and Long.MAX_VALUE) % 900_000_000_000L).toString()

    fun newNonce(): String = (10_000_000 + rnd.nextInt(90_000_000)).toString()

    class Request(val nonce: String, val pkgLabel: String, val minutes: Int)

    /** The text sent to the partner; the line starting with MAGEN carries the data. */
    fun requestText(r: Request): String =
        "בקשת זמן נוסף במגן: ${r.pkgLabel}, ${r.minutes} דקות.\nMAGEN-REQ ${r.nonce} ${r.minutes}"

    fun parseRequest(text: String): Request? {
        val m = Regex("MAGEN-REQ\\s+(\\d{8})\\s+(\\d{1,3})").find(text) ?: return null
        return Request(m.groupValues[1], "", m.groupValues[2].toInt())
    }

    fun answer(secret: String, nonce: String, minutes: Int): String {
        val key = SecretKeySpec(secret.replace("-", "").uppercase().toByteArray(), "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256").apply { init(key) }
        val h = mac.doFinal("$nonce|$minutes".toByteArray())
        val n = ((h[0].toInt() and 0x7f) shl 24 or (h[1].toInt() and 0xff shl 16) or (h[2].toInt() and 0xff shl 8) or (h[3].toInt() and 0xff)) % 1_000_000
        return n.toString().padStart(6, '0')
    }

    fun verify(secret: String, nonce: String, minutes: Int, given: String, usedNonces: Set<String>): Boolean {
        if (nonce in usedNonces) return false
        val expected = answer(secret, nonce, minutes)
        return java.security.MessageDigest.isEqual(expected.toByteArray(), given.trim().toByteArray())
    }

    /** A short report of the week for the partner. */
    fun reportText(name: String, summary: List<Pair<String, String>>): String =
        buildString {
            append("דוח מגן").append(if (name.isNotBlank()) " – $name" else "").append('\n')
            summary.forEach { (k, v) -> append("• ").append(k).append(": ").append(v).append('\n') }
        }.trim()
}
