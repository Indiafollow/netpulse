package com.netpulse.scanner.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class RemoteClientsTest {

    @Test
    fun parsesMySqlInitialHandshakeAndComputesNativeScramble() {
        val bos = ByteArrayOutputStream()
        bos.write(10) // protocol version
        bos.write("8.0.36-MariaDB".toByteArray(Charsets.UTF_8)); bos.write(0)
        bos.write(byteArrayOf(0x05, 0x00, 0x00, 0x00)) // thread_id = 5
        bos.write("12345678".toByteArray(Charsets.ISO_8859_1)) // salt1 (8 bytes)
        bos.write(0) // filler
        bos.write(byteArrayOf(0xFF.toByte(), 0xFF.toByte())) // cap low (includes SSL 0x0800 & SECURE_CONN 0x8000)
        bos.write(33) // charset
        bos.write(byteArrayOf(0x02, 0x00)) // status
        bos.write(byteArrayOf(0x0F, 0x00)) // cap high (includes CLIENT_PLUGIN_AUTH 0x00080000)
        bos.write(21) // auth_plugin_data_len
        repeat(10) { bos.write(0) } // reserved
        bos.write("abcdefghijkl".toByteArray(Charsets.ISO_8859_1)); bos.write(0) // salt2 (12 + NUL = 13)
        bos.write("mysql_native_password".toByteArray(Charsets.UTF_8)); bos.write(0)

        val banner = MySqlClient.parseInitialHandshake(bos.toByteArray())
        assertEquals(10, banner.protocolVersion)
        assertEquals("8.0.36-MariaDB", banner.serverVersion)
        assertEquals(5L, banner.threadId)
        assertEquals("mysql_native_password", banner.authPlugin)
        assertTrue(banner.supportsSsl)
        assertEquals(20, banner.salt.size)

        val emptyScramble = MySqlClient.nativePasswordScramble("", banner.salt)
        assertEquals(0, emptyScramble.size)
        val nonEmpty = MySqlClient.nativePasswordScramble("secret123", banner.salt)
        assertEquals(20, nonEmpty.size)
    }

    @Test
    fun parsesNetBiosNbstatNameTableAndMac() {
        val buf = ByteArray(57 + 18 * 2 + 6)
        buf[56] = 2 // 2 names
        // Entry 0: WELCOME-PC <20> UNIQUE
        System.arraycopy("WELCOME-PC     ".toByteArray(Charsets.US_ASCII), 0, buf, 57, 15)
        buf[57 + 15] = 0x20
        buf[57 + 16] = 0x04 // unique
        // Entry 1: WORKGROUP <00> GROUP
        System.arraycopy("WORKGROUP      ".toByteArray(Charsets.US_ASCII), 0, buf, 57 + 18, 15)
        buf[57 + 18 + 15] = 0x00
        buf[57 + 18 + 16] = 0x84.toByte() // group bit 0x8000
        // MAC: AA:BB:CC:11:22:33
        val macOff = 57 + 36
        val macBytes = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0x11, 0x22, 0x33)
        System.arraycopy(macBytes, 0, buf, macOff, 6)

        val report = NetBiosInspector.parseNbstatResponse("10.192.182.214", buf, buf.size)
        assertEquals("AA:BB:CC:11:22:33", report.macAddress)
        assertEquals(2, report.names.size)
        assertEquals("WELCOME-PC", report.names[0].name)
        assertEquals("20", report.names[0].suffixHex)
        assertFalse(report.names[0].isGroup)
        assertEquals("File Server (SMB)", report.names[0].typeLabel)
        assertEquals("WORKGROUP", report.names[1].name)
        assertTrue(report.names[1].isGroup)
    }

    @Test
    fun parsesRdpNegotiationResponses() {
        val nlaBody = ByteArray(15)
        nlaBody[7] = 0x02 // TYPE_RDP_NEG_RSP
        nlaBody[11] = 0x02 // PROTOCOL_HYBRID / NLA
        val (nlaLabel, nlaOn, _) = RdpInspector.parseNegResponse(nlaBody)
        assertTrue(nlaLabel.contains("NLA"))
        assertTrue(nlaOn)

        val tlsBody = ByteArray(15)
        tlsBody[7] = 0x02
        tlsBody[11] = 0x01 // PROTOCOL_SSL only
        val (tlsLabel, tlsNla, _) = RdpInspector.parseNegResponse(tlsBody)
        assertTrue(tlsLabel.contains("TLS"))
        assertFalse(tlsNla)

        val failBody = ByteArray(15)
        failBody[7] = 0x03 // RDP_NEG_FAILURE
        failBody[11] = 0x05 // HYBRID_REQUIRED_BY_SERVER
        val (failLabel, _, _) = RdpInspector.parseNegResponse(failBody)
        assertTrue(failLabel.contains("code 5"))
    }
}
