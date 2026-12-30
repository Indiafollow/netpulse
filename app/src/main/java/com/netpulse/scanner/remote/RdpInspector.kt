package com.netpulse.scanner.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class RdpReport(
    val host: String,
    val port: Int,
    val negotiatedProtocol: String,
    val nlaRequired: Boolean,
    val tlsProtocol: String? = null,
    val tlsCipher: String? = null,
    val certSubject: String? = null,
    val certIssuer: String? = null,
    val certDaysLeft: Long? = null,
    val detail: String
)

/**
 * Pure-Kotlin RDP (TCP 3389) X.224 / NLA / TLS Certificate Inspector + .rdp file generator.
 * Note: Full graphical RDP screen rendering requires native FreeRDP C/NDK binaries
 * (not published on Maven Central). NetPulse inspects the real RDP protocol & cert,
 * then lets you open a pre-filled `.rdp` session in one tap.
 */
object RdpInspector {

    // TPKT + X.224 Connection Request with RDP Negotiation Request (PROTOCOL_SSL | PROTOCOL_HYBRID)
    private val x224NegReq = byteArrayOf(
        0x03, 0x00, 0x00, 0x13, // TPKT len = 19
        0x0E, 0xE0.toByte(),    // X.224 CR
        0x00, 0x00, 0x00, 0x00, 0x00,
        0x01, 0x00,             // TYPE_RDP_NEG_REQ
        0x08, 0x00,             // length = 8
        0x03, 0x00, 0x00, 0x00  // PROTOCOL_SSL (0x01) | PROTOCOL_HYBRID / NLA (0x02)
    )

    suspend fun probe(host: String, port: Int = 3389): Result<RdpReport> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { sock ->
                sock.soTimeout = 4500
                sock.connect(InetSocketAddress(host.trim(), port), 3000)
                sock.getOutputStream().apply {
                    write(x224NegReq)
                    flush()
                }
                val inp = DataInputStream(sock.getInputStream())
                val tpkt = ByteArray(4)
                inp.readFully(tpkt)
                val totalLen = ((tpkt[2].toInt() and 0xFF) shl 8) or (tpkt[3].toInt() and 0xFF)
                val remLen = (totalLen - 4).coerceIn(0, 256)
                val body = ByteArray(remLen)
                inp.readFully(body)

                val (negLabel, isNla, detail) = parseNegResponse(body)

                var tlsProto: String? = null
                var tlsCipher: String? = null
                var certSubj: String? = null
                var certIssuer: String? = null
                var daysLeft: Long? = null

                // Upgrade to TLS if SSL or NLA/Hybrid accepted
                if (negLabel.contains("TLS") || negLabel.contains("NLA")) {
                    runCatching {
                        val tm = arrayOf<TrustManager>(object : X509TrustManager {
                            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                        })
                        val ctx = SSLContext.getInstance("TLS").apply { init(null, tm, SecureRandom()) }
                        val ssl = (ctx.socketFactory.createSocket(sock, host, port, true) as SSLSocket).apply {
                            soTimeout = 4000
                            startHandshake()
                        }
                        val session = ssl.session
                        tlsProto = session.protocol
                        tlsCipher = session.cipherSuite
                        val cert = session.peerCertificates.firstOrNull() as? X509Certificate
                        certSubj = cert?.subjectX500Principal?.name?.take(90)
                        certIssuer = cert?.issuerX500Principal?.name?.take(90)
                        daysLeft = cert?.notAfter?.let { TimeUnit.MILLISECONDS.toDays(it.time - System.currentTimeMillis()) }
                    }
                }

                RdpReport(
                    host = host.trim(),
                    port = port,
                    negotiatedProtocol = negLabel,
                    nlaRequired = isNla,
                    tlsProtocol = tlsProto,
                    tlsCipher = tlsCipher,
                    certSubject = certSubj,
                    certIssuer = certIssuer,
                    certDaysLeft = daysLeft,
                    detail = detail
                )
            }
        }
    }

    internal fun parseNegResponse(body: ByteArray): Triple<String, Boolean, String> {
        // X.224 CC header is 7 bytes, then optional RDP_NEG_RSP (type 0x02) or RDP_NEG_FAILURE (type 0x03)
        if (body.size < 15) {
            return Triple("Classic RDP", false, "Server responded with X.224 Confirm without TLS/NLA extension.")
        }
        val negType = body[7].toInt() and 0xFF
        val proto = (body[11].toInt() and 0xFF) or ((body[12].toInt() and 0xFF) shl 8)
        return when {
            negType == 0x02 && (proto and 0x02) != 0 -> Triple(
                "NLA / CredSSP (TLS)",
                true,
                "Good — Network Level Authentication (NLA) is enabled on RDP."
            )
            negType == 0x02 && (proto and 0x01) != 0 -> Triple(
                "TLS / SSL (No NLA)",
                false,
                "Encrypted with TLS, but NLA is not enforced. Enable NLA in Windows Remote Desktop settings for stronger protection."
            )
            negType == 0x03 -> Triple(
                "RDP Negotiation Failed (code $proto)",
                false,
                "Server rejected protocol flags (code $proto). Likely requires CredSSP/NLA or IP restriction."
            )
            else -> Triple("Classic RDP (code $proto)", false, "Standard RDP response received.")
        }
    }

    fun generateRdpConfigFile(context: Context, host: String, port: Int, username: String = ""): File {
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeHost = host.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(outDir, "NetPulse_$safeHost.rdp")
        val content = buildString {
            appendLine("full address:s:${host.trim()}:$port")
            appendLine("prompt for credentials:i:1")
            if (username.isNotBlank()) appendLine("username:s:${username.trim()}")
            appendLine("authentication level:i:2")
            appendLine("enablecredsspsupport:i:1")
            appendLine("screen mode id:i:2")
            appendLine("smart sizing:i:1")
        }
        file.writeText(content)
        return file
    }
}
