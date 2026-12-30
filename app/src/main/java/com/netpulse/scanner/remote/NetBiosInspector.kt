package com.netpulse.scanner.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

data class NetBiosNameRecord(
    val name: String,
    val suffixHex: String,
    val typeLabel: String,
    val isGroup: Boolean
)

data class NetBiosReport(
    val host: String,
    val macAddress: String?,
    val names: List<NetBiosNameRecord>
)

/**
 * Pure-Kotlin NetBIOS Node Status (NBSTAT) Inspector (UDP 137).
 * Equivalent to `nbtstat -A <ip>` on Windows — works without login and often exposes
 * the real Windows adapter MAC address even when Android 11+ hides ARP.
 */
object NetBiosInspector {

    suspend fun query(host: String): Result<NetBiosReport> = withContext(Dispatchers.IO) {
        runCatching {
            val packet = byteArrayOf(
                0x80.toByte(), 0x13, // Transaction ID
                0x00, 0x00,          // Flags (query)
                0x00, 0x01,          // QDCOUNT = 1
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x20,                // Length 32
                0x43, 0x4B,          // '*' encoded
                0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
                0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
                0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
                0x00,
                0x00, 0x21,          // QTYPE = NBSTAT
                0x00, 0x01           // QCLASS = IN
            )

            DatagramSocket().use { sock ->
                sock.soTimeout = 2500
                val addr = InetAddress.getByName(host.trim())
                sock.send(DatagramPacket(packet, packet.size, addr, 137))
                val buf = ByteArray(1024)
                val resp = DatagramPacket(buf, buf.size)
                sock.receive(resp)
                parseNbstatResponse(host.trim(), resp.data, resp.length)
            }
        }
    }

    internal fun parseNbstatResponse(host: String, data: ByteArray, length: Int): NetBiosReport {
        if (length < 57) error("NetBIOS response too short ($length bytes)")
        val numNames = data[56].toInt() and 0xFF
        val names = mutableListOf<NetBiosNameRecord>()
        var pos = 57
        for (i in 0 until numNames) {
            if (pos + 18 > length) break
            val rawName = String(data, pos, 15, Charsets.US_ASCII).trim()
            val suffix = data[pos + 15].toInt() and 0xFF
            val flags = ((data[pos + 16].toInt() and 0xFF) shl 8) or (data[pos + 17].toInt() and 0xFF)
            val isGroup = (flags and 0x8000) != 0
            names.add(
                NetBiosNameRecord(
                    name = rawName,
                    suffixHex = "%02X".format(suffix),
                    typeLabel = describeSuffix(suffix, isGroup),
                    isGroup = isGroup
                )
            )
            pos += 18
        }
        val mac = if (pos + 6 <= length) {
            val bytes = data.copyOfRange(pos, pos + 6)
            if (bytes.any { it != 0.toByte() }) {
                bytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
            } else null
        } else null

        return NetBiosReport(host = host, macAddress = mac, names = names)
    }

    private fun describeSuffix(suffix: Int, isGroup: Boolean): String = when {
        suffix == 0x00 && isGroup -> "Domain / Workgroup"
        suffix == 0x00 -> "Workstation Service"
        suffix == 0x20 -> "File Server (SMB)"
        suffix == 0x03 -> "Messenger Service"
        suffix == 0x1B -> "Domain Master Browser"
        suffix == 0x1C -> "Domain Controllers"
        suffix == 0x1D -> "Local Master Browser"
        suffix == 0x1E -> "Browser Service Elections"
        else -> "Service <${"%02X".format(suffix)}>"
    }
}
