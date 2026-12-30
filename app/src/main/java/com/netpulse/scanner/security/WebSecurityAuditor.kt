package com.netpulse.scanner.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.system.measureTimeMillis

data class TlsCertInfo(
    val protocol: String = "",
    val cipherSuite: String = "",
    val issuer: String = "",
    val subject: String = "",
    val daysUntilExpiry: Long? = null,
    val sanHosts: List<String> = emptyList(),
    val error: String? = null
)

data class DnsRecordSummary(
    val type: String,
    val values: List<String>
)

data class WebSecurityReport(
    val targetUrl: String,
    val finalUrl: String,
    val host: String,
    val statusCode: Int,
    val responseTimeMs: Long,
    val redirectChain: List<String>,
    val score: Int,
    val grade: String,
    val tls: TlsCertInfo? = null,
    val headers: Map<String, String> = emptyMap(),
    val dnsRecords: List<DnsRecordSummary> = emptyList(),
    val findings: List<SecurityFindingCard> = emptyList(),
    val error: String? = null
)

/**
 * Passive, non-destructive Website & API Security Auditor (OWASP-aligned).
 * Checks redirect chain, security headers, cookies, CORS, server leaks, TLS cert expiry,
 * and email-spoofing DNS records (SPF/DMARC/MX/A/NS) via DNS-over-HTTPS.
 */
object WebSecurityAuditor {

    suspend fun audit(rawUrl: String): WebSecurityReport = withContext(Dispatchers.IO) {
        val cleanInput = rawUrl.trim()
        val normalized = if (cleanInput.startsWith("http://", true) || cleanInput.startsWith("https://", true)) {
            cleanInput
        } else {
            "https://$cleanInput"
        }

        val parsed = runCatching { URL(normalized) }.getOrNull()
            ?: return@withContext WebSecurityReport(
                targetUrl = normalized, finalUrl = normalized, host = "",
                statusCode = 0, responseTimeMs = 0L, redirectChain = emptyList(),
                score = 0, grade = "F", error = "Invalid URL format"
            )

        val host = parsed.host
        val redirectChain = mutableListOf<String>()
        var currentUrl = normalized
        var finalCode = 0
        var respHeaders = linkedMapOf<String, String>()
        var totalMs = 0L
        var errMsg: String? = null

        try {
            totalMs = measureTimeMillis {
                var hops = 0
                while (hops++ < 5) {
                    redirectChain.add(currentUrl)
                    val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 6000
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "NetPulse-Auditor/5.3")
                        setRequestProperty("Accept-Encoding", "identity")
                    }
                    try {
                        val code = conn.responseCode
                        finalCode = code
                        val hdrs = linkedMapOf<String, String>()
                        conn.headerFields.forEach { (k, v) ->
                            if (k != null && v != null) {
                                hdrs[k] = v.joinToString(" | ")
                            }
                        }
                        if (code in 300..399) {
                            val loc = hdrs.entries.firstOrNull { it.key.equals("Location", true) }?.value
                            if (!loc.isNullOrBlank()) {
                                currentUrl = URL(URL(currentUrl), loc).toString()
                                continue
                            }
                        }
                        respHeaders = hdrs
                        break
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        } catch (e: Exception) {
            errMsg = e.message ?: e.javaClass.simpleName
        }

        val finalHost = runCatching { URL(currentUrl).host }.getOrDefault(host)
        val finalPort = runCatching {
            val u = URL(currentUrl)
            if (u.port > 0) u.port else if (u.protocol.equals("https", true)) 443 else 80
        }.getOrDefault(443)

        val tls = if (currentUrl.startsWith("https://", true)) {
            inspectTls(finalHost, finalPort)
        } else null

        val dnsRecords = fetchDnsRecords(finalHost)

        val (score, findings) = evaluateWebFindings(
            finalUrl = currentUrl,
            headers = respHeaders,
            tls = tls,
            dnsRecords = dnsRecords,
            error = errMsg
        )

        WebSecurityReport(
            targetUrl = normalized,
            finalUrl = currentUrl,
            host = finalHost,
            statusCode = finalCode,
            responseTimeMs = totalMs,
            redirectChain = redirectChain,
            score = score,
            grade = WifiSecurityAuditor.scoreToGrade(score),
            tls = tls,
            headers = respHeaders,
            dnsRecords = dnsRecords,
            findings = findings,
            error = errMsg
        )
    }

    internal fun evaluateWebFindings(
        finalUrl: String,
        headers: Map<String, String>,
        tls: TlsCertInfo?,
        dnsRecords: List<DnsRecordSummary>,
        error: String?
    ): Pair<Int, List<SecurityFindingCard>> {
        val findings = mutableListOf<SecurityFindingCard>()
        var score = 100

        fun hdr(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, true) }?.value

        if (error != null) {
            score = 0
            findings.add(
                SecurityFindingCard(
                    id = "conn_err",
                    title = "Could Not Reach Target",
                    detail = error,
                    severity = SecSeverity.HIGH
                )
            )
            return score to findings
        }

        // HTTPS Check
        if (!finalUrl.startsWith("https://", true)) {
            score -= 30
            findings.add(
                SecurityFindingCard(
                    id = "no_https",
                    title = "Site Served Over Plain HTTP",
                    detail = "Data, logins, and cookies are not encrypted in transit.",
                    fixHint = "Install a free Let's Encrypt TLS certificate and redirect HTTP → HTTPS (301).",
                    severity = SecSeverity.HIGH
                )
            )
        } else {
            findings.add(
                SecurityFindingCard(
                    id = "https_ok",
                    title = "HTTPS Enabled",
                    detail = "Traffic is encrypted using TLS.",
                    severity = SecSeverity.GOOD
                )
            )
        }

        // TLS Certificate Checks
        if (tls != null) {
            if (tls.error != null) {
                score -= 25
                findings.add(
                    SecurityFindingCard(
                        id = "tls_err",
                        title = "TLS Certificate / Handshake Issue",
                        detail = tls.error,
                        fixHint = "Verify full certificate chain and hostname match (SAN) on your server.",
                        severity = SecSeverity.HIGH
                    )
                )
            } else {
                val days = tls.daysUntilExpiry
                when {
                    days != null && days < 0 -> {
                        score -= 35
                        findings.add(
                            SecurityFindingCard(
                                id = "cert_expired",
                                title = "SSL Certificate EXPIRED",
                                detail = "Expired ${-days} days ago.",
                                fixHint = "Renew SSL certificate immediately (Certbot / Cloudflare / host panel).",
                                severity = SecSeverity.HIGH
                            )
                        )
                    }
                    days != null && days < 15 -> {
                        score -= 10
                        findings.add(
                            SecurityFindingCard(
                                id = "cert_soon",
                                title = "SSL Certificate Expiring Soon ($days days)",
                                detail = "Issuer: ${tls.issuer}",
                                fixHint = "Renew or verify auto-renewal before expiry.",
                                severity = SecSeverity.WARN
                            )
                        )
                    }
                    days != null -> {
                        findings.add(
                            SecurityFindingCard(
                                id = "cert_ok",
                                title = "SSL Valid ($days days left · ${tls.protocol})",
                                detail = "Issuer: ${tls.issuer}",
                                severity = SecSeverity.GOOD
                            )
                        )
                    }
                }
                if (tls.protocol == "TLSv1" || tls.protocol == "TLSv1.1") {
                    score -= 18
                    findings.add(
                        SecurityFindingCard(
                            id = "old_tls",
                            title = "Deprecated ${tls.protocol} Active",
                            detail = "Old TLS versions have known weaknesses.",
                            fixHint = "Disable TLS 1.0/1.1; enable TLS 1.2 and TLS 1.3 only.",
                            severity = SecSeverity.WARN
                        )
                    )
                }
            }
        }

        // Security Headers
        if (finalUrl.startsWith("https://", true)) {
            if (hdr("Strict-Transport-Security") == null) {
                score -= 10
                findings.add(
                    SecurityFindingCard(
                        id = "hsts",
                        title = "Missing HSTS Header",
                        detail = "Browsers aren't forced to stay on HTTPS on future visits.",
                        fixHint = "Add header: Strict-Transport-Security: max-age=31536000; includeSubDomains",
                        severity = SecSeverity.WARN
                    )
                )
            } else {
                findings.add(SecurityFindingCard("hsts_ok", "HSTS Configured", "Forces HTTPS connections.", severity = SecSeverity.GOOD))
            }
        }

        if (hdr("Content-Security-Policy") == null) {
            score -= 10
            findings.add(
                SecurityFindingCard(
                    id = "csp",
                    title = "Missing Content-Security-Policy (CSP)",
                    detail = "CSP strongly limits XSS script injection risk.",
                    fixHint = "Start with: Content-Security-Policy: default-src 'self'",
                    severity = SecSeverity.WARN
                )
            )
        } else {
            findings.add(SecurityFindingCard("csp_ok", "CSP Header Present", "Helps mitigate XSS attacks.", severity = SecSeverity.GOOD))
        }

        if (hdr("X-Frame-Options") == null && hdr("Content-Security-Policy")?.contains("frame-ancestors", true) != true) {
            score -= 6
            findings.add(
                SecurityFindingCard(
                    id = "xfo",
                    title = "Missing Clickjacking Protection",
                    detail = "Site may be embeddable inside hidden iframes.",
                    fixHint = "Add header: X-Frame-Options: DENY (or SAMEORIGIN)",
                    severity = SecSeverity.WARN
                )
            )
        }

        if (hdr("X-Content-Type-Options")?.equals("nosniff", true) != true) {
            score -= 5
            findings.add(
                SecurityFindingCard(
                    id = "nosniff",
                    title = "Missing X-Content-Type-Options: nosniff",
                    detail = "Browsers may MIME-sniff files into executable scripts.",
                    fixHint = "Add header: X-Content-Type-Options: nosniff",
                    severity = SecSeverity.INFO
                )
            )
        }

        if (hdr("Referrer-Policy") == null) {
            score -= 4
            findings.add(
                SecurityFindingCard(
                    id = "ref",
                    title = "Missing Referrer-Policy",
                    detail = "Full URLs may leak to third-party sites when clicking links.",
                    fixHint = "Add header: Referrer-Policy: strict-origin-when-cross-origin",
                    severity = SecSeverity.INFO
                )
            )
        }

        // Cookies check
        val setCookie = hdr("Set-Cookie")
        if (setCookie != null) {
            val missing = mutableListOf<String>()
            if (!setCookie.contains("Secure", true)) missing.add("Secure")
            if (!setCookie.contains("HttpOnly", true)) missing.add("HttpOnly")
            if (!setCookie.contains("SameSite", true)) missing.add("SameSite")
            if (missing.isNotEmpty()) {
                score -= 8
                findings.add(
                    SecurityFindingCard(
                        id = "cookie_flags",
                        title = "Cookie Missing Flags: ${missing.joinToString(", ")}",
                        detail = "Session cookies without Secure/HttpOnly/SameSite are easier to steal via XSS/CSRF.",
                        fixHint = "Set cookies with: ; Secure; HttpOnly; SameSite=Lax",
                        severity = SecSeverity.WARN
                    )
                )
            } else {
                findings.add(SecurityFindingCard("cookie_ok", "Cookie Flags Look Strong", "Secure, HttpOnly & SameSite found.", severity = SecSeverity.GOOD))
            }
        }

        // CORS check
        val acao = hdr("Access-Control-Allow-Origin")
        val acac = hdr("Access-Control-Allow-Credentials")
        if (acao == "*" && acac.equals("true", true)) {
            score -= 15
            findings.add(
                SecurityFindingCard(
                    id = "cors_bad",
                    title = "Unsafe CORS Configuration",
                    detail = "Wildcard '*' combined with Allow-Credentials: true is insecure.",
                    fixHint = "Return only explicit trusted origins in Access-Control-Allow-Origin.",
                    severity = SecSeverity.HIGH
                )
            )
        } else if (acao == "*") {
            findings.add(
                SecurityFindingCard(
                    id = "cors_wild",
                    title = "CORS Allows Any Origin (*)",
                    detail = "OK for public APIs; avoid on private/authenticated endpoints.",
                    severity = SecSeverity.INFO
                )
            )
        }

        // Banner leak check
        val powered = hdr("X-Powered-By")
        if (!powered.isNullOrBlank()) {
            score -= 4
            findings.add(
                SecurityFindingCard(
                    id = "x_powered_by",
                    title = "Version Leak: X-Powered-By ($powered)",
                    detail = "Reveals backend stack/version to scanners.",
                    fixHint = "Disable X-Powered-By header in Express/PHP/Nginx config.",
                    severity = SecSeverity.INFO
                )
            )
        }

        // Email spoofing (SPF / DMARC) from DNS TXT records
        val txtVals = dnsRecords.firstOrNull { it.type == "TXT" }?.values.orEmpty()
        val hasSpf = txtVals.any { it.contains("v=spf1", true) }
        val dmarcVals = dnsRecords.firstOrNull { it.type == "DMARC" }?.values.orEmpty()
        val hasDmarc = dmarcVals.any { it.contains("v=DMARC1", true) }

        if (txtVals.isNotEmpty() || dmarcVals.isNotEmpty()) {
            if (!hasSpf) {
                score -= 5
                findings.add(
                    SecurityFindingCard(
                        id = "no_spf",
                        title = "No SPF Record Found",
                        detail = "Missing SPF makes email spoofing from your domain easier.",
                        fixHint = "Add DNS TXT record on @: v=spf1 include:_spf.yourmail.com ~all",
                        severity = SecSeverity.INFO
                    )
                )
            }
            if (!hasDmarc) {
                score -= 5
                findings.add(
                    SecurityFindingCard(
                        id = "no_dmarc",
                        title = "No DMARC Record Found",
                        detail = "DMARC tells mail providers how to reject spoofed emails.",
                        fixHint = "Add DNS TXT on _dmarc: v=DMARC1; p=quarantine; rua=mailto:you@domain.com",
                        severity = SecSeverity.INFO
                    )
                )
            }
            if (hasSpf && hasDmarc) {
                findings.add(SecurityFindingCard("email_ok", "SPF & DMARC Records Present", "Helps protect domain against email spoofing.", severity = SecSeverity.GOOD))
            }
        }

        return score.coerceIn(0, 100) to findings
    }

    private fun inspectTls(host: String, port: Int): TlsCertInfo {
        return try {
            val socket = (SSLSocketFactory.getDefault().createSocket(host, port) as SSLSocket).apply {
                soTimeout = 5000
                startHandshake()
            }
            socket.use { s ->
                val session = s.session
                val cert = session.peerCertificates.firstOrNull() as? X509Certificate
                val daysLeft = cert?.notAfter?.let {
                    TimeUnit.MILLISECONDS.toDays(it.time - System.currentTimeMillis())
                }
                val sans = cert?.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() }.orEmpty().take(10)
                TlsCertInfo(
                    protocol = session.protocol.orEmpty(),
                    cipherSuite = session.cipherSuite.orEmpty(),
                    issuer = cert?.issuerX500Principal?.name.orEmpty().take(80),
                    subject = cert?.subjectX500Principal?.name.orEmpty().take(80),
                    daysUntilExpiry = daysLeft,
                    sanHosts = sans
                )
            }
        } catch (e: Exception) {
            TlsCertInfo(error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun fetchDnsRecords(host: String): List<DnsRecordSummary> {
        val types = listOf("A", "AAAA", "MX", "NS", "TXT")
        val results = mutableListOf<DnsRecordSummary>()
        types.forEach { t ->
            val vals = queryDoh(host, t)
            if (vals.isNotEmpty()) results.add(DnsRecordSummary(t, vals.take(6)))
        }
        val dmarc = queryDoh("_dmarc.$host", "TXT")
        if (dmarc.isNotEmpty()) results.add(DnsRecordSummary("DMARC", dmarc.take(3)))
        return results
    }

    private fun queryDoh(name: String, type: String): List<String> {
        return runCatching {
            val enc = URLEncoder.encode(name, "UTF-8")
            val url = URL("https://cloudflare-dns.com/dns-query?name=$enc&type=$type")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Accept", "application/dns-json")
            }
            try {
                if (conn.responseCode !in 200..299) return emptyList()
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val ans = json.optJSONArray("Answer") ?: return emptyList()
                val out = mutableListOf<String>()
                for (i in 0 until ans.length()) {
                    ans.optJSONObject(i)?.optString("data")?.takeIf { it.isNotBlank() }?.let { out.add(it.trim('"')) }
                }
                out
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }
}
