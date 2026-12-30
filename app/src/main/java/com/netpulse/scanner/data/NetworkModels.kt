package com.netpulse.scanner.data

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class ScanSpeed(val label: String, val timeoutMs: Int, val concurrency: Int, val description: String) {
    FAST("Fast", 260, 80, "Quick sweep across common ports (~6s)"),
    BALANCED("Balanced", 420, 64, "Recommended discovery + service fingerprinting (~12s)"),
    THOROUGH("Thorough", 700, 48, "Deep probing for sleepy phones & IoT (~22s)")
}

enum class DeviceCategory(val label: String) {
    ROUTER("Router / ONT"),
    PHONE("Phone / Mobile"),
    TABLET("Tablet"),
    LAPTOP_PC("PC / Laptop"),
    SMART_TV("Smart TV / Media"),
    CAMERA("IP Camera / CCTV"),
    PRINTER("Printer"),
    IOT("Smart Home / IoT"),
    SPEAKER("Speaker / Audio"),
    CONSOLE("Game Console"),
    NAS_SERVER("Server / NAS"),
    UNKNOWN("Unknown Device")
}

enum class TrustStatus(val label: String) {
    UNKNOWN("New"),
    TRUSTED("Trusted"),
    FAMILY("Family"),
    GUEST("Guest"),
    SUSPICIOUS("Suspicious")
}

enum class PortRisk(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

data class OpenPort(
    val port: Int,
    val service: String,
    val description: String,
    val risk: PortRisk,
    val banner: String? = null
)

data class NetworkDevice(
    val id: String, // MAC if available else IP
    val networkKey: String = "default",
    val ip: String,
    val mac: String? = null,
    val userCustomMac: String? = null,
    val hostname: String? = null,
    val mdnsName: String? = null,
    val ssdpFriendlyName: String? = null,
    val ssdpManufacturer: String? = null,
    val ssdpModel: String? = null,
    val netbiosName: String? = null,
    val httpTitle: String? = null,
    val httpServer: String? = null,
    val vendor: String? = null,
    val customName: String? = null,
    val notes: String? = null,
    val category: DeviceCategory = DeviceCategory.UNKNOWN,
    val customCategory: DeviceCategory? = null,
    val trustStatus: TrustStatus = TrustStatus.UNKNOWN,
    val isOnline: Boolean = true,
    val isGateway: Boolean = false,
    val isThisDevice: Boolean = false,
    val latencyMs: Int? = null,
    val openPorts: List<OpenPort> = emptyList(),
    val discoveredServices: List<String> = emptyList(),
    val discoverySources: List<String> = emptyList(),
    val firstSeenMs: Long = System.currentTimeMillis(),
    val lastSeenMs: Long = System.currentTimeMillis(),
    val seenCount: Int = 1,
    val isNewThisScan: Boolean = false
) {
    val displayName: String
        get() = when {
            !customName.isNullOrBlank() -> customName
            isGateway -> ssdpFriendlyName?.takeIf { it.isNotBlank() }
                ?: httpTitle?.takeIf { it.isNotBlank() && it.length < 48 }
                ?: "${vendor ?: "Wi-Fi"} Router / Gateway".trim()
            isThisDevice -> "${android.os.Build.MODEL} (This Phone)"
            !ssdpFriendlyName.isNullOrBlank() -> ssdpFriendlyName
            !mdnsName.isNullOrBlank() -> mdnsName
            !netbiosName.isNullOrBlank() -> netbiosName
            !httpTitle.isNullOrBlank() && httpTitle.length <= 42 -> httpTitle
            !hostname.isNullOrBlank() && hostname != ip -> hostname.substringBefore('.')
            !vendor.isNullOrBlank() -> "$vendor ${effectiveCategory.label.substringBefore(" /")}"
            else -> ip
        }

    val effectiveCategory: DeviceCategory
        get() = customCategory ?: category

    val effectiveMac: String?
        get() = userCustomMac?.takeIf { it.isNotBlank() } ?: mac?.takeIf { it.isNotBlank() }

    val highestRisk: PortRisk
        get() = when {
            openPorts.any { it.risk == PortRisk.HIGH } -> PortRisk.HIGH
            openPorts.any { it.risk == PortRisk.MEDIUM } -> PortRisk.MEDIUM
            else -> PortRisk.LOW
        }
}

data class NetworkInfo(
    val isConnected: Boolean = false,
    val connectionType: String = "Disconnected",
    val ssid: String? = null,
    val bssid: String? = null,
    val localIp: String = "",
    val gatewayIp: String = "",
    val subnetMask: String = "255.255.255.0",
    val prefixLength: Int = 24,
    val scanCidr: String = "",
    val dnsServers: List<String> = emptyList(),
    val linkSpeedMbps: Int = 0,
    val frequencyMhz: Int = 0,
    val rssiDbm: Int = -100,
    val publicIp: String? = null,
    val ispName: String? = null,
    val locationGranted: Boolean = false,
    val interfaceName: String? = null
) {
    val bandLabel: String
        get() = when {
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            frequencyMhz in 4900..5900 -> "5 GHz"
            frequencyMhz in 5925..7125 -> "6 GHz"
            else -> "LAN"
        }

    val estimatedChannel: Int?
        get() = when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
            frequencyMhz in 5180..5885 -> (frequencyMhz - 5000) / 5
            else -> null
        }

    val signalPercent: Int
        get() = when {
            rssiDbm <= -100 -> 0
            rssiDbm >= -50 -> 100
            else -> 2 * (rssiDbm + 100)
        }

    val signalQualityLabel: String
        get() = when {
            rssiDbm >= -55 -> "Excellent"
            rssiDbm >= -67 -> "Good"
            rssiDbm >= -76 -> "Fair"
            rssiDbm > -100 -> "Weak"
            else -> "No Signal"
        }

    val networkKey: String
        get() {
            val cleanSsid = ssid?.takeIf {
                it.isNotBlank() && !it.startsWith("Wi-Fi (grant", ignoreCase = true) && it != "<unknown ssid>"
            }?.trim()
            return when {
                !cleanSsid.isNullOrBlank() -> "net_${cleanSsid.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
                gatewayIp.isNotBlank() -> "gw_${gatewayIp.replace(".", "_")}"
                localIp.isNotBlank() -> "sub_${localIp.substringBeforeLast(".").replace(".", "_")}"
                else -> "unknown"
            }
        }

    val displayNetworkName: String
        get() = ssid?.takeIf { it.isNotBlank() && !it.startsWith("Wi-Fi (grant", ignoreCase = true) }
            ?: if (gatewayIp.isNotBlank()) "Router ($gatewayIp)" else connectionType
}

data class SavedNetworkProfile(
    val key: String,
    val name: String,
    val bssid: String? = null,
    val gatewayIp: String = "",
    val localIp: String = "",
    val subnetCidr: String = "",
    val bandLabel: String = "Wi-Fi",
    val lastScannedMs: Long = 0L,
    val deviceCount: Int = 0,
    val cameraCount: Int = 0,
    val securityScore: Int = 100
)

data class ScanProgress(
    val isScanning: Boolean = false,
    val phase: String = "",
    val progress: Float = 0f,
    val scannedHosts: Int = 0,
    val totalHosts: Int = 0,
    val foundCount: Int = 0,
    val durationMs: Long = 0L
)

data class ScanSnapshot(
    val timestampMs: Long,
    val networkKey: String = "default",
    val ssid: String,
    val totalDevices: Int,
    val onlineDevices: Int,
    val newDevices: Int,
    val avgLatencyMs: Int?,
    val securityScore: Int,
    val durationMs: Long
)

enum class EventType(val label: String) {
    NEW_DEVICE("New Device"),
    DEVICE_ONLINE("Online"),
    DEVICE_OFFLINE("Offline"),
    SECURITY_ALERT("Security"),
    SCAN_COMPLETE("Scan"),
    SPEED_TEST("Speed Test"),
    GATEWAY_ALERT("Gateway")
}

data class NetworkEvent(
    val id: String,
    val timestampMs: Long,
    val networkKey: String = "default",
    val type: EventType,
    val title: String,
    val message: String,
    val targetIp: String? = null
)

data class SpeedTestResult(
    val timestampMs: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val pingMs: Double,
    val jitterMs: Double,
    val serverLabel: String = "Cloudflare Edge"
)

data class PingSample(
    val seq: Int,
    val rttMs: Int?, // null = timeout/loss
    val timestampMs: Long
)

data class TracerouteHop(
    val hop: Int,
    val ip: String?,
    val hostname: String?,
    val rttMs: Double?,
    val reachedTarget: Boolean = false
)

data class DnsCompareResult(
    val serverLabel: String,
    val serverIp: String,
    val resolvedIps: List<String>,
    val latencyMs: Long?,
    val error: String? = null
)

data class NearbyWifiAp(
    val ssid: String,
    val bssid: String,
    val rssiDbm: Int,
    val frequencyMhz: Int,
    val channel: Int,
    val capabilities: String,
    val isCurrent: Boolean
)

enum class AccentPalette(val label: String) {
    BLUE("Signal Blue"),
    EMERALD("Emerald"),
    AMBER("Amber NVR"),
    GRAPHITE("Graphite")
}

enum class CameraStreamProtocol(val label: String) {
    RTSP("RTSP (Video + Audio)"),
    MJPEG("HTTP MJPEG (Webcam)"),
    HLS("HLS (.m3u8)"),
    SNAPSHOT("Snapshot Loop")
}

enum class CameraDecoderMode(val label: String) {
    AUTO("VLC HW"),
    LOW_LATENCY("Low Latency"),
    SOFTWARE("VLC SW")
}

enum class RtspTransport(val label: String) {
    TCP("TCP (Stable)"),
    UDP("UDP (Fast)")
}

enum class CameraPreset(
    val label: String,
    val protocol: CameraStreamProtocol,
    val defaultPort: Int,
    val pathTemplate: String,
    val subPathTemplate: String? = null,
    val audioPathTemplate: String? = null
) {
    GENERIC_RTSP("Generic RTSP", CameraStreamProtocol.RTSP, 554, "/stream1", "/stream2"),
    HIKVISION("Hikvision", CameraStreamProtocol.RTSP, 554, "/Streaming/Channels/101", "/Streaming/Channels/102"),
    DAHUA_CPPLUS("Dahua / CP Plus", CameraStreamProtocol.RTSP, 554, "/cam/realmonitor?channel=1&subtype=0", "/cam/realmonitor?channel=1&subtype=1"),
    TPLINK_TAPO("TP-Link Tapo", CameraStreamProtocol.RTSP, 554, "/stream1", "/stream2"),
    EZVIZ("EZVIZ", CameraStreamProtocol.RTSP, 554, "/h264_stream", "/h264_stream"),
    IP_WEBCAM("IP Webcam App", CameraStreamProtocol.MJPEG, 8080, "/video", null, "/audio.wav"),
    ESP32_CAM("ESP32-CAM", CameraStreamProtocol.MJPEG, 81, "/stream"),
    DROIDCAM("DroidCam", CameraStreamProtocol.MJPEG, 4747, "/video"),
    CUSTOM("Custom URL", CameraStreamProtocol.RTSP, 554, "/")
}

data class IpCamera(
    val id: String,
    val networkKey: String = "default",
    val name: String,
    val group: String = "Home",
    val ip: String,
    val port: Int = 554,
    val streamUrl: String,
    val subStreamUrl: String? = null,
    val audioUrl: String? = null,
    val snapshotUrl: String? = null,
    val username: String? = null,
    val password: String? = null,
    val protocol: CameraStreamProtocol = CameraStreamProtocol.RTSP,
    val preset: CameraPreset = CameraPreset.GENERIC_RTSP,
    val decoderMode: CameraDecoderMode = CameraDecoderMode.AUTO,
    val rtspTransport: RtspTransport = RtspTransport.TCP,
    val vendor: String? = null,
    val model: String? = null,
    val isOnline: Boolean = true,
    val autoDiscovered: Boolean = false,
    val hasAudio: Boolean = true,
    val lastSeenMs: Long = System.currentTimeMillis()
) {
    fun effectiveStreamUrl(useSubStream: Boolean = false): String {
        val raw = if (useSubStream && !subStreamUrl.isNullOrBlank()) subStreamUrl else streamUrl
        return injectCredentials(raw.trim(), username, password)
    }

    fun effectiveAudioUrl(): String? {
        val raw = audioUrl?.takeIf { it.isNotBlank() } ?: return null
        return injectCredentials(raw.trim(), username, password)
    }

    private fun injectCredentials(url: String, user: String?, pass: String?): String {
        if (user.isNullOrBlank() || url.contains("@")) return url
        val schemeIdx = url.indexOf("://")
        if (schemeIdx <= 0) return url
        val encUser = java.net.URLEncoder.encode(user, "UTF-8").replace("+", "%20")
        val encPass = java.net.URLEncoder.encode(pass.orEmpty(), "UTF-8").replace("+", "%20")
        return url.substring(0, schemeIdx + 3) + "$encUser:$encPass@" + url.substring(schemeIdx + 3)
    }
}

enum class AppMode(val label: String, val shortDesc: String) {
    HOME("Home", "Devices, CCTV, Router, Traffic & Wi-Fi"),
    DEV("Dev", "Inspector, Web Audit, cURL & Dev Toolkit"),
    SECURITY("Security", "Wi-Fi, Web & App Security Auditors"),
    PRO("Pro", "All Home + Dev + Security tools together")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPalette: AccentPalette = AccentPalette.BLUE,
    val appMode: AppMode = AppMode.PRO,
    val scanSpeed: ScanSpeed = ScanSpeed.BALANCED,
    val autoScanOnLaunch: Boolean = false,
    val backgroundMonitorEnabled: Boolean = false,
    val alertOnNewDevice: Boolean = true,
    val alertOnGatewayDown: Boolean = true
)

data class SecuritySummary(
    val score: Int,
    val grade: String,
    val issues: List<SecurityIssue>
)

data class SecurityIssue(
    val title: String,
    val detail: String,
    val severity: PortRisk
)
