package com.netpulse.scanner.inspector

import org.json.JSONArray
import org.json.JSONObject

data class HttpTransaction(
    val id: String,
    val timestampMs: Long,
    val method: String,
    val scheme: String,
    val host: String,
    val port: Int,
    val path: String,
    val url: String,
    val requestHeaders: Map<String, String> = emptyMap(),
    val requestBody: String = "",
    val statusCode: Int = 0,
    val statusLine: String = "",
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBody: String = "",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val isTunnel: Boolean = false,
    val isDecryptedHttps: Boolean = false,
    val note: String? = null,
    val clientIp: String = ""
) {
    fun prettyResponseBody(): String = prettyIfJson(responseBody)
    fun prettyRequestBody(): String = prettyIfJson(requestBody)

    private fun prettyIfJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> raw
            }
        }.getOrDefault(raw)
    }
}

data class SiteSummary(
    val host: String,
    val hitCount: Int,
    val totalBytes: Long,
    val lastTimestampMs: Long,
    val hasHttps: Boolean,
    val hasDecrypted: Boolean,
    val clients: Set<String>
)

object InspectorHelpers {
    fun normalizeClientIp(raw: String?): String {
        val cleaned = raw.orEmpty().trim().removePrefix("::ffff:").removePrefix("::FFFF:")
        return if (cleaned.isBlank() || cleaned == "::1" || cleaned == "0:0:0:0:0:0:0:1") {
            "127.0.0.1"
        } else {
            cleaned
        }
    }

    fun summarizeSites(transactions: List<HttpTransaction>, clientFilterIp: String? = null): List<SiteSummary> {
        val filtered = if (clientFilterIp.isNullOrBlank()) {
            transactions
        } else {
            val target = normalizeClientIp(clientFilterIp)
            transactions.filter { normalizeClientIp(it.clientIp) == target }
        }
        return filtered
            .groupBy { it.host.lowercase() }
            .map { (host, list) ->
                SiteSummary(
                    host = list.firstOrNull()?.host ?: host,
                    hitCount = list.size,
                    totalBytes = list.sumOf { it.sizeBytes },
                    lastTimestampMs = list.maxOf { it.timestampMs },
                    hasHttps = list.any { it.scheme.equals("https", true) },
                    hasDecrypted = list.any { it.isDecryptedHttps },
                    clients = list.map { normalizeClientIp(it.clientIp) }.toSet()
                )
            }
            .sortedByDescending { it.lastTimestampMs }
    }
}

enum class PacketDirection(val label: String) {
    OUT("OUT"),
    IN("IN")
}

enum class PacketProtocol(val label: String) {
    DNS("DNS"),
    TLS("TLS"),
    HTTP("HTTP"),
    TCP("TCP"),
    UDP("UDP"),
    ICMP("ICMP"),
    OTHER("IP")
}

data class CapturedPacket(
    val id: Long,
    val timestampMs: Long,
    val direction: PacketDirection,
    val protocol: PacketProtocol,
    val srcIp: String,
    val srcPort: Int,
    val dstIp: String,
    val dstPort: Int,
    val length: Int,
    val tcpFlags: String = "",
    val summary: String = "",
    val dnsQuery: String? = null,
    val dnsAnswers: List<String> = emptyList(),
    val tlsSni: String? = null,
    val httpPreview: String? = null,
    val rawBytes: ByteArray = ByteArray(0)
) {
    override fun equals(other: Any?): Boolean = other is CapturedPacket && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

data class DnsLogEntry(
    val timestampMs: Long,
    val domain: String,
    val resolvedIps: List<String>,
    val direction: PacketDirection
)
