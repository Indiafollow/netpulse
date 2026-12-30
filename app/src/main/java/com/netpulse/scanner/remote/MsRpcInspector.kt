package com.netpulse.scanner.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket

data class MsRpcReport(
    val host: String,
    val port: Int,
    val rpcVersion: String,
    val bindAccepted: Boolean,
    val secondaryEndpoint: String?,
    val detail: String
)

/**
 * Pure-Kotlin read-only DCE/RPC Endpoint Mapper (EPM) Bind probe (TCP 135).
 * Identifies Windows RPC version, EPM availability, and secondary endpoint address.
 */
object MsRpcInspector {

    // Standard DCE/RPC Bind PDU targeting EPM UUID (e1af8308-5d1f-11c9-91a4-08002b14a0fa v3.0)
    // with NDR transfer syntax (8a885d04-1ceb-11c9-9fe8-08002b104860 v2.0).
    private val epmBindPdu = byteArrayOf(
        0x05, 0x00, 0x0B, 0x03, // ver 5.0, BIND (11), PFC_FIRST|PFC_LAST (0x03)
        0x10, 0x00, 0x00, 0x00, // little-endian NDR
        0x48, 0x00, 0x00, 0x00, // frag_length = 72, auth_length = 0
        0x01, 0x00, 0x00, 0x00, // call_id = 1
        0xB8.toByte(), 0x10, 0xB8.toByte(), 0x10, // max_xmit=4280, max_recv=4280
        0x00, 0x00, 0x00, 0x00, // assoc_group = 0
        0x01, 0x00, 0x00, 0x00, // num_ctx_items = 1
        0x00, 0x00, 0x01, 0x00, // ctx_id = 0, num_trans_items = 1
        // EPM UUID: e1af8308-5d1f-11c9-91a4-08002b14a0fa (v3.0)
        0x08, 0x83.toByte(), 0xAF.toByte(), 0xE1.toByte(),
        0x1F, 0x5D, 0xC9.toByte(), 0x11,
        0x91.toByte(), 0xA4.toByte(), 0x08, 0x00, 0x2B, 0x14, 0xA0.toByte(), 0xFA.toByte(),
        0x03, 0x00, 0x00, 0x00,
        // NDR Transfer Syntax: 8a885d04-1ceb-11c9-9fe8-08002b104860 (v2.0)
        0x04, 0x5D, 0x88.toByte(), 0x8A.toByte(),
        0xEB.toByte(), 0x1C, 0xC9.toByte(), 0x11,
        0x9F.toByte(), 0xE8.toByte(), 0x08, 0x00, 0x2B, 0x10, 0x48, 0x60,
        0x02, 0x00, 0x00, 0x00
    )

    suspend fun probe(host: String, port: Int = 135): Result<MsRpcReport> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.soTimeout = 3500
                s.connect(InetSocketAddress(host.trim(), port), 2500)
                s.getOutputStream().apply {
                    write(epmBindPdu)
                    flush()
                }
                val inp = DataInputStream(s.getInputStream())
                val hdr = ByteArray(16)
                inp.readFully(hdr)
                val major = hdr[0].toInt() and 0xFF
                val minor = hdr[1].toInt() and 0xFF
                val pduType = hdr[2].toInt() and 0xFF
                val fragLen = (hdr[8].toInt() and 0xFF) or ((hdr[9].toInt() and 0xFF) shl 8)
                val bodyLen = (fragLen - 16).coerceIn(0, 4096)
                val body = ByteArray(bodyLen)
                if (bodyLen > 0) inp.readFully(body)

                val accepted = pduType == 12 // BIND_ACK
                var secondary: String? = null
                if (accepted && body.size >= 12) {
                    val secLen = (body[8].toInt() and 0xFF) or ((body[9].toInt() and 0xFF) shl 8)
                    if (secLen > 1 && 10 + secLen <= body.size) {
                        secondary = String(body, 10, secLen - 1, Charsets.US_ASCII).trim()
                    }
                }
                val detail = when (pduType) {
                    12 -> "Windows DCE/RPC Endpoint Mapper responded to BindAck (NDR v2.0 accepted). Port 135 is used for Windows RPC service discovery (WMI, Task Scheduler, EventLog, DCOM)."
                    13 -> "RPC Bind NAK (rejected by host policy)."
                    else -> "Unexpected RPC PDU type: $pduType"
                }
                MsRpcReport(
                    host = host.trim(),
                    port = port,
                    rpcVersion = "DCE/RPC $major.$minor",
                    bindAccepted = accepted,
                    secondaryEndpoint = secondary,
                    detail = detail
                )
            }
        }
    }
}
