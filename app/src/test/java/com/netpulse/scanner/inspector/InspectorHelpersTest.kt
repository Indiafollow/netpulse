package com.netpulse.scanner.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectorHelpersTest {

    @Test
    fun normalizesIpv4MappedAndLoopbackAddresses() {
        assertEquals("192.168.1.25", InspectorHelpers.normalizeClientIp("::ffff:192.168.1.25"))
        assertEquals("192.168.1.25", InspectorHelpers.normalizeClientIp("::FFFF:192.168.1.25"))
        assertEquals("127.0.0.1", InspectorHelpers.normalizeClientIp("::1"))
        assertEquals("127.0.0.1", InspectorHelpers.normalizeClientIp("0:0:0:0:0:0:0:1"))
        assertEquals("127.0.0.1", InspectorHelpers.normalizeClientIp(""))
        assertEquals("127.0.0.1", InspectorHelpers.normalizeClientIp(null))
        assertEquals("10.0.0.5", InspectorHelpers.normalizeClientIp(" 10.0.0.5 "))
    }

    @Test
    fun summarizeSitesGroupsByHostAndFiltersByClientIp() {
        val txs = listOf(
            HttpTransaction(
                id = "1",
                timestampMs = 1000L,
                method = "GET",
                scheme = "http",
                host = "Example.com",
                port = 80,
                path = "/",
                url = "http://Example.com/",
                sizeBytes = 500L,
                clientIp = "::ffff:192.168.1.10"
            ),
            HttpTransaction(
                id = "2",
                timestampMs = 2000L,
                method = "GET",
                scheme = "https",
                host = "example.com",
                port = 443,
                path = "/api",
                url = "https://example.com/api",
                sizeBytes = 1500L,
                isDecryptedHttps = true,
                clientIp = "192.168.1.10"
            ),
            HttpTransaction(
                id = "3",
                timestampMs = 3000L,
                method = "POST",
                scheme = "https",
                host = "other.test",
                port = 443,
                path = "/login",
                url = "https://other.test/login",
                sizeBytes = 700L,
                clientIp = "192.168.1.20"
            )
        )

        val allSites = InspectorHelpers.summarizeSites(txs)
        assertEquals(2, allSites.size)
        assertEquals("other.test", allSites[0].host) // newest first
        assertEquals("Example.com", allSites[1].host)
        assertEquals(2, allSites[1].hitCount)
        assertEquals(2000L, allSites[1].totalBytes)
        assertTrue(allSites[1].hasHttps)
        assertTrue(allSites[1].hasDecrypted)
        assertEquals(setOf("192.168.1.10"), allSites[1].clients)

        val device10Sites = InspectorHelpers.summarizeSites(txs, "192.168.1.10")
        assertEquals(1, device10Sites.size)
        assertEquals(2, device10Sites[0].hitCount)
    }

    @Test
    fun decodesGzipDeflateChunkedAndLabelsZstdCleanly() {
        val sampleJson = """{"ok":true,"msg":"hello-netpulse"}"""

        // Gzip
        val gzOut = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(gzOut).use { it.write(sampleJson.toByteArray(Charsets.UTF_8)) }
        assertEquals(
            sampleJson,
            LocalHttpProxyServer.decodeHttpBodyPreview(gzOut.toByteArray(), mapOf("Content-Encoding" to "gzip"))
        )

        // Deflate
        val defOut = java.io.ByteArrayOutputStream()
        java.util.zip.DeflaterOutputStream(defOut).use { it.write(sampleJson.toByteArray(Charsets.UTF_8)) }
        assertEquals(
            sampleJson,
            LocalHttpProxyServer.decodeHttpBodyPreview(defOut.toByteArray(), mapOf("Content-Encoding" to "deflate"))
        )

        // Chunked
        val part1 = "hello "
        val part2 = "world"
        val chunked = "${Integer.toHexString(part1.length)}\r\n$part1\r\n${Integer.toHexString(part2.length)}\r\n$part2\r\n0\r\n\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        assertEquals(
            "hello world",
            LocalHttpProxyServer.decodeHttpBodyPreview(chunked, mapOf("Transfer-Encoding" to "chunked"))
        )

        // Zstd magic (0x28 0xB5 0x2F 0xFD — exact bytes seen in Cloudflare screenshot!)
        val zstdBytes = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(), 0x58, 0x35, 0x00, 0x00)
        val zstdLabel = LocalHttpProxyServer.decodeHttpBodyPreview(zstdBytes, emptyMap())
        assertTrue(zstdLabel.contains("zstd", ignoreCase = true))
        assertTrue(zstdLabel.contains("Accept-Encoding", ignoreCase = true))
    }
}
