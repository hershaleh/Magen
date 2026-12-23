package app.magen.lock.core

/** A UDP datagram taken out of an IP packet. */
class UdpDatagram(val v6: Boolean, val src: ByteArray, val dst: ByteArray, val srcPort: Int, val dstPort: Int, val payload: ByteArray)

/** What a packet read from the tunnel turned out to be. Anything but [UDP] is not handled by the DNS filter. */
enum class PacketKind { UDP, NOT_UDP, FRAGMENT, V6_EXTENSION_HEADER, MALFORMED }

class ParsedPacket(val kind: PacketKind, val udp: UdpDatagram? = null)

/**
 * IPv4 and IPv6 packets, only as far as needed to read a UDP datagram and to build the UDP answer to it. Checksums are
 * computed for the answers (mandatory for IPv6). Fragments and IPv6 extension headers are reported, not guessed at.
 */
object IpPackets {
    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    private fun put16(b: ByteArray, i: Int, v: Int) { b[i] = (v shr 8).toByte(); b[i + 1] = v.toByte() }

    fun parse(buf: ByteArray, len: Int): ParsedPacket {
        if (len < 20 || len > buf.size) return ParsedPacket(PacketKind.MALFORMED)
        return when ((buf[0].toInt() and 0xFF) shr 4) {
            4 -> parseV4(buf, len)
            6 -> parseV6(buf, len)
            else -> ParsedPacket(PacketKind.MALFORMED)
        }
    }

    private fun parseV4(b: ByteArray, len: Int): ParsedPacket {
        val ihl = (b[0].toInt() and 0x0F) * 4
        val total = u16(b, 2)
        if (ihl < 20 || total < ihl || total > len) return ParsedPacket(PacketKind.MALFORMED)
        if (u16(b, 6) and 0x3FFF != 0) return ParsedPacket(PacketKind.FRAGMENT)
        if ((b[9].toInt() and 0xFF) != 17) return ParsedPacket(PacketKind.NOT_UDP)
        return udpAt(b, ihl, total, false, b.copyOfRange(12, 16), b.copyOfRange(16, 20))
    }

    private fun parseV6(b: ByteArray, len: Int): ParsedPacket {
        if (len < 40) return ParsedPacket(PacketKind.MALFORMED)
        val payload = u16(b, 4)
        if (40 + payload > len) return ParsedPacket(PacketKind.MALFORMED)
        return when (b[6].toInt() and 0xFF) {
            17 -> udpAt(b, 40, 40 + payload, true, b.copyOfRange(8, 24), b.copyOfRange(24, 40))
            0, 43, 44, 60, 51, 50 -> ParsedPacket(PacketKind.V6_EXTENSION_HEADER)
            else -> ParsedPacket(PacketKind.NOT_UDP)
        }
    }

    private fun udpAt(b: ByteArray, off: Int, end: Int, v6: Boolean, src: ByteArray, dst: ByteArray): ParsedPacket {
        if (end - off < 8) return ParsedPacket(PacketKind.MALFORMED)
        val ulen = u16(b, off + 4)
        if (ulen < 8 || off + ulen > end) return ParsedPacket(PacketKind.MALFORMED)
        return ParsedPacket(PacketKind.UDP, UdpDatagram(v6, src, dst, u16(b, off), u16(b, off + 2), b.copyOfRange(off + 8, off + ulen)))
    }

    /** One UDP datagram as a complete IP packet (IPv4 or IPv6 by [v6]); addresses are 4 or 16 bytes. */
    fun buildUdp(v6: Boolean, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray): ByteArray {
        val udpLen = 8 + payload.size
        val hdr = if (v6) 40 else 20
        val p = ByteArray(hdr + udpLen)
        if (v6) {
            p[0] = 0x60
            put16(p, 4, udpLen); p[6] = 17; p[7] = 64
            System.arraycopy(src, 0, p, 8, 16); System.arraycopy(dst, 0, p, 24, 16)
        } else {
            p[0] = 0x45
            put16(p, 2, hdr + udpLen); put16(p, 6, 0x4000); p[8] = 64; p[9] = 17
            System.arraycopy(src, 0, p, 12, 4); System.arraycopy(dst, 0, p, 16, 4)
            put16(p, 10, checksum(p, 0, 20, 0))
        }
        put16(p, hdr, srcPort); put16(p, hdr + 2, dstPort); put16(p, hdr + 4, udpLen)
        System.arraycopy(payload, 0, p, hdr + 8, payload.size)
        var pseudo = 0L
        for (i in src.indices step 2) pseudo += u16(src, i)
        for (i in dst.indices step 2) pseudo += u16(dst, i)
        pseudo += 17 + udpLen
        var c = checksum(p, hdr, udpLen, pseudo)
        if (c == 0) c = 0xFFFF
        put16(p, hdr + 6, c)
        return p
    }

    /** The Internet checksum of [len] bytes from [off] plus an already summed [seed]. */
    fun checksum(b: ByteArray, off: Int, len: Int, seed: Long): Int {
        var sum = seed
        var i = off
        val end = off + len
        while (i + 1 < end) { sum += u16(b, i); i += 2 }
        if (i < end) sum += (b[i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    /** True when the checksums of [p] (IPv4 header and UDP, or IPv6 UDP) verify. Used by the tests. */
    fun verifies(p: ByteArray): Boolean {
        val v6 = (p[0].toInt() and 0xFF) shr 4 == 6
        val hdr = if (v6) 40 else 20
        if (!v6 && checksum(p, 0, 20, 0) != 0) return false
        val udpLen = u16(p, hdr + 4)
        var pseudo = 0L
        val (so, al) = if (v6) 8 to 16 else 12 to 4
        for (i in 0 until al step 2) { pseudo += u16(p, so + i); pseudo += u16(p, so + al + i) }
        pseudo += 17 + udpLen
        return checksum(p, hdr, udpLen, pseudo) == 0
    }
}
