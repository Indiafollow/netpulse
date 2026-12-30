package com.netpulse.scanner.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class H264NalParserTest {

    @Test
    fun parsesMixedStartCodesAcrossSplitTcpChunks() {
        val parser = H264NalParser()
        val sps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1E)
        val pps = byteArrayOf(0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte())
        val idr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), 0x01, 0x02)
        val pFrame = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x01)

        val stream = sps + pps + idr + pFrame
        val emitted = mutableListOf<ByteArray>()

        // Feed in awkward 3-byte chunks to split every start code boundary!
        var idx = 0
        while (idx < stream.size) {
            val end = minOf(idx + 3, stream.size)
            emitted.addAll(parser.push(stream.copyOfRange(idx, end)))
            idx = end
        }
        val tail = parser.flush()
        assertNotNull(tail)
        emitted.add(tail!!)

        assertEquals(4, emitted.size)
        assertEquals(7, H264NalParser.getNalType(emitted[0])) // SPS
        assertEquals(8, H264NalParser.getNalType(emitted[1])) // PPS
        assertEquals(5, H264NalParser.getNalType(emitted[2])) // IDR
        assertEquals(1, H264NalParser.getNalType(emitted[3])) // Non-IDR

        // Verify 3-byte PPS normalizes cleanly to 4-byte Annex-B start code for MediaCodec
        val normPps = H264NalParser.ensureFourByteStartCode(emitted[1])
        assertEquals(0.toByte(), normPps[0])
        assertEquals(0.toByte(), normPps[1])
        assertEquals(0.toByte(), normPps[2])
        assertEquals(1.toByte(), normPps[3])
        assertEquals(8, H264NalParser.getNalType(normPps))
    }

    @Test
    fun capturesLeadingScreenrecordErrorTextBeforeStartCode() {
        val parser = H264NalParser()
        val errBytes = "ERROR: unable to create encoder\n".toByteArray(Charsets.UTF_8)
        val emitted = parser.push(errBytes)
        assertTrue(emitted.isEmpty())
        assertTrue(parser.leadingText.contains("unable to create encoder"))

        // Subsequent real H.264 stream still parses cleanly after text preamble!
        val sps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x1F)
        val pps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C)
        val units = parser.push(sps + pps)
        assertEquals(1, units.size)
        assertEquals(7, H264NalParser.getNalType(units[0]))
        val last = parser.flush()
        assertNotNull(last)
        assertEquals(8, H264NalParser.getNalType(last!!))
    }

    @Test
    fun handlesLeadingErrorOnlyWithoutCrashing() {
        val parser = H264NalParser()
        parser.push("Permission denied\n".toByteArray(Charsets.UTF_8))
        assertEquals("Permission denied", parser.leadingText)
        assertEquals(null, parser.flush())
    }
}
