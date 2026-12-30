package com.netpulse.scanner.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NetPulseRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("netpulse_store_v3", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val raw = prefs.getString("settings", null) ?: return AppSettings()
        return runCatching {
            val j = JSONObject(raw)
            AppSettings(
                themeMode = runCatching { ThemeMode.valueOf(j.optString("themeMode", "SYSTEM")) }.getOrDefault(ThemeMode.SYSTEM),
                accentPalette = runCatching { AccentPalette.valueOf(j.optString("accentPalette", "BLUE")) }.getOrDefault(AccentPalette.BLUE),
                appMode = runCatching { AppMode.valueOf(j.optString("appMode", "PRO")) }.getOrDefault(AppMode.PRO),
                scanSpeed = runCatching { ScanSpeed.valueOf(j.optString("scanSpeed", "BALANCED")) }.getOrDefault(ScanSpeed.BALANCED),
                autoScanOnLaunch = j.optBoolean("autoScanOnLaunch", false),
                backgroundMonitorEnabled = j.optBoolean("backgroundMonitorEnabled", false),
                alertOnNewDevice = j.optBoolean("alertOnNewDevice", true),
                alertOnGatewayDown = j.optBoolean("alertOnGatewayDown", true)
            )
        }.getOrDefault(AppSettings())
    }

    fun saveSettings(s: AppSettings) {
        val j = JSONObject().apply {
            put("themeMode", s.themeMode.name)
            put("accentPalette", s.accentPalette.name)
            put("appMode", s.appMode.name)
            put("scanSpeed", s.scanSpeed.name)
            put("autoScanOnLaunch", s.autoScanOnLaunch)
            put("backgroundMonitorEnabled", s.backgroundMonitorEnabled)
            put("alertOnNewDevice", s.alertOnNewDevice)
            put("alertOnGatewayDown", s.alertOnGatewayDown)
        }
        prefs.edit().putString("settings", j.toString()).apply()
    }

    fun loadNetworks(): List<SavedNetworkProfile> {
        val raw = prefs.getString("networks", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        SavedNetworkProfile(
                            key = j.getString("key"),
                            name = j.optString("name", "Wi-Fi"),
                            bssid = j.optString("bssid").takeIf { it.isNotBlank() },
                            gatewayIp = j.optString("gatewayIp"),
                            localIp = j.optString("localIp"),
                            subnetCidr = j.optString("subnetCidr"),
                            bandLabel = j.optString("bandLabel", "Wi-Fi"),
                            lastScannedMs = j.optLong("lastScannedMs", 0L),
                            deviceCount = j.optInt("deviceCount", 0),
                            cameraCount = j.optInt("cameraCount", 0),
                            securityScore = j.optInt("securityScore", 100)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveNetworks(networks: List<SavedNetworkProfile>) {
        val arr = JSONArray()
        networks.forEach { n ->
            arr.put(JSONObject().apply {
                put("key", n.key)
                put("name", n.name)
                put("bssid", n.bssid.orEmpty())
                put("gatewayIp", n.gatewayIp)
                put("localIp", n.localIp)
                put("subnetCidr", n.subnetCidr)
                put("bandLabel", n.bandLabel)
                put("lastScannedMs", n.lastScannedMs)
                put("deviceCount", n.deviceCount)
                put("cameraCount", n.cameraCount)
                put("securityScore", n.securityScore)
            })
        }
        prefs.edit().putString("networks", arr.toString()).apply()
    }

    fun loadCameras(): List<IpCamera> {
        val raw = prefs.getString("cameras", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        IpCamera(
                            id = j.getString("id"),
                            networkKey = j.optString("networkKey", "default"),
                            name = j.optString("name", "Camera"),
                            group = j.optString("group", "Home"),
                            ip = j.optString("ip"),
                            port = j.optInt("port", 554),
                            streamUrl = j.optString("streamUrl"),
                            subStreamUrl = j.optString("subStreamUrl").takeIf { it.isNotBlank() },
                            audioUrl = j.optString("audioUrl").takeIf { it.isNotBlank() },
                            snapshotUrl = j.optString("snapshotUrl").takeIf { it.isNotBlank() },
                            username = j.optString("username").takeIf { it.isNotBlank() },
                            password = j.optString("password").takeIf { it.isNotBlank() },
                            protocol = runCatching { CameraStreamProtocol.valueOf(j.optString("protocol", "RTSP")) }.getOrDefault(CameraStreamProtocol.RTSP),
                            preset = runCatching { CameraPreset.valueOf(j.optString("preset", "GENERIC_RTSP")) }.getOrDefault(CameraPreset.GENERIC_RTSP),
                            decoderMode = runCatching { CameraDecoderMode.valueOf(j.optString("decoderMode", "AUTO")) }.getOrDefault(CameraDecoderMode.AUTO),
                            rtspTransport = runCatching { RtspTransport.valueOf(j.optString("rtspTransport", "TCP")) }.getOrDefault(RtspTransport.TCP),
                            vendor = j.optString("vendor").takeIf { it.isNotBlank() },
                            model = j.optString("model").takeIf { it.isNotBlank() },
                            isOnline = j.optBoolean("isOnline", true),
                            autoDiscovered = j.optBoolean("autoDiscovered", false),
                            hasAudio = j.optBoolean("hasAudio", true),
                            lastSeenMs = j.optLong("lastSeenMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCameras(cameras: List<IpCamera>) {
        val arr = JSONArray()
        cameras.forEach { cam ->
            arr.put(JSONObject().apply {
                put("id", cam.id)
                put("networkKey", cam.networkKey)
                put("name", cam.name)
                put("group", cam.group)
                put("ip", cam.ip)
                put("port", cam.port)
                put("streamUrl", cam.streamUrl)
                put("subStreamUrl", cam.subStreamUrl.orEmpty())
                put("audioUrl", cam.audioUrl.orEmpty())
                put("snapshotUrl", cam.snapshotUrl.orEmpty())
                put("username", cam.username.orEmpty())
                put("password", cam.password.orEmpty())
                put("protocol", cam.protocol.name)
                put("preset", cam.preset.name)
                put("decoderMode", cam.decoderMode.name)
                put("rtspTransport", cam.rtspTransport.name)
                put("vendor", cam.vendor.orEmpty())
                put("model", cam.model.orEmpty())
                put("isOnline", cam.isOnline)
                put("autoDiscovered", cam.autoDiscovered)
                put("hasAudio", cam.hasAudio)
                put("lastSeenMs", cam.lastSeenMs)
            })
        }
        prefs.edit().putString("cameras", arr.toString()).apply()
    }

    fun loadDevices(): List<NetworkDevice> {
        val raw = prefs.getString("devices", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    val ports = mutableListOf<OpenPort>()
                    val pArr = j.optJSONArray("openPorts")
                    if (pArr != null) {
                        for (k in 0 until pArr.length()) {
                            val pj = pArr.getJSONObject(k)
                            ports.add(
                                OpenPort(
                                    port = pj.getInt("port"),
                                    service = pj.optString("service"),
                                    description = pj.optString("description"),
                                    risk = runCatching { PortRisk.valueOf(pj.optString("risk", "LOW")) }.getOrDefault(PortRisk.LOW),
                                    banner = pj.optString("banner").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                    add(
                        NetworkDevice(
                            id = j.getString("id"),
                            networkKey = j.optString("networkKey", "default"),
                            ip = j.getString("ip"),
                            mac = j.optString("mac").takeIf { it.isNotBlank() },
                            userCustomMac = j.optString("userCustomMac").takeIf { it.isNotBlank() },
                            hostname = j.optString("hostname").takeIf { it.isNotBlank() },
                            mdnsName = j.optString("mdnsName").takeIf { it.isNotBlank() },
                            ssdpFriendlyName = j.optString("ssdpFriendlyName").takeIf { it.isNotBlank() },
                            ssdpManufacturer = j.optString("ssdpManufacturer").takeIf { it.isNotBlank() },
                            ssdpModel = j.optString("ssdpModel").takeIf { it.isNotBlank() },
                            netbiosName = j.optString("netbiosName").takeIf { it.isNotBlank() },
                            httpTitle = j.optString("httpTitle").takeIf { it.isNotBlank() },
                            httpServer = j.optString("httpServer").takeIf { it.isNotBlank() },
                            vendor = j.optString("vendor").takeIf { it.isNotBlank() },
                            customName = j.optString("customName").takeIf { it.isNotBlank() },
                            notes = j.optString("notes").takeIf { it.isNotBlank() },
                            category = runCatching { DeviceCategory.valueOf(j.optString("category", "UNKNOWN")) }.getOrDefault(DeviceCategory.UNKNOWN),
                            customCategory = j.optString("customCategory").takeIf { it.isNotBlank() }?.let {
                                runCatching { DeviceCategory.valueOf(it) }.getOrNull()
                            },
                            trustStatus = runCatching { TrustStatus.valueOf(j.optString("trustStatus", "UNKNOWN")) }.getOrDefault(TrustStatus.UNKNOWN),
                            isOnline = false,
                            isGateway = j.optBoolean("isGateway", false),
                            isThisDevice = j.optBoolean("isThisDevice", false),
                            latencyMs = if (j.has("latencyMs") && !j.isNull("latencyMs")) j.getInt("latencyMs") else null,
                            openPorts = ports,
                            discoveredServices = jsonArrayToList(j.optJSONArray("discoveredServices")),
                            discoverySources = jsonArrayToList(j.optJSONArray("discoverySources")),
                            firstSeenMs = j.optLong("firstSeenMs", System.currentTimeMillis()),
                            lastSeenMs = j.optLong("lastSeenMs", System.currentTimeMillis()),
                            seenCount = j.optInt("seenCount", 1),
                            isNewThisScan = false
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDevices(devices: Collection<NetworkDevice>) {
        val arr = JSONArray()
        devices.forEach { d ->
            val j = JSONObject().apply {
                put("id", d.id)
                put("networkKey", d.networkKey)
                put("ip", d.ip)
                put("mac", d.mac.orEmpty())
                put("userCustomMac", d.userCustomMac.orEmpty())
                put("hostname", d.hostname.orEmpty())
                put("mdnsName", d.mdnsName.orEmpty())
                put("ssdpFriendlyName", d.ssdpFriendlyName.orEmpty())
                put("ssdpManufacturer", d.ssdpManufacturer.orEmpty())
                put("ssdpModel", d.ssdpModel.orEmpty())
                put("netbiosName", d.netbiosName.orEmpty())
                put("httpTitle", d.httpTitle.orEmpty())
                put("httpServer", d.httpServer.orEmpty())
                put("vendor", d.vendor.orEmpty())
                put("customName", d.customName.orEmpty())
                put("notes", d.notes.orEmpty())
                put("category", d.category.name)
                put("customCategory", d.customCategory?.name.orEmpty())
                put("trustStatus", d.trustStatus.name)
                put("isGateway", d.isGateway)
                put("isThisDevice", d.isThisDevice)
                if (d.latencyMs != null) put("latencyMs", d.latencyMs)
                put("firstSeenMs", d.firstSeenMs)
                put("lastSeenMs", d.lastSeenMs)
                put("seenCount", d.seenCount)
                val pArr = JSONArray()
                d.openPorts.forEach { p ->
                    pArr.put(JSONObject().apply {
                        put("port", p.port)
                        put("service", p.service)
                        put("description", p.description)
                        put("risk", p.risk.name)
                        put("banner", p.banner.orEmpty())
                    })
                }
                put("openPorts", pArr)
                put("discoveredServices", JSONArray(d.discoveredServices))
                put("discoverySources", JSONArray(d.discoverySources))
            }
            arr.put(j)
        }
        prefs.edit().putString("devices", arr.toString()).apply()
    }

    fun loadEvents(): List<NetworkEvent> {
        val raw = prefs.getString("events", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        NetworkEvent(
                            id = j.getString("id"),
                            timestampMs = j.getLong("timestampMs"),
                            networkKey = j.optString("networkKey", "default"),
                            type = runCatching { EventType.valueOf(j.optString("type", "SCAN_COMPLETE")) }.getOrDefault(EventType.SCAN_COMPLETE),
                            title = j.getString("title"),
                            message = j.getString("message"),
                            targetIp = j.optString("targetIp").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveEvents(events: List<NetworkEvent>) {
        val arr = JSONArray()
        events.take(200).forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("timestampMs", e.timestampMs)
                put("networkKey", e.networkKey)
                put("type", e.type.name)
                put("title", e.title)
                put("message", e.message)
                put("targetIp", e.targetIp.orEmpty())
            })
        }
        prefs.edit().putString("events", arr.toString()).apply()
    }

    fun loadSnapshots(): List<ScanSnapshot> {
        val raw = prefs.getString("snapshots", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        ScanSnapshot(
                            timestampMs = j.getLong("timestampMs"),
                            networkKey = j.optString("networkKey", "default"),
                            ssid = j.optString("ssid"),
                            totalDevices = j.getInt("totalDevices"),
                            onlineDevices = j.getInt("onlineDevices"),
                            newDevices = j.getInt("newDevices"),
                            avgLatencyMs = if (j.has("avgLatencyMs") && !j.isNull("avgLatencyMs")) j.getInt("avgLatencyMs") else null,
                            securityScore = j.optInt("securityScore", 100),
                            durationMs = j.optLong("durationMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveSnapshots(list: List<ScanSnapshot>) {
        val arr = JSONArray()
        list.take(60).forEach { s ->
            arr.put(JSONObject().apply {
                put("timestampMs", s.timestampMs)
                put("networkKey", s.networkKey)
                put("ssid", s.ssid)
                put("totalDevices", s.totalDevices)
                put("onlineDevices", s.onlineDevices)
                put("newDevices", s.newDevices)
                if (s.avgLatencyMs != null) put("avgLatencyMs", s.avgLatencyMs)
                put("securityScore", s.securityScore)
                put("durationMs", s.durationMs)
            })
        }
        prefs.edit().putString("snapshots", arr.toString()).apply()
    }

    fun loadSpeedTests(): List<SpeedTestResult> {
        val raw = prefs.getString("speedTests", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        SpeedTestResult(
                            timestampMs = j.getLong("timestampMs"),
                            downloadMbps = j.getDouble("downloadMbps"),
                            uploadMbps = j.getDouble("uploadMbps"),
                            pingMs = j.getDouble("pingMs"),
                            jitterMs = j.getDouble("jitterMs"),
                            serverLabel = j.optString("serverLabel", "Cloudflare Edge")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveSpeedTests(list: List<SpeedTestResult>) {
        val arr = JSONArray()
        list.take(30).forEach { s ->
            arr.put(JSONObject().apply {
                put("timestampMs", s.timestampMs)
                put("downloadMbps", s.downloadMbps)
                put("uploadMbps", s.uploadMbps)
                put("pingMs", s.pingMs)
                put("jitterMs", s.jitterMs)
                put("serverLabel", s.serverLabel)
            })
        }
        prefs.edit().putString("speedTests", arr.toString()).apply()
    }

    fun exportReportFile(
        networkName: String,
        devices: List<NetworkDevice>,
        events: List<NetworkEvent>
    ): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeNet = networkName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(20)
        val file = File(dir, "netpulse_${safeNet}_$stamp.json")
        val root = JSONObject().apply {
            put("app", "NetPulse")
            put("network", networkName)
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            val dArr = JSONArray()
            devices.forEach { d ->
                dArr.put(JSONObject().apply {
                    put("name", d.displayName)
                    put("ip", d.ip)
                    put("mac", d.effectiveMac.orEmpty())
                    put("vendor", d.vendor.orEmpty())
                    put("category", d.effectiveCategory.label)
                    put("trustStatus", d.trustStatus.label)
                    put("online", d.isOnline)
                    put("latencyMs", d.latencyMs ?: JSONObject.NULL)
                    put("openPorts", JSONArray(d.openPorts.map { "${it.port}/${it.service}" }))
                })
            }
            put("devices", dArr)
            put("events", JSONArray(events.take(50).map { "${it.type.label}: ${it.title} - ${it.message}" }))
        }
        file.writeText(root.toString(2))
        return file
    }

    fun loadTr069History(targetKey: String): List<com.netpulse.scanner.tr069.Tr069HistoryEntry> {
        val raw = prefs.getString("tr069_hist_$targetKey", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    add(
                        com.netpulse.scanner.tr069.Tr069HistoryEntry(
                            timestampMs = j.optLong("timestampMs", 0L),
                            ip = j.optString("ip"),
                            port = j.optInt("port", 7547),
                            tcpState = runCatching {
                                com.netpulse.scanner.tr069.TcpPortState.valueOf(j.optString("tcpState", "ERROR"))
                            }.getOrDefault(com.netpulse.scanner.tr069.TcpPortState.ERROR),
                            confidence = runCatching {
                                com.netpulse.scanner.tr069.Tr069Confidence.valueOf(j.optString("confidence", "ERROR"))
                            }.getOrDefault(com.netpulse.scanner.tr069.Tr069Confidence.ERROR),
                            responseTimeMs = if (j.has("responseTimeMs") && !j.isNull("responseTimeMs")) j.getInt("responseTimeMs") else null,
                            httpStatusCode = if (j.has("httpStatusCode") && !j.isNull("httpStatusCode")) j.getInt("httpStatusCode") else null,
                            summary = j.optString("summary")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveTr069History(
        targetKey: String,
        entries: List<com.netpulse.scanner.tr069.Tr069HistoryEntry>
    ) {
        val arr = JSONArray()
        entries.take(30).forEach { e ->
            arr.put(JSONObject().apply {
                put("timestampMs", e.timestampMs)
                put("ip", e.ip)
                put("port", e.port)
                put("tcpState", e.tcpState.name)
                put("confidence", e.confidence.name)
                put("responseTimeMs", e.responseTimeMs ?: JSONObject.NULL)
                put("httpStatusCode", e.httpStatusCode ?: JSONObject.NULL)
                put("summary", e.summary)
            })
        }
        prefs.edit().putString("tr069_hist_$targetKey", arr.toString()).apply()
    }

    fun clearTr069History(targetKey: String) {
        prefs.edit().remove("tr069_hist_$targetKey").apply()
    }

    fun clearHistory() {
        prefs.edit()
            .remove("events")
            .remove("snapshots")
            .remove("speedTests")
            .apply()
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
    }
}
