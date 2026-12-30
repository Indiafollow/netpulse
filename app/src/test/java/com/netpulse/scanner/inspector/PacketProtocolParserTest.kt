package com.netpulse.scanner.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PacketProtocolParserTest {

    @Test
    fun ipv4UdpRoundTripAndValidChecksum() {
        val payload = "hello-netpulse".toByteArray(Charsets.US_ASCII)
        val pkt = PacketProtocolParser.buildIpv4UdpPacket(
            srcIp = "10.0.0.2",
            srcPort = 54321,
            dstIp = "8.8.8.8",
            dstPort = 9000,
            payload = payload
        )

        // Valid IPv4 header checksum evaluates to 0 across the 20-byte header
        assertEquals(0, PacketProtocolParser.ipChecksum(pkt, 0, 20))

        val parsed = PacketProtocolParser.parseIpv4Packet(pkt)
        assertNotNull(parsed)
        parsed!!
        assertEquals(PacketProtocol.UDP, parsed.protocol)
        assertEquals("10.0.0.2", parsed.srcIp)
        assertEquals(54321, parsed.srcPort)
        assertEquals("8.8.8.8", parsed.dstIp)
        assertEquals(9000, parsed.dstPort)
        assertEquals(payload.size, parsed.payloadLength)
        assertEquals(pkt.size, parsed.totalLength)
    }

    @Test
    fun ipv4TcpFlagsAndSeqAckRoundTrip() {
        val pkt = PacketProtocolParser.buildIpv4TcpPacket(
            srcIp = "10.0.0.2",
            srcPort = 45000,
            dstIp = "93.184.216.34",
            dstPort = 443,
            seq = 0x12345678L,
            ack = 0x89ABCDEFL,
            flags = 0x12 // SYN | ACK
        )
        assertEquals(0, PacketProtocolParser.ipChecksum(pkt, 0, 20))

        val parsed = PacketProtocolParser.parseIpv4Packet(pkt)
        assertNotNull(parsed)
        parsed!!
        assertEquals(PacketProtocol.TLS, parsed.protocol)
        assertEquals(0x12345678L, parsed.tcpSeq)
        assertEquals(0x89ABCDEFL, parsed.tcpAck)
        assertEquals("SYN,ACK", parsed.tcpFlagsLabel)
        assertEquals(0, parsed.payloadLength)
    }

    @Test
    fun dnsQueryAndCompressedAnswerParsing() {
        val dnsOut = ByteArrayOutputStream()
        // Header (12 bytes): ID=0x1234, flags=0x8180, QDCOUNT=1, ANCOUNT=1, NSCOUNT=0, ARCOUNT=0
        dnsOut.write(byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00))
        // Question: example.com, QTYPE=A(1), QCLASS=IN(1)
        dnsOut.write(byteArrayOf(7)); dnsOut.write("example".toByteArray(Charsets.US_ASCII))
        dnsOut.write(byteArrayOf(3)); dnsOut.write("com".toByteArray(Charsets.US_ASCII))
        dnsOut.write(byteArrayOf(0x00, 0x00, 0x01, 0x00, 0x01))
        // Answer: compressed pointer 0xC0 0x0C -> offset 12, TYPE=A(1), CLASS=IN(1), TTL=60, RDLEN=4, IP=93.184.216.34
        dnsOut.write(
            byteArrayOf(
                0xC0.toByte(), 0x0C,
                0x00, 0x01, 0x00, 0x01,
                0x00, 0x00, 0x00, 0x3C,
                0x00, 0x04,
                93.toByte(), 184.toByte(), 216.toByte(), 34.toByte()
            )
        )
        val dnsBytes = dnsOut.toByteArray()
        val pkt = PacketProtocolParser.buildIpv4UdpPacket("8.8.8.8", 53, "10.0.0.2", 50000, dnsBytes)
        val parsed = PacketProtocolParser.parseIpv4Packet(pkt)

        assertNotNull(parsed)
        parsed!!
        assertEquals(PacketProtocol.DNS, parsed.protocol)
        assertEquals("example.com", parsed.dnsQuery)
        assertEquals(listOf("93.184.216.34"), parsed.dnsAnswers)
    }

    @Test
    fun tlsClientHelloExtractsExactSni() {
        val host = "api.netpulse.test"
        val hostBytes = host.toByteArray(Charsets.US_ASCII)

        // server_name extension
        val sniListLen = 1 + 2 + hostBytes.size
        val sniExtBody = ByteArrayOutputStream().apply {
            write((sniListLen ushr 8) and 0xFF); write(sniListLen and 0xFF)
            write(0x00) // host_name
            write((hostBytes.size ushr 8) and 0xFF); write(hostBytes.size and 0xFF)
            write(hostBytes)
        }.toByteArray()

        val extensions = ByteArrayOutputStream().apply {
            write(0x00); write(0x00) // extension type = server_name
            write((sniExtBody.size ushr 8) and 0xFF); write(sniExtBody.size and 0xFF)
            write(sniExtBody)
        }.toByteArray()

        val clientHelloBody = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x03, 0x03)) // TLS 1.2 legacy version
            write(ByteArray(32))           // random
            write(0x00)                    // session_id length = 0
            write(byteArrayOf(0x00, 0x02, 0x13, 0x01)) // 1 cipher suite
            write(byteArrayOf(0x01, 0x00)) // compression methods
            write((extensions.size ushr 8) and 0xFF); write(extensions.size and 0xFF)
            write(extensions)
        }.toByteArray()

        val handshake = ByteArrayOutputStream().apply {
            write(0x01) // ClientHello
            write((clientHelloBody.size ushr 16) and 0xFF)
            write((clientHelloBody.size ushr 8) and 0xFF)
            write(clientHelloBody.size and 0xFF)
            write(clientHelloBody)
        }.toByteArray()

        val tlsRecord = ByteArrayOutputStream().apply {
            write(0x16) // Handshake
            write(byteArrayOf(0x03, 0x01)) // TLS 1.0 record version
            write((handshake.size ushr 8) and 0xFF); write(handshake.size and 0xFF)
            write(handshake)
        }.toByteArray()

        val pkt = PacketProtocolParser.buildIpv4TcpPacket(
            srcIp = "10.0.0.2",
            srcPort = 51111,
            dstIp = "1.1.1.1",
            dstPort = 443,
            seq = 1L,
            ack = 1L,
            flags = 0x18,
            payload = tlsRecord
        )
        val parsed = PacketProtocolParser.parseIpv4Packet(pkt)
        assertNotNull(parsed)
        parsed!!
        assertEquals(PacketProtocol.TLS, parsed.protocol)
        assertEquals(host, parsed.tlsSni)
        assertTrue(parsed.summary.contains(host))
    }

    @Test
    fun httpPreviewAndHexDumpAndPcapHeader() {
        val httpReq = "GET /status HTTP/1.1\r\nHost: router.local\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        val pkt = PacketProtocolParser.buildIpv4TcpPacket(
            srcIp = "10.0.0.2",
            srcPort = 49999,
            dstIp = "192.168.1.1",
            dstPort = 80,
            seq = 10L,
            ack = 20L,
            flags = 0x18,
            payload = httpReq
        )
        val parsed = PacketProtocolParser.parseIpv4Packet(pkt)
        assertNotNull(parsed)
        parsed!!
        assertEquals(PacketProtocol.HTTP, parsed.protocol)
        assertTrue(parsed.httpPreview!!.startsWith("GET /status HTTP/1.1"))

        val dump = PacketProtocolParser.hexAsciiDump(httpReq)
        assertTrue(dump.startsWith("0000  47 45 54 20"))
        assertTrue(dump.contains("GET /status"))

        val header = PacketProtocolParser.pcapGlobalHeader()
        assertEquals(24, header.size)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xa1b2c3d4.toInt(), bb.int)
        assertEquals(2.toShort(), bb.short)
        assertEquals(4.toShort(), bb.short)
        bb.int // thiszone
        bb.int // sigfigs
        assertEquals(65535, bb.int)
        assertEquals(101, bb.int) // LINKTYPE_RAW (IPv4)
    }
}
