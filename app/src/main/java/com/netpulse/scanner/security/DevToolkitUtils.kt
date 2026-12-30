package com.netpulse.scanner.security

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

data class JwtDecodeResult(
    val headerPretty: String,
    val payloadPretty: String,
    val warnings: List<String>,
    val error: String? = null
)

data class ParsedCurlRequest(
    val method: String,
    val url: String,
    val headers: String,
    val body: String
)

/**
 * Pure-Kotlin offline Developer Toolkit utilities (JWT decoder, JSON formatter,
 * Base64/URL encoding, MD5/SHA-1/SHA-256 hashing, and cURL import/export).
 */
object DevToolkitUtils {

    fun decodeJwt(token: String, nowEpochSec: Long = System.currentTimeMillis() / 1000L): JwtDecodeResult {
        val parts = token.trim().removePrefix("Bearer ").trim().split(".")
        if (parts.size < 2) {
            return JwtDecodeResult("", "", emptyList(), error = "Invalid JWT — expected header.payload.signature")
        }
        return try {
            val hdrRaw = String(base64UrlDecode(parts[0]), Charsets.UTF_8)
            val payRaw = String(base64UrlDecode(parts[1]), Charsets.UTF_8)
            val warnings = mutableListOf<String>()

            val alg = Regex("\"alg\"\\s*:\\s*\"([^\"]*)\"").find(hdrRaw)?.groupValues?.get(1).orEmpty()
            if (alg.equals("none", ignoreCase = true) || alg.isBlank()) {
                warnings.add("HIGH RISK: JWT uses alg='$alg' (unsigned token!).")
            }
            if (parts.size < 3 || parts[2].isBlank()) {
                warnings.add("No signature segment present.")
            }
            val exp = Regex("\"exp\"\\s*:\\s*(\\d+)").find(payRaw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (exp > 0L && exp < nowEpochSec) {
                warnings.add("Token EXPIRED (${(nowEpochSec - exp) / 60} min ago).")
            } else if (exp > 0L) {
                warnings.add("Valid expiry: ${(exp - nowEpochSec) / 60} min remaining.")
            }
            listOf("password", "secret", "api_key", "private_key").forEach { sensitive ->
                if (Regex("\"$sensitive", RegexOption.IGNORE_CASE).containsMatchIn(payRaw)) {
                    warnings.add("Sensitive key detected in payload (remember JWT payloads are only Base64-encoded, NOT encrypted!).")
                }
            }

            val hdrPretty = formatJson(hdrRaw, 2).getOrDefault(hdrRaw)
            val payPretty = formatJson(payRaw, 2).getOrDefault(payRaw)
            JwtDecodeResult(hdrPretty, payPretty, warnings)
        } catch (e: Exception) {
            JwtDecodeResult("", "", emptyList(), error = "Decode failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun formatJson(raw: String, indent: Int = 2): Result<String> = runCatching {
        val t = raw.trim()
        when {
            t.startsWith("{") -> if (indent == 0) JSONObject(t).toString() else JSONObject(t).toString(indent)
            t.startsWith("[") -> if (indent == 0) JSONArray(t).toString() else JSONArray(t).toString(indent)
            else -> error("Input must start with '{' or '['")
        }
    }

    fun base64Encode(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    fun base64Decode(encoded: String): Result<String> = runCatching {
        String(Base64.getDecoder().decode(encoded.trim()), Charsets.UTF_8)
    }

    fun urlEncode(text: String): String = URLEncoder.encode(text, "UTF-8")
    fun urlDecode(text: String): Result<String> = runCatching { URLDecoder.decode(text, "UTF-8") }

    fun hashHex(text: String, algorithm: String): String =
        MessageDigest.getInstance(algorithm)
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun toCurlCommand(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String
    ): String {
        val sb = StringBuilder()
        sb.append("curl -X ${method.uppercase()} '${escapeSingleQuotes(url)}'")
        headers.forEach { (k, v) ->
            if (!k.equals("Content-Length", true) && !k.equals("Proxy-Connection", true)) {
                sb.append(" \\\n  -H '${escapeSingleQuotes("$k: $v")}'")
            }
        }
        if (body.isNotBlank() && method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")) {
            sb.append(" \\\n  --data '${escapeSingleQuotes(body)}'")
        }
        return sb.toString()
    }

    fun parseCurlCommand(curl: String): ParsedCurlRequest? {
        val cleaned = curl.replace("\\\n", " ").replace("\\\r\n", " ").trim()
        if (!cleaned.startsWith("curl", ignoreCase = true)) return null
        val method = Regex("(?:-X|--request)\\s+['\"]?([A-Za-z]+)['\"]?").find(cleaned)?.groupValues?.get(1)?.uppercase()
        val urlMatch = Regex("https?://[^\\s'\"]+").find(cleaned)?.value ?: return null
        val headerList = mutableListOf<String>()
        Regex("(?:-H|--header)\\s+(['\"])(.*?)\\1").findAll(cleaned).forEach { m ->
            headerList.add(m.groupValues[2])
        }
        val body = Regex("(?:--data-raw|--data|-d)\\s+(['\"])(.*?)\\1", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(cleaned)?.groupValues?.get(2).orEmpty()
        val effMethod = method ?: if (body.isNotBlank()) "POST" else "GET"
        return ParsedCurlRequest(effMethod, urlMatch, headerList.joinToString("\n"), body)
    }

    private fun base64UrlDecode(input: String): ByteArray {
        val padded = when (input.length % 4) {
            2 -> "$input=="
            3 -> "$input="
            else -> input
        }.replace('-', '+').replace('_', '/')
        return Base64.getDecoder().decode(padded)
    }

    private fun escapeSingleQuotes(s: String): String = s.replace("'", "'\\''")
}
