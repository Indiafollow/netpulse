package com.netpulse.scanner.tr069

import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.network.DiagnosticsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.system.measureTimeMillis

/**
 * Strictly READ-ONLY TR-069 / CWMP discovery, fingerprinting, diagnostics,
 * and defensive security analysis engine.
 *
 * Safety guarantees:
 * - Only performs TCP connect, DNS lookup, ICMP/reachability check, and HTTP/HTTPS GET/HEAD.
 * - Never sends POST, PUT, DELETE, SOAP/CWMP RPCs, credentials, or configuration changes.
 * - Never marks a service as CONFIRMED TR-069 based solely on TCP port 7547.
 * - Never promotes management capabilities away from Not Verified without real evidence.
 */
object Tr069InspectorEngine {

    const val DEFAULT_TR069_PORT = 7547
    private const val CONNECT_TIMEOUT_MS = 2500
    private const val READ_TIMEOUT_MS = 2500
    private const val MAX_BODY_READ_BYTES = 8192
    private const val MAX_SNIPPET_CHARS = 500

    private val riskyCompanionPorts = setOf(21, 23, 161, 445, 554, 3389, 5555, 5900, 37777)

    suspend fun inspect(
        targetHostOrIp: String,
        port: Int = DEFAULT_TR069_PORT,
        knownDevice: NetworkDevice? = null
    ): Tr069InspectionReport = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cleanTarget = targetHostOrIp.trim()
        val safePort = port.coerceIn(1, 65535)

        if (cleanTarget.isBlank()) {
            return@withContext Tr069InspectionReport(
                ip = "",
                hostname = knownDevice?.hostname,
                port = safePort,
                tcpState = TcpPortState.ERROR,
                tcpLatencyMs = null,
                reachabilityPingMs = null,
                confidence = Tr069Confidence.ERROR,
                confidenceReasons = listOf("Target IP address or hostname is empty."),
                protocolSummary = "No target provided",
                detectedServiceLabel = "Unknown",
                httpInspection = null,
                httpsInspection = null,
                dns = Tr069DnsResult(target = cleanTarget, error = "Empty target"),
                capabilities = Tr069Capabilities(),
                securityStatusLabel = "Not Assessed",
                securityFindings = emptyList(),
                inspectedAtMs = now,
                error = "Enter a valid IP address or hostname."
            )
        }

        // 1. Read-only DNS resolution (forward + reverse)
        val dns = resolveDns(cleanTarget)
        val ip = dns.resolvedIps.firstOrNull() ?: cleanTarget
        val hostname = knownDevice?.hostname?.takeIf { it.isNotBlank() }
            ?: if (!isIpv4Literal(cleanTarget)) cleanTarget else dns.reverseHostname

        // 2. Reuse existing DiagnosticsEngine reachability ping
        val pingMs = runCatching { DiagnosticsEngine.pingOnce(ip, 1500) }.getOrNull()

        // 3. TCP connectivity & response-time measurement
        val (tcpState, tcpLatencyMs, tcpError) = probeTcpPort(ip, safePort, CONNECT_TIMEOUT_MS)

        // 4. Read-only HTTP & HTTPS inspection ONLY if TCP port is OPEN
        var httpInsp: Tr069HttpInspection? = null
        var httpsInsp: Tr069HttpInspection? = null
        if (tcpState == TcpPortState.OPEN) {
            httpInsp = inspectHttpReadOnly(ip, safePort, useHttps = false)
            // Only probe HTTPS if plain HTTP failed or did not return an HTTP status code,
            // or if it explicitly redirected/hinted at TLS.
            if (httpInsp.statusCode == null || httpInsp.statusCode == 400 || httpInsp.statusCode == 426) {
                httpsInsp = inspectHttpReadOnly(ip, safePort, useHttps = true)
            }
        }

        // 5. False-positive-safe TR-069 / CWMP classification (ignores port number alone!)
        val classification = classifyService(
            tcpState = tcpState,
            http = httpInsp,
            https = httpsInsp,
            tcpError = tcpError
        )

        // 6. Strict capability verification (remains NOT_VERIFIED with read-only inspection)
        val capabilities = buildCapabilities(classification.confidence)

        // 7. Contextual defensive security analysis (never blindly flags every port 7547 as vulnerable)
        val (secLabel, findings) = analyzeSecurity(
            port = safePort,
            tcpState = tcpState,
            confidence = classification.confidence,
            http = httpInsp,
            https = httpsInsp,
            knownDevice = knownDevice
        )

        Tr069InspectionReport(
            ip = ip,
            hostname = hostname,
            port = safePort,
            tcpState = tcpState,
            tcpLatencyMs = tcpLatencyMs,
            reachabilityPingMs = pingMs,
            confidence = classification.confidence,
            confidenceReasons = classification.reasons,
            protocolSummary = classification.protocolSummary,
            detectedServiceLabel = classification.serviceLabel,
            httpInspection = httpInsp,
            httpsInspection = httpsInsp,
            dns = dns,
            capabilities = capabilities,
            securityStatusLabel = secLabel,
            securityFindings = findings,
            inspectedAtMs = now,
            error = tcpError.takeIf { tcpState == TcpPortState.ERROR }
        )
    }

    internal data class ClassificationResult(
        val confidence: Tr069Confidence,
        val reasons: List<String>,
        val protocolSummary: String,
        val serviceLabel: String
    )

    /**
     * Pure-Kotlin false-positive-safe TR-069 / CWMP classifier.
     * Deliberately NEVER returns CONFIRMED based only on TCP port 7547.
     */
    internal fun classifyService(
        tcpState: TcpPortState,
        http: Tr069HttpInspection?,
        https: Tr069HttpInspection?,
        tcpError: String? = null
    ): ClassificationResult {
        when (tcpState) {
            TcpPortState.CLOSED -> return ClassificationResult(
                confidence = Tr069Confidence.UNREACHABLE,
                reasons = listOf("TCP port refused connection (service closed or filtered by host)."),
                protocolSummary = "TCP Closed (RST)",
                serviceLabel = "No service listening"
            )
            TcpPortState.TIMEOUT -> return ClassificationResult(
                confidence = Tr069Confidence.UNREACHABLE,
                reasons = listOf("TCP connection timed out (host unreachable, sleeping, or firewall dropping packets)."),
                protocolSummary = "TCP Timeout",
                serviceLabel = "Unreachable / Filtered"
            )
            TcpPortState.ERROR -> return ClassificationResult(
                confidence = Tr069Confidence.ERROR,
                reasons = listOf(tcpError ?: "Socket error while probing target."),
                protocolSummary = "Connection Error",
                serviceLabel = "Error"
            )
            TcpPortState.OPEN -> Unit
        }

        val activeHttp = when {
            https?.statusCode != null -> https
            http?.statusCode != null -> http
            else -> null
        }

        if (activeHttp == null) {
            val notes = mutableListOf("TCP port is OPEN, so a process is listening.")
            http?.error?.let { notes.add("HTTP probe: $it") }
            https?.error?.let { notes.add("HTTPS probe: $it") }
            notes.add("No HTTP/HTTPS response fingerprint obtained; cannot confirm TR-069/CWMP from an open port alone.")
            return ClassificationResult(
                confidence = Tr069Confidence.SUSPECTED,
                reasons = notes,
                protocolSummary = "TCP Open (Non-HTTP / Silent)",
                serviceLabel = "Unknown TCP Service (Suspected)"
            )
        }

        val server = activeHttp.serverHeader.orEmpty()
        val auth = activeHttp.wwwAuthenticate.orEmpty()
        val ctype = activeHttp.contentType.orEmpty()
        val body = activeHttp.bodySnippet.orEmpty()
        val schemeLabel = if (activeHttp.isEncrypted) "HTTPS" else "HTTP"
        val combined = "$server\n$auth\n$ctype\n$body".lowercase()

        val strongMarkers = mutableListOf<String>()
        if ("urn:dslforum-org:cwmp" in combined) strongMarkers.add("Contains DSL Forum CWMP namespace (urn:dslforum-org:cwmp)")
        if ("cwmp" in combined) strongMarkers.add("Explicit 'CWMP' identifier in headers/body")
        if ("tr-069" in combined || "tr069" in combined || "tr_069" in combined) strongMarkers.add("Explicit 'TR-069' identifier in headers/body")
        if ("easycwmp" in combined || "libcwmp" in combined || "icwmp" in combined || "freecwmp" in combined) {
            strongMarkers.add("Known CWMP daemon banner detected (${server.ifBlank { "header/body" }})")
        }
        val hasExplicitSoapMarker = "soap" in body.lowercase() ||
            "soap" in ctype.lowercase() ||
            "soap" in auth.lowercase() ||
            "xml" in ctype.lowercase()
        if ("gsoap" in server.lowercase() && (hasExplicitSoapMarker || activeHttp.statusCode in listOf(401, 405, 500))) {
            strongMarkers.add("gSOAP server signature with SOAP/HTTP status pattern (${activeHttp.statusCode})")
        }
        if ("soap" in auth.lowercase() || "acs" in auth.lowercase() || "cpe" in auth.lowercase() || "cwmp" in auth.lowercase()) {
            strongMarkers.add("WWW-Authenticate realm references CWMP/ACS/CPE ($auth)")
        }

        if (strongMarkers.isNotEmpty()) {
            return ClassificationResult(
                confidence = Tr069Confidence.CONFIRMED,
                reasons = strongMarkers,
                protocolSummary = "$schemeLabel ${activeHttp.statusCode} · ${server.ifBlank { "CWMP endpoint" }}",
                serviceLabel = "TR-069 / CWMP"
            )
        }

        val likelyMarkers = mutableListOf<String>()
        if ("gsoap" in server.lowercase()) likelyMarkers.add("gSOAP HTTP stack header ($server) — often used by CWMP agents")
        if ("digest" in auth.lowercase() && activeHttp.statusCode == 401 && ("device" in auth.lowercase() || "gateway" in auth.lowercase() || "stb" in auth.lowercase())) {
            likelyMarkers.add("Digest Auth realm hints at device management ($auth)")
        }
        if (activeHttp.statusCode == 405 && body.isBlank() && server.isNotBlank() && !isClearlyWebServer(server)) {
            likelyMarkers.add("HTTP 405 Method Not Allowed on GET with embedded server ($server) — common on POST-only SOAP endpoints")
        }
        if ("text/xml" in ctype.lowercase() && "envelope" in body.lowercase()) {
            likelyMarkers.add("XML SOAP envelope structure returned on GET")
        }

        if (likelyMarkers.isNotEmpty()) {
            likelyMarkers.add("No explicit CWMP/TR-069 namespace observed in read-only GET response.")
            return ClassificationResult(
                confidence = Tr069Confidence.LIKELY,
                reasons = likelyMarkers,
                protocolSummary = "$schemeLabel ${activeHttp.statusCode} · ${server.ifBlank { "Embedded HTTP/SOAP" }}",
                serviceLabel = "Likely CWMP / Embedded SOAP"
            )
        }

        // False-positive protection: clearly unrelated HTTP services (even on port 7547!)
        val webFp = detectUnrelatedHttpService(server, ctype, body)
        if (webFp != null) {
            return ClassificationResult(
                confidence = Tr069Confidence.NOT_TR069,
                reasons = listOf(
                    "HTTP response matches an unrelated service ($webFp).",
                    "No CWMP, TR-069, SOAP, or DSL Forum markers found in headers or body.",
                    "Open port number alone does not indicate TR-069."
                ),
                protocolSummary = "$schemeLabel ${activeHttp.statusCode} · $webFp",
                serviceLabel = webFp
            )
        }

        return ClassificationResult(
            confidence = Tr069Confidence.SUSPECTED,
            reasons = listOf(
                "$schemeLabel responded with status ${activeHttp.statusCode} (${activeHttp.statusLine ?: "OK"}).",
                "No CWMP/TR-069 fingerprint was exposed to an unauthenticated read-only GET request.",
                "Cannot confirm or rule out TR-069 based on the port number alone."
            ),
            protocolSummary = "$schemeLabel ${activeHttp.statusCode} · ${server.ifBlank { "Generic HTTP" }}",
            serviceLabel = "Unverified HTTP Service (Suspected)"
        )
    }

    internal fun buildCapabilities(confidence: Tr069Confidence): Tr069Capabilities {
        val baseNote = when (confidence) {
            Tr069Confidence.CONFIRMED ->
                "CWMP protocol signature detected, but read-only inspection cannot verify whether this feature is active or authorized."
            Tr069Confidence.LIKELY ->
                "Service resembles an embedded SOAP/CWMP agent, but this capability cannot be verified without authenticated ACS access."
            Tr069Confidence.NOT_TR069 ->
                "Target does not appear to be TR-069/CWMP; capability is not applicable/verified."
            else ->
                "An open port does not prove that this management capability is available."
        }
        return Tr069Capabilities(
            remoteConfiguration = CapabilityStatusItem("Remote Configuration", CapabilityVerification.NOT_VERIFIED, baseNote),
            firmwareManagement = CapabilityStatusItem("Firmware Management", CapabilityVerification.NOT_VERIFIED, baseNote),
            deviceProvisioning = CapabilityStatusItem("Device Provisioning", CapabilityVerification.NOT_VERIFIED, baseNote),
            remoteDiagnostics = CapabilityStatusItem("Remote Diagnostics", CapabilityVerification.NOT_VERIFIED, baseNote),
            acsConnectivity = CapabilityStatusItem(
                name = "ACS Connectivity",
                status = CapabilityVerification.NOT_VERIFIED,
                evidenceNote = "Outbound CPE-to-ACS sessions cannot be observed from another LAN device."
            )
        )
    }

    /**
     * Balanced, non-alarmist security evaluation.
     * Explicitly avoids classifying every open port 7547 as "vulnerable".
     */
    internal fun analyzeSecurity(
        port: Int,
        tcpState: TcpPortState,
        confidence: Tr069Confidence,
        http: Tr069HttpInspection?,
        https: Tr069HttpInspection?,
        knownDevice: NetworkDevice?
    ): Pair<String, List<Tr069SecurityFinding>> {
        val findings = mutableListOf<Tr069SecurityFinding>()
        val openPortNums = knownDevice?.openPorts?.map { it.port }?.toSet().orEmpty()
        val isRouterLike = knownDevice?.isGateway == true || knownDevice?.effectiveCategory == DeviceCategory.ROUTER
        val isPlainHttpResponding = http?.statusCode != null && https?.statusCode == null

        if (tcpState == TcpPortState.CLOSED || tcpState == TcpPortState.TIMEOUT) {
            findings.add(
                Tr069SecurityFinding(
                    id = "port_closed",
                    title = "Port $port Not Reachable From This Device",
                    explanation = "No management interface accepted a connection on TCP port $port during this check.",
                    recommendation = "No action needed. Keep device firmware updated and remote WAN management disabled if unused.",
                    severity = Tr069SecuritySeverity.GOOD
                )
            )
            return "Not Exposed on Port $port" to findings
        }

        if (confidence == Tr069Confidence.NOT_TR069) {
            findings.add(
                Tr069SecurityFinding(
                    id = "not_cwmp",
                    title = "Service Appears Unrelated to TR-069",
                    explanation = "Port $port responded with a non-CWMP HTTP service. Open port numbers alone do not confirm ISP management.",
                    recommendation = "Confirm why this device exposes port $port on your LAN and disable it if unrecognized.",
                    severity = Tr069SecuritySeverity.INFO
                )
            )
        } else {
            // Unexpected management port on non-router devices (e.g., Set-Top Box)
            if (knownDevice != null && !isRouterLike) {
                findings.add(
                    Tr069SecurityFinding(
                        id = "unexpected_device_mgmt",
                        title = "Management Port Open on ${knownDevice.effectiveCategory.label}",
                        explanation = "TCP $port is commonly seen on ISP routers/ONTs and some ISP-managed set-top boxes. Its presence alone does NOT prove a vulnerability.",
                        recommendation = "Verify with your ISP whether CWMP is required for TV/box provisioning, keep firmware updated, and avoid forwarding port $port on your router.",
                        severity = Tr069SecuritySeverity.WARN
                    )
                )
            } else {
                findings.add(
                    Tr069SecurityFinding(
                        id = "normal_mgmt_note",
                        title = "Port $port Accessible on Local LAN",
                        explanation = "An open management port is not automatically vulnerable; risk depends on firmware patch level, authentication, and whether it is exposed to the internet (WAN).",
                        recommendation = "Confirm port $port is blocked from the public internet on your router firewall and keep device firmware current.",
                        severity = Tr069SecuritySeverity.INFO
                    )
                )
            }
        }

        // Unencrypted HTTP detection
        if (isPlainHttpResponding) {
            findings.add(
                Tr069SecurityFinding(
                    id = "unencrypted_http",
                    title = "Unencrypted HTTP Responded on Port $port",
                    explanation = "Plain HTTP lacks transport encryption (TLS). On a shared LAN, headers and unencrypted metadata are less protected than HTTPS.",
                    recommendation = "Prefer TLS/HTTPS for management interfaces when supported by the device or vendor firmware, and isolate ISP/IoT devices on a guest/VLAN network.",
                    severity = Tr069SecuritySeverity.WARN
                )
            )
        } else if (https?.statusCode != null) {
            findings.add(
                Tr069SecurityFinding(
                    id = "tls_present",
                    title = "HTTPS / TLS Transport Observed",
                    explanation = "The endpoint responded over encrypted TLS on port $port.",
                    recommendation = "Keep firmware updated to maintain modern TLS cipher support.",
                    severity = Tr069SecuritySeverity.GOOD
                )
            )
        }

        // Other exposed management/legacy ports on the same device
        val companion = openPortNums.filter { it in riskyCompanionPorts && it != port }.sorted()
        if (companion.isNotEmpty()) {
            val highLegacy = companion.any { it in setOf(23, 21, 5555) }
            findings.add(
                Tr069SecurityFinding(
                    id = "companion_ports",
                    title = "Additional Exposed Services: ${companion.joinToString(", ")}",
                    explanation = "Other sensitive or legacy management ports were previously detected on this device alongside port $port.",
                    recommendation = "Disable unused services (especially Telnet 23, FTP 21, or ADB 5555) and restrict local access to trusted devices.",
                    severity = if (highLegacy) Tr069SecuritySeverity.HIGH else Tr069SecuritySeverity.WARN
                )
            )
        }

        val label = when {
            findings.any { it.severity == Tr069SecuritySeverity.HIGH } -> "Review Recommended (Risky Companion Ports)"
            findings.any { it.severity == Tr069SecuritySeverity.WARN } -> "Caution — Verify Exposure"
            else -> "Informational — Not Confirmed Vulnerable"
        }
        return label to findings
    }

    private fun resolveDns(target: String): Tr069DnsResult {
        val start = System.nanoTime()
        return try {
            val addrs = InetAddress.getAllByName(target)
            val ips = addrs.mapNotNull { it.hostAddress }.distinct()
            val rev = runCatching {
                val first = addrs.firstOrNull()
                val canonical = first?.canonicalHostName
                if (!canonical.isNullOrBlank() && canonical != first.hostAddress) canonical else null
            }.getOrNull()
            val ms = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
            Tr069DnsResult(target = target, resolvedIps = ips, reverseHostname = rev, latencyMs = ms)
        } catch (e: Exception) {
            val ms = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
            Tr069DnsResult(target = target, latencyMs = ms, error = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun probeTcpPort(ip: String, port: Int, timeoutMs: Int): Triple<TcpPortState, Int?, String?> {
        val start = System.nanoTime()
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), timeoutMs)
            }
            val ms = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
            Triple(TcpPortState.OPEN, ms, null)
        } catch (e: SocketTimeoutException) {
            Triple(TcpPortState.TIMEOUT, null, "Connection timed out after ${timeoutMs}ms")
        } catch (e: ConnectException) {
            Triple(TcpPortState.CLOSED, null, e.message ?: "Connection refused")
        } catch (e: Exception) {
            Triple(TcpPortState.ERROR, null, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun inspectHttpReadOnly(ip: String, port: Int, useHttps: Boolean): Tr069HttpInspection {
        val scheme = if (useHttps) "https" else "http"
        val urlStr = "$scheme://$ip:$port/"
        val start = System.nanoTime()

        // Try GET first (read-only); fall back to HEAD only on error if helpful
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false // stay on target device, no external hops
                requestMethod = "GET"
                setRequestProperty("User-Agent", "NetPulse-Inspector/5.5 (Read-Only)")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
                if (this is HttpsURLConnection) {
                    // Self-signed certs are standard on local routers/STBs; accept strictly for read-only header inspection
                    trustLocalSelfSigned(this)
                }
            }
            try {
                val code = conn.responseCode
                val statusLine = conn.getHeaderField(null) ?: "HTTP $code ${conn.responseMessage.orEmpty()}".trim()
                val safeHeaders = linkedMapOf<String, String>()
                listOf("Server", "Content-Type", "WWW-Authenticate", "Content-Length", "Location", "SOAPServer", "SOAPAction").forEach { h ->
                    val v = conn.getHeaderField(h)
                    if (!v.isNullOrBlank()) safeHeaders[h] = v.take(120)
                }
                val stream = runCatching {
                    if (code in 200..399) conn.inputStream else conn.errorStream
                }.getOrNull()
                val rawBody = stream?.use { readLimitedText(it, MAX_BODY_READ_BYTES) }.orEmpty()
                val elapsed = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)

                Tr069HttpInspection(
                    scheme = scheme,
                    url = urlStr,
                    statusCode = code,
                    statusLine = statusLine,
                    serverHeader = conn.getHeaderField("Server")?.take(100),
                    contentType = conn.getHeaderField("Content-Type")?.take(100),
                    wwwAuthenticate = conn.getHeaderField("WWW-Authenticate")?.take(120),
                    headers = safeHeaders,
                    bodySnippet = sanitizeSnippet(rawBody),
                    methodUsed = "GET",
                    responseTimeMs = elapsed,
                    isEncrypted = useHttps
                )
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            val elapsed = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
            Tr069HttpInspection(
                scheme = scheme,
                url = urlStr,
                methodUsed = "GET",
                responseTimeMs = elapsed,
                isEncrypted = useHttps,
                error = "${e.javaClass.simpleName}: ${e.message ?: "no HTTP response"}"
            )
        }
    }

    private fun readLimitedText(inp: java.io.InputStream, maxBytes: Int): String {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (bos.size() < maxBytes) {
            val n = inp.read(buf, 0, minOf(buf.size, maxBytes - bos.size()))
            if (n <= 0) break
            bos.write(buf, 0, n)
        }
        return bos.toString(Charsets.UTF_8.name())
    }

    private fun sanitizeSnippet(raw: String): String? {
        val clean = raw.replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ")
            .trim()
            .take(MAX_SNIPPET_CHARS)
        return clean.takeIf { it.isNotBlank() }
    }

    private fun isClearlyWebServer(server: String): Boolean {
        val s = server.lowercase()
        return listOf("nginx", "apache", "iis", "cloudflare", "caddy", "node", "express", "uvicorn", "jetty", "tomcat")
            .any { it in s }
    }

    private fun detectUnrelatedHttpService(server: String, contentType: String, body: String): String? {
        val s = server.lowercase()
        val b = body.lowercase()
        val ct = contentType.lowercase()
        return when {
            "nginx" in s && "cwmp" !in b && "tr-069" !in b -> "Nginx Web Server ($server)"
            "apache" in s && "cwmp" !in b && "tr-069" !in b -> "Apache Web Server ($server)"
            "welcome to nginx" in b -> "Nginx Default Page"
            "apache2" in b && "default page" in b -> "Apache Default Page"
            "cloudflare" in s -> "Cloudflare HTTP Proxy"
            "application/json" in ct && "cwmp" !in b && "tr-069" !in b -> "JSON REST API"
            "<!doctype html" in b && "cwmp" !in b && "tr-069" !in b && "soap" !in b -> {
                val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(body)?.groupValues?.getOrNull(1)?.trim()?.take(48)
                if (!title.isNullOrBlank()) "Web Page: $title" else "Standard HTML Web Server"
            }
            else -> null
        }
    }

    private fun isIpv4Literal(text: String): Boolean =
        Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(text)

    private fun trustLocalSelfSigned(conn: HttpsURLConnection) {
        val tm = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS").apply { init(null, tm, SecureRandom()) }
        conn.sslSocketFactory = ctx.socketFactory
        conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
    }
}
