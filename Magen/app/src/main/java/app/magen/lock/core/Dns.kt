package app.magen.lock.core

/** The question of a standard DNS query: the name (lower-case, no trailing dot), the record type and the class. */
class DnsQuestion(val name: String, val type: Int, val cls: Int, internal val end: Int)

/**
 * Just enough DNS to decide about a query and to answer it locally: parse the one question of a standard query and
 * build an error answer (name does not exist, server failure). Pure Kotlin so it is tested on the JVM. Anything the
 * parser does not clearly understand is rejected (null), never guessed.
 */
object Dns {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val TYPE_HTTPS = 65

    const val RCODE_NOERROR = 0
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3

    private const val MAX_NAME = 253

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    /** The question of a standard, single-question query that is not a response; otherwise null. */
    fun parseQuery(p: ByteArray, len: Int = p.size): DnsQuestion? {
        if (len < 12 || len > p.size) return null
        val flags = u16(p, 2)
        if ((flags shr 15) and 1 != 0) return null          // a response, not a query
        if ((flags shr 11) and 0xF != 0) return null        // only the standard QUERY opcode
        if (u16(p, 4) != 1) return null                     // exactly one question
        var i = 12
        val sb = StringBuilder()
        while (true) {
            if (i >= len) return null
            val l = p[i].toInt() and 0xFF
            i++
            if (l == 0) break
            if (l and 0xC0 != 0 || l > 63) return null      // no compression in a question; no oversize label
            if (i + l > len) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 0 until l) {
                var c = p[i + k].toInt() and 0xFF
                if (c in 'A'.code..'Z'.code) c += 32
                sb.append(c.toChar())
            }
            i += l
            if (sb.length > MAX_NAME) return null
        }
        if (i + 4 > len) return null
        return DnsQuestion(sb.toString(), u16(p, i), u16(p, i + 2), i + 4)
    }

    /** An answer without records: the same id and question, flagged as a response with [rcode]. */
    fun reply(query: ByteArray, q: DnsQuestion, rcode: Int): ByteArray {
        val out = ByteArray(q.end)
        System.arraycopy(query, 0, out, 0, q.end)
        val rd = (u16(query, 2) shr 8) and 1
        val opcode = (u16(query, 2) shr 11) and 0xF
        val flags = (1 shl 15) or (opcode shl 11) or (rd shl 8) or (1 shl 7) or (rcode and 0xF)
        out[2] = (flags shr 8).toByte(); out[3] = flags.toByte()
        out[4] = 0; out[5] = 1                               // one question
        for (k in 6..11) out[k] = 0                          // no answers, authority or additional records
        return out
    }

    fun rcodeOf(resp: ByteArray): Int = if (resp.size >= 4) resp[3].toInt() and 0xF else -1
    fun idOf(p: ByteArray): Int = if (p.size >= 2) u16(p, 0) else -1
    fun isResponse(p: ByteArray): Boolean = p.size >= 4 && (p[2].toInt() and 0x80) != 0
    fun isTruncated(resp: ByteArray): Boolean = resp.size >= 4 && (resp[2].toInt() and 0x02) != 0
}
