package com.netpulse.scanner.inspector

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin packet parser, Wireshark-style Hex/ASCII dumper, checksum calculator,
 * and standard PCAP writer (linktype 101 = Raw IPv4). Zero Android dependencies — JVM testable.
 */
object PacketProtocolParser {

    data class ParsedIpv4(
        val ihlBytes: Int,
        val totalLength: Int,
        val protocolNum: Int,
        val srcIp: String,
        val dstIp: String,
        val srcPort: Int,
        val dstPort: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
        val tcpSeq: Long = 0L,
        val tcpAck: Long = 0L,
        val tcpFlagsByte: Int = 0,
        val tcpFlagsLabel: String = "",
        val protocol: PacketProtocol,
        val summary: String,
        val dnsQuery: String? = null,
        val dnsAnswers: List<String> = emptyList(),
        val tlsSni: String? = null,
        val httpPreview: String? = null
    )

    fun parseIpv4Packet(raw: ByteArray, length: Int = raw.size): ParsedIpv4? {
        if (length < 20) return null
        val version = (raw[0].toInt() and 0xF0) ushr 4
        if (version != 4) return null
        val ihl = (raw[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl) return null
        val totalLen = minOf(u16(raw, 2), length)
        val protoNum = raw[9].toInt() and 0xFF
        val srcIp = formatIp(raw, 12)
        val dstIp = formatIp(raw, 16)

        var srcPort = 0
        var dstPort = 0
        var payloadOff = ihl
        var tcpSeq = 0L
        var tcpAck = 0L
        var tcpFlagsByte = 0
        var flagsLabel = ""

        when (protoNum) {
            6 -> { // TCP
                if (totalLen < ihl + 20) return null
                srcPort = u16(raw, ihl)
                dstPort = u16(raw, ihl + 2)
                tcpSeq = u32(raw, ihl + 4)
                tcpAck = u32(raw, ihl + 8)
                val dataOff = ((raw[ihl + 12].toInt() and 0xF0) ushr 4) * 4
                tcpFlagsByte = raw[ihl + 13].toInt() and 0xFF
                flagsLabel = buildTcpFlagsLabel(tcpFlagsByte)
                payloadOff = (ihl + maxOf(20, dataOff)).coerceAtMost(totalLen)
            }
            17 -> { // UDP
                if (totalLen < ihl + 8) return null
                srcPort = u16(raw, ihl)
                dstPort = u16(raw, ihl + 2)
                payloadOff = (ihl + 8).coerceAtMost(totalLen)
            }
        }

        val payloadLen = (totalLen - payloadOff).coerceAtLeast(0)
        var dnsQuery: String? = null
        var dnsAnswers: List<String> = emptyList()
        var tlsSni: String? = null
        var httpPreview: String? = null

        val protocol: PacketProtocol
        val summary: String

        when {
            protoNum == 1 -> {
                protocol = PacketProtocol.ICMP
                val icmpType = if (totalLen > ihl) raw[ihl].toInt() and 0xFF else -1
                summary = when (icmpType) {
                    8 -> "ICMP Echo Request"
                    0 -> "ICMP Echo Reply"
                    else -> "ICMP type=$icmpType"
                }
            }
            protoNum == 17 && (srcPort == 53 || dstPort == 53) && payloadLen >= 12 -> {
                protocol = PacketProtocol.DNS
                val dns = parseDns(raw, payloadOff, payloadLen)
                dnsQuery = dns.first
                dnsAnswers = dns.second
                summary = if (dnsAnswers.isNotEmpty()) {
                    "DNS Answer: ${dnsQuery ?: "?"} → ${dnsAnswers.take(3).joinToString(", ")}"
                } else {
                    "DNS Query: ${dnsQuery ?: "?"}"
                }
            }
            protoNum == 6 && payloadLen > 0 -> {
                val sni = parseTlsClientHelloSni(raw, payloadOff, payloadLen)
                val http = if (sni == null) parseHttpPreview(raw, payloadOff, payloadLen) else null
                when {
                    sni != null -> {
                        protocol = PacketProtocol.TLS
                        tlsSni = sni
                        summary = "TLS ClientHello · SNI: $sni"
                    }
                    http != null -> {
                        protocol = PacketProtocol.HTTP
                        httpPreview = http
                        summary = http.lineSequence().firstOrNull()?.take(80) ?: "HTTP payload"
                    }
                    dstPort == 443 || srcPort == 443 -> {
                        protocol = PacketProtocol.TLS
                        summary = "TLS [$flagsLabel] $payloadLen B"
                    }
                    else -> {
                        protocol = PacketProtocol.TCP
                        summary = "TCP [$flagsLabel] len=$payloadLen"
                    }
                }
            }
            protoNum == 6 -> {
                protocol = if (dstPort == 443 || srcPort == 443) PacketProtocol.TLS else PacketProtocol.TCP
                summary = "${protocol.label} [$flagsLabel] seq=${tcpSeq and 0xFFFF}"
            }
            protoNum == 17 -> {
                protocol = PacketProtocol.UDP
                summary = "UDP len=$payloadLen"
            }
            else -> {
                protocol = PacketProtocol.OTHER
                summary = "IP proto=$protoNum len=$totalLen"
            }
        }

        return ParsedIpv4(
            ihlBytes = ihl,
            totalLength = totalLen,
            protocolNum = protoNum,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            payloadOffset = payloadOff,
            payloadLength = payloadLen,
            tcpSeq = tcpSeq,
            tcpAck = tcpAck,
            tcpFlagsByte = tcpFlagsByte,
            tcpFlagsLabel = flagsLabel,
            protocol = protocol,
            summary = summary,
            dnsQuery = dnsQuery,
            dnsAnswers = dnsAnswers,
            tlsSni = tlsSni,
            httpPreview = httpPreview
        )
    }

    fun parseDns(data: ByteArray, offset: Int, length: Int): Pair<String?, List<String>> {
        if (length < 12) return null to emptyList()
        val end = offset + length
        val qdCount = u16(data, offset + 4)
        val anCount = u16(data, offset + 6)
        var pos = offset + 12
        var queryName: String? = null

        if (qdCount > 0) {
            val (name, nextPos) = readDnsName(data, pos, offset, end)
            queryName = name
            pos = nextPos + 4 // skip QTYPE + QCLASS
        }

        val answers = mutableListOf<String>()
        for (i in 0 until anCount.coerceAtMost(8)) {
            if (pos + 12 > end) break
            val (_, nextPos) = readDnsName(data, pos, offset, end)
            pos = nextPos
            if (pos + 10 > end) break
            val type = u16(data, pos)
            val rdLen = u16(data, pos + 8)
            pos += 10
            if (type == 1 && rdLen == 4 && pos + 4 <= end) {
                answers.add(formatIp(data, pos))
            }
            pos += rdLen
        }
        return queryName to answers.distinct()
    }

    private fun readDnsName(data: ByteArray, startPos: Int, dnsBase: Int, limit: Int): Pair<String?, Int> {
        val parts = mutableListOf<String>()
        var pos = startPos
        var jumped = false
        var endPos = startPos
        var safety = 0
        while (pos < limit && safety++ < 64) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endPos = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= limit) break
                val ptr = ((len and 0x3F) shl 8) or (data[pos + 1].toInt() and 0xFF)
                if (!jumped) endPos = pos + 2
                pos = dnsBase + ptr
                jumped = true
            } else {
                pos++
                if (pos + len > limit) break
                parts.add(String(data, pos, len, Charsets.US_ASCII))
                pos += len
                if (!jumped) endPos = pos
            }
        }
        val name = parts.joinToString(".").takeIf { it.isNotBlank() }
        return name to endPos
    }

    /**
     * Extracts exact SNI hostname from a TLS ClientHello record without decrypting anything.
     */
    fun parseTlsClientHelloSni(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 43) return null
        val end = offset + length
        // TLS Handshake record (0x16), major version 3 (0x03), ClientHello (0x01)
        if ((data[offset].toInt() and 0xFF) != 0x16) return null
        if ((data[offset + 1].toInt() and 0xFF) != 0x03) return null
        if ((data[offset + 5].toInt() and 0xFF) != 0x01) return null

        var pos = offset + 5 + 4 + 2 + 32 // record hdr(5) + handshake hdr(4) + client_version(2) + random(32)
        if (pos >= end) return null

        // Session ID
        val sidLen = data[pos].toInt() and 0xFF
        pos += 1 + sidLen
        if (pos + 2 > end) return null

        // Cipher Suites
        val csLen = u16(data, pos)
        pos += 2 + csLen
        if (pos + 1 > end) return null

        // Compression Methods
        val cmLen = data[pos].toInt() and 0xFF
        pos += 1 + cmLen
        if (pos + 2 > end) return null

        // Extensions
        val extTotal = u16(data, pos)
        pos += 2
        val extEnd = (pos + extTotal).coerceAtMost(end)
        while (pos + 4 <= extEnd) {
            val extType = u16(data, pos)
            val extLen = u16(data, pos + 2)
            pos += 4
            if (extType == 0x0000 && pos + 5 <= extEnd) { // server_name extension
                val listLen = u16(data, pos)
                var sPos = pos + 2
                val listEnd = (sPos + listLen).coerceAtMost(extEnd)
                while (sPos + 3 <= listEnd) {
                    val nameType = data[sPos].toInt() and 0xFF
                    val nameLen = u16(data, sPos + 1)
                    sPos += 3
                    if (nameType == 0 && sPos + nameLen <= listEnd && nameLen in 1..253) {
                        val host = String(data, sPos, nameLen, Charsets.US_ASCII)
                        if (host.all { it.code in 33..126 }) return host
                    }
                    sPos += nameLen
                }
            }
            pos += extLen
        }
        return null
    }

    fun parseHttpPreview(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 10) return null
        val sample = String(data, offset, minOf(length, 512), Charsets.ISO_8859_1)
        val prefixes = listOf("GET ", "POST ", "PUT ", "DELETE ", "PATCH ", "HEAD ", "OPTIONS ", "HTTP/1.")
        return if (prefixes.any { sample.startsWith(it) }) sample.take(400) else null
    }

    fun hexAsciiDump(bytes: ByteArray, maxBytes: Int = 512): String {
        val len = minOf(bytes.size, maxBytes)
        val sb = StringBuilder()
        var i = 0
        while (i < len) {
            sb.append("%04X  ".format(i))
            for (j in 0 until 16) {
                if (i + j < len) sb.append("%02X ".format(bytes[i + j].toInt() and 0xFF))
                else sb.append("   ")
                if (j == 7) sb.append(' ')
            }
            sb.append(" ")
            for (j in 0 until 16) {
                if (i + j < len) {
                    val c = bytes[i + j].toInt() and 0xFF
                    sb.append(if (c in 32..126) c.toChar() else '.')
                }
            }
            sb.append('\n')
            i += 16
        }
        if (bytes.size > maxBytes) {
            sb.append("... (${bytes.size - maxBytes} more bytes truncated)")
        }
        return sb.toString().trimEnd()
    }

    // Standard PCAP file header (magic 0xa1b2c3d4, v2.4, snaplen 65535, linktype 101 = LINKTYPE_RAW IPv4)
    fun pcapGlobalHeader(): ByteArray {
        return ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0xa1b2c3d4.toInt())
            putShort(2) // major
            putShort(4) // minor
            putInt(0)   // thiszone
            putInt(0)   // sigfigs
            putInt(65535) // snaplen
            putInt(101) // LINKTYPE_RAW (IPv4)
        }.array()
    }

    fun pcapPacketRecord(timestampMs: Long, ipv4Packet: ByteArray): ByteArray {
        val sec = (timestampMs / 1000L).toInt()
        val usec = ((timestampMs % 1000L) * 1000L).toInt()
        return ByteBuffer.allocate(16 + ipv4Packet.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(sec)
            putInt(usec)
            putInt(ipv4Packet.size)
            putInt(ipv4Packet.size)
            put(ipv4Packet)
        }.array()
    }

    fun buildIpv4UdpPacket(
        srcIp: String,
        srcPort: Int,
        dstIp: String,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val totalLen = 20 + 8 + payload.size
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45.toByte() // IPv4, IHL=5
        putU16(pkt, 2, totalLen)
        pkt[8] = 64.toByte() // TTL
        pkt[9] = 17.toByte() // UDP
        putIp(pkt, 12, srcIp)
        putIp(pkt, 16, dstIp)
        putU16(pkt, 10, ipChecksum(pkt, 0, 20))

        // UDP Header
        putU16(pkt, 20, srcPort)
        putU16(pkt, 22, dstPort)
        putU16(pkt, 24, 8 + payload.size)
        System.arraycopy(payload, 0, pkt, 28, payload.size)
        putU16(pkt, 26, transportChecksum(pkt, 20, 8 + payload.size, 17, srcIp, dstIp))
        return pkt
    }

    fun buildIpv4TcpPacket(
        srcIp: String,
        srcPort: Int,
        dstIp: String,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0),
        window: Int = 65535
    ): ByteArray {
        val totalLen = 20 + 20 + payload.size
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45.toByte()
        putU16(pkt, 2, totalLen)
        pkt[8] = 64.toByte()
        pkt[9] = 6.toByte() // TCP
        putIp(pkt, 12, srcIp)
        putIp(pkt, 16, dstIp)
        putU16(pkt, 10, ipChecksum(pkt, 0, 20))

        putU16(pkt, 20, srcPort)
        putU16(pkt, 22, dstPort)
        putU32(pkt, 24, seq)
        putU32(pkt, 28, ack)
        pkt[32] = 0x50.toByte() // data offset 5 (20 bytes)
        pkt[33] = flags.toByte()
        putU16(pkt, 34, window)
        if (payload.isNotEmpty()) System.arraycopy(payload, 0, pkt, 40, payload.size)
        putU16(pkt, 36, transportChecksum(pkt, 20, 20 + payload.size, 6, srcIp, dstIp))
        return pkt
    }

    private fun buildTcpFlagsLabel(flags: Int): String {
        val parts = mutableListOf<String>()
        if (flags and 0x02 != 0) parts.add("SYN")
        if (flags and 0x10 != 0) parts.add("ACK")
        if (flags and 0x08 != 0) parts.add("PSH")
        if (flags and 0x01 != 0) parts.add("FIN")
        if (flags and 0x04 != 0) parts.add("RST")
        return if (parts.isEmpty()) "NONE" else parts.joinToString(",")
    }

    fun ipChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += u16(data, i)
            i += 2
        }
        if (i < end) sum += (data[i].toInt() and 0xFF) shl 8
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    private fun transportChecksum(
        pkt: ByteArray,
        offset: Int,
        length: Int,
        proto: Int,
        srcIp: String,
        dstIp: String
    ): Int {
        var sum = 0
        srcIp.split(".").forEachIndexed { idx, s ->
            val v = s.toIntOrNull() ?: 0
            sum += if (idx % 2 == 0) v shl 8 else v
        }
        dstIp.split(".").forEachIndexed { idx, s ->
            val v = s.toIntOrNull() ?: 0
            sum += if (idx % 2 == 0) v shl 8 else v
        }
        sum += proto
        sum += length
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += u16(pkt, i)
            i += 2
        }
        if (i < end) sum += (pkt[i].toInt() and 0xFF) shl 8
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    private fun u16(data: ByteArray, pos: Int): Int =
        ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)

    private fun u32(data: ByteArray, pos: Int): Long =
        ((data[pos].toLong() and 0xFF) shl 24) or
            ((data[pos + 1].toLong() and 0xFF) shl 16) or
            ((data[pos + 2].toLong() and 0xFF) shl 8) or
            (data[pos + 3].toLong() and 0xFF)

    private fun putU16(data: ByteArray, pos: Int, value: Int) {
        data[pos] = ((value ushr 8) and 0xFF).toByte()
        data[pos + 1] = (value and 0xFF).toByte()
    }

    private fun putU32(data: ByteArray, pos: Int, value: Long) {
        data[pos] = ((value ushr 24) and 0xFF).toByte()
        data[pos + 1] = ((value ushr 16) and 0xFF).toByte()
        data[pos + 2] = ((value ushr 8) and 0xFF).toByte()
        data[pos + 3] = (value and 0xFF).toByte()
    }

    private fun putIp(data: ByteArray, pos: Int, ip: String) {
        val parts = ip.split(".")
        for (i in 0..3) data[pos + i] = (parts.getOrNull(i)?.toIntOrNull() ?: 0).toByte()
    }

    private fun formatIp(data: ByteArray, pos: Int): String =
        "${data[pos].toInt() and 0xFF}.${data[pos + 1].toInt() and 0xFF}.${data[pos + 2].toInt() and 0xFF}.${data[pos + 3].toInt() and 0xFF}"
}
