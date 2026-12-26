package app.magen.lock.core

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Public/private pairing between the restricted phone ("child") and the partner's phone ("parent").
 * The parent holds the ECDSA P-256 private key (Android Keystore, never leaves that phone) and signs each approval.
 * The child phone stores the PUBLIC key only: reading it (or the whole app data) lets nobody approve anything.
 * Everything here is pure JVM and testable; Keystore access lives in `ParentKeys`.
 */
object Pairing {
    /** What a parent may approve. Never more than an hour per approval. */
    val ALLOWED_MINUTES = listOf(10, 15, 30, 60)

    // X.509 SubjectPublicKeyInfo header of an uncompressed P-256 point; the code carries only the 65-byte point.
    private val SPKI_HEADER = hex("3059301306072a8648ce3d020106082a8648ce3d030107034200")
    private const val POINT_BYTES = 65

    fun hex(s: String): ByteArray {
        require(s.length % 2 == 0) { "odd length" }
        return ByteArray(s.length / 2) { ((Character.digit(s[2 * it], 16) shl 4) or Character.digit(s[2 * it + 1], 16)).also { v -> require(v >= 0) { "not hex" } }.toByte() }
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** The pairing code for a public key given in X.509 form (what `PublicKey.encoded` returns). */
    fun publicCode(x509: ByteArray): String {
        require(x509.size == SPKI_HEADER.size + POINT_BYTES && x509.copyOfRange(0, SPKI_HEADER.size).contentEquals(SPKI_HEADER)) { "not a P-256 key" }
        return hex(x509.copyOfRange(SPKI_HEADER.size, x509.size))
    }

    fun parsePublic(code: String): PublicKey? = try {
        val c = code.filter { !it.isWhitespace() }.lowercase()
        if (c.length != POINT_BYTES * 2 || !c.startsWith("04")) null
        else KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(SPKI_HEADER + hex(c))).takeIf { onCurve(it) }
    } catch (e: Exception) { null }

    /** The JDK does not check that a decoded point is on the curve; an invalid point must not become a trusted key. */
    private fun onCurve(k: PublicKey): Boolean {
        val pk = k as? java.security.interfaces.ECPublicKey ?: return false
        val p = (pk.params.curve.field as? java.security.spec.ECFieldFp)?.p ?: return false
        val x = pk.w.affineX; val y = pk.w.affineY
        if (x.signum() < 0 || y.signum() < 0 || x >= p || y >= p) return false
        return y.multiply(y).subtract(x.multiply(x).multiply(x).add(pk.params.curve.a.multiply(x)).add(pk.params.curve.b)).mod(p).signum() == 0
    }

    fun normalize(code: String): String? = parsePublic(code)?.let { code.filter { c -> !c.isWhitespace() }.lowercase() }

    /**
     * The short code both phones show during pairing (12 digits, `dddd-dddd-dddd`). It is derived from the partner's
     * public key only, so if the key was swapped on the way the two screens show different codes. It is a comparison
     * aid for people who are together, not a secret.
     */
    fun sas(code: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest(("MAGEN-SAS1|" + code.filter { !it.isWhitespace() }.lowercase()).toByteArray())
        val n = java.math.BigInteger(1, h.copyOf(8)).mod(java.math.BigInteger.TEN.pow(12)).toString().padStart(12, '0')
        return n.chunked(4).joinToString("-")
    }

    fun sameSas(a: String, b: String) = a.filter { it.isDigit() } == b.filter { it.isDigit() } && a.count { it.isDigit() } == 12

    /** Short identifier of a pairing, sent with every request so the parent knows which key to use. */
    fun kid(code: String): String = hex(MessageDigest.getInstance("SHA-256").digest(code.filter { !it.isWhitespace() }.lowercase().toByteArray())).take(10)

    /** The exact text that is signed: it names the pairing, the request, the app, the rule and the approved minutes. */
    fun message(kid: String, id: String, pkg: String, source: BlockSource, minutes: Int): String = "MAGEN2|$kid|$id|$pkg|${source.name}|$minutes"

    fun sign(key: PrivateKey, message: String): String =
        hex(Signature.getInstance("SHA256withECDSA").run { initSign(key); update(message.toByteArray()); sign() })

    fun verify(code: String, message: String, signatureHex: String): Boolean = try {
        val pub = parsePublic(code) ?: return false
        Signature.getInstance("SHA256withECDSA").run { initVerify(pub); update(message.toByteArray()); verify(hex(signatureHex.filter { !it.isWhitespace() }.lowercase())) }
    } catch (e: Exception) { false }

    // ---- texts that travel between the phones (none of them is secret) -----------------------------------

    fun pairText(code: String) = "קוד צימוד של מגן (ציבורי, לא סודי):\nMAGEN-PAIR2 $code"
    fun parsePair(text: String): String? = Regex("MAGEN-PAIR2\\s+([0-9a-fA-F\\s]{130,})").find(text)?.groupValues?.get(1)?.let { normalize(it.trim()) }
        ?: normalize(text.trim())

    class Req(val kid: String, val id: String, val minutes: Int, val source: BlockSource, val pkg: String)

    fun requestText(label: String, why: String, r: Req) =
        "בקשת אישור במגן: $label, חסימה: $why, ${r.minutes} דקות.\nMAGEN-REQ2 ${r.kid} ${r.id} ${r.minutes} ${r.source.name} ${r.pkg}"

    fun parseRequest(text: String): Req? {
        val m = Regex("MAGEN-REQ2\\s+([0-9a-f]{10})\\s+(\\d{12})\\s+(\\d{1,3})\\s+([A-Z_]+)\\s+([A-Za-z0-9._]+)").find(text) ?: return null
        val src = runCatching { BlockSource.valueOf(m.groupValues[4]) }.getOrNull() ?: return null
        return Req(m.groupValues[1], m.groupValues[2], m.groupValues[3].toInt(), src, m.groupValues[5])
    }

    fun approvalText(id: String, minutes: Int, signatureHex: String) = "אישור מגן:\nMAGEN-OK2 $id $minutes $signatureHex"

    class Approval(val id: String, val minutes: Int, val signature: String)

    fun parseApproval(text: String): Approval? {
        val m = Regex("MAGEN-OK2\\s+(\\d{12})\\s+(\\d{1,3})\\s+([0-9a-fA-F\\s]{16,})").find(text) ?: return null
        return Approval(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].filter { !it.isWhitespace() }.lowercase())
    }

    // ---- upgrade of an old shared-secret pairing -----------------------------------------------------------

    private fun tag(secret: String, code: String): String {
        val key = SecretKeySpec(secret.replace("-", "").uppercase().toByteArray(), "HmacSHA256")
        return hex(Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal("upgrade|${code.lowercase()}".toByteArray()))
    }

    /** The partner proves it knows the old secret while handing over the new public key. */
    fun upgradeText(oldSecret: String, code: String) = "שדרוג צימוד במגן (ציבורי):\nMAGEN-UPG2 $code ${tag(oldSecret, code)}"

    /** The public code inside an upgrade text, when its tag matches [oldSecret]. */
    fun parseUpgrade(text: String, oldSecret: String): String? {
        val m = Regex("MAGEN-UPG2\\s+([0-9a-fA-F]{130})\\s+([0-9a-fA-F]{64})").find(text) ?: return null
        val code = normalize(m.groupValues[1]) ?: return null
        return code.takeIf { MessageDigest.isEqual(tag(oldSecret, code).toByteArray(), m.groupValues[2].lowercase().toByteArray()) }
    }
}
