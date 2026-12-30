package com.netpulse.scanner.tr069

enum class Tr069Confidence(val label: String, val shortLabel: String) {
    CONFIRMED("Confirmed TR-069 / CWMP", "Confirmed"),
    LIKELY("Likely TR-069 / CWMP", "Likely"),
    SUSPECTED("Suspected — Port Open Only", "Suspected"),
    NOT_TR069("Not TR-069 Service", "Not TR-069"),
    UNREACHABLE("Port Closed / Unreachable", "Unreachable"),
    ERROR("Inspection Error", "Error")
}

enum class TcpPortState(val label: String) {
    OPEN("Open"),
    CLOSED("Closed"),
    TIMEOUT("Timeout"),
    ERROR("Error")
}

enum class CapabilityVerification(val label: String) {
    NOT_VERIFIED("Not Verified"),
    OBSERVED("Observed")
}

data class CapabilityStatusItem(
    val name: String,
    val status: CapabilityVerification = CapabilityVerification.NOT_VERIFIED,
    val evidenceNote: String
)

data class Tr069Capabilities(
    val remoteConfiguration: CapabilityStatusItem = CapabilityStatusItem(
        name = "Remote Configuration",
        status = CapabilityVerification.NOT_VERIFIED,
        evidenceNote = "An open port does not prove remote configuration is enabled or accessible."
    ),
    val firmwareManagement: CapabilityStatusItem = CapabilityStatusItem(
        name = "Firmware Management",
        status = CapabilityVerification.NOT_VERIFIED,
        evidenceNote = "Firmware download/update RPCs cannot be verified with read-only inspection."
    ),
    val deviceProvisioning: CapabilityStatusItem = CapabilityStatusItem(
        name = "Device Provisioning",
        status = CapabilityVerification.NOT_VERIFIED,
        evidenceNote = "Zero-touch provisioning occurs with an ISP ACS server; not observable passively."
    ),
    val remoteDiagnostics: CapabilityStatusItem = CapabilityStatusItem(
        name = "Remote Diagnostics",
        status = CapabilityVerification.NOT_VERIFIED,
        evidenceNote = "Diagnostic RPCs require authenticated ACS sessions; not executed by NetPulse."
    ),
    val acsConnectivity: CapabilityStatusItem = CapabilityStatusItem(
        name = "ACS Connectivity",
        status = CapabilityVerification.NOT_VERIFIED,
        evidenceNote = "Outbound CPE-to-ACS connections are not visible from a peer LAN phone."
    )
) {
    fun asList(): List<CapabilityStatusItem> = listOf(
        remoteConfiguration,
        firmwareManagement,
        deviceProvisioning,
        remoteDiagnostics,
        acsConnectivity
    )
}

data class Tr069HttpInspection(
    val scheme: String,
    val url: String,
    val statusCode: Int? = null,
    val statusLine: String? = null,
    val serverHeader: String? = null,
    val contentType: String? = null,
    val wwwAuthenticate: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val bodySnippet: String? = null,
    val methodUsed: String = "GET",
    val responseTimeMs: Long? = null,
    val isEncrypted: Boolean = false,
    val error: String? = null
)

data class Tr069DnsResult(
    val target: String,
    val resolvedIps: List<String> = emptyList(),
    val reverseHostname: String? = null,
    val latencyMs: Long? = null,
    val error: String? = null
)

enum class Tr069SecuritySeverity(val label: String) {
    GOOD("Good"),
    INFO("Info"),
    WARN("Caution"),
    HIGH("Risk")
}

data class Tr069SecurityFinding(
    val id: String,
    val title: String,
    val explanation: String,
    val recommendation: String,
    val severity: Tr069SecuritySeverity
)

data class Tr069HistoryEntry(
    val timestampMs: Long,
    val ip: String,
    val port: Int,
    val tcpState: TcpPortState,
    val confidence: Tr069Confidence,
    val responseTimeMs: Int? = null,
    val httpStatusCode: Int? = null,
    val summary: String
)

data class Tr069EducationTopic(
    val id: String,
    val title: String,
    val summary: String,
    val details: String
)

data class Tr069InspectionReport(
    val ip: String,
    val hostname: String?,
    val port: Int,
    val tcpState: TcpPortState,
    val tcpLatencyMs: Int?,
    val reachabilityPingMs: Int?,
    val confidence: Tr069Confidence,
    val confidenceReasons: List<String>,
    val protocolSummary: String,
    val detectedServiceLabel: String,
    val httpInspection: Tr069HttpInspection?,
    val httpsInspection: Tr069HttpInspection?,
    val dns: Tr069DnsResult,
    val capabilities: Tr069Capabilities,
    val securityStatusLabel: String,
    val securityFindings: List<Tr069SecurityFinding>,
    val inspectedAtMs: Long,
    val error: String? = null
)
