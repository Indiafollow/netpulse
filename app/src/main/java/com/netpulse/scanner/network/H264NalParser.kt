package com.netpulse.scanner.network

import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin Annex-B H.264 NAL unit stream parser (zero Android dependencies, JVM-testable).
 *
 * Handles:
 * - Both 3-byte (00 00 01) and 4-byte (00 00 00 01) Annex-B start codes
 * - Arbitrary TCP / ADB packet chunk boundaries (including start codes split across reads)
 * - Leading non-H.264 diagnostic text emitted by `screenrecord` before the first start code
 * - Trailing flush when a stream ends
 */
class H264NalParser(private val maxBufferBytes: Int = 2 * 1024 * 1024) {
    private val buffer = ByteArrayOutputStream(128 * 1024)
    private val preambleText = StringBuilder()
    private var seenStartCode = false

    val leadingText: String
        get() = preambleText.toString().trim()

    fun reset() {
        buffer.reset()
        preambleText.setLength(0)
        seenStartCode = false
    }

    /**
     * Appends raw bytes from an ADB `A_WRTE` packet and returns all complete Annex-B NAL units
     * (each including its leading start code). The trailing incomplete NAL remains buffered.
     */
    fun push(chunk: ByteArray): List<ByteArray> {
        if (chunk.isEmpty()) return emptyList()
        buffer.write(chunk)

        val data = buffer.toByteArray()
        val starts = findStartCodes(data)

        if (!seenStartCode) {
            if (starts.isEmpty()) {
                // Capture possible plain-text error output from screenrecord while waiting
                capturePreambleIfPrintable(data)
                if (data.size > 64 * 1024) {
                    // Keep last 4 bytes in case a start code spans across this boundary
                    buffer.reset()
                    buffer.write(data, data.size - 4, 4)
                }
                return emptyList()
            } else {
                val firstStart = starts[0]
                if (firstStart > 0) {
                    capturePreambleIfPrintable(data.copyOfRange(0, firstStart))
                }
                seenStartCode = true
            }
        }

        if (starts.isEmpty()) {
            if (data.size > maxBufferBytes) {
                buffer.reset()
            }
            return emptyList()
        }

        if (starts.size == 1) {
            val first = starts[0]
            if (first > 0) {
                buffer.reset()
                buffer.write(data, first, data.size - first)
            } else if (data.size > maxBufferBytes) {
                buffer.reset()
            }
            return emptyList()
        }

        val complete = ArrayList<ByteArray>(starts.size - 1)
        for (i in 0 until starts.size - 1) {
            val from = starts[i]
            val to = starts[i + 1]
            if (to > from) {
                complete.add(data.copyOfRange(from, to))
            }
        }
        val tailStart = starts.last()
        buffer.reset()
        buffer.write(data, tailStart, data.size - tailStart)
        return complete
    }

    /**
     * Drains the final buffered NAL unit when the underlying stream ends cleanly.
     */
    fun flush(): ByteArray? {
        if (!seenStartCode || buffer.size() <= 4) {
            buffer.reset()
            return null
        }
        val data = buffer.toByteArray()
        val starts = findStartCodes(data)
        buffer.reset()
        return if (starts.isNotEmpty()) {
            val from = starts[0]
            if (data.size > from + 3) data.copyOfRange(from, data.size) else null
        } else null
    }

    private fun capturePreambleIfPrintable(bytes: ByteArray) {
        if (preambleText.length >= 600) return
        val limit = minOf(bytes.size, 600 - preambleText.length)
        var printable = 0
        for (i in 0 until limit) {
            val v = bytes[i].toInt() and 0xFF
            if (v in 32..126 || v == 10 || v == 13 || v == 9) printable++
        }
        if (limit > 0 && printable >= limit * 0.7) {
            preambleText.append(String(bytes, 0, limit, Charsets.UTF_8))
        }
    }

    companion object {
        fun findStartCodes(data: ByteArray): List<Int> {
            val starts = ArrayList<Int>()
            var i = 0
            val n = data.size
            while (i <= n - 3) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    if (i <= n - 4 && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                        starts.add(i)
                        i += 4
                        continue
                    } else if (data[i + 2] == 1.toByte()) {
                        starts.add(i)
                        i += 3
                        continue
                    }
                }
                i++
            }
            return starts
        }

        fun getNalType(nal: ByteArray): Int {
            val offset = when {
                nal.size > 4 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 0.toByte() && nal[3] == 1.toByte() -> 4
                nal.size > 3 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 1.toByte() -> 3
                else -> return -1
            }
            return nal[offset].toInt() and 0x1F
        }

        /**
         * Ensures a NAL unit has a 4-byte Annex-B start code (`00 00 00 01`), preferred by Android MediaCodec csd-0/csd-1.
         */
        fun ensureFourByteStartCode(nal: ByteArray): ByteArray {
            if (nal.size > 4 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 0.toByte() && nal[3] == 1.toByte()) {
                return nal
            }
            if (nal.size > 3 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 1.toByte()) {
                val out = ByteArray(nal.size + 1)
                out[0] = 0; out[1] = 0; out[2] = 0; out[3] = 1
                System.arraycopy(nal, 3, out, 4, nal.size - 3)
                return out
            }
            return nal
        }
    }
}
