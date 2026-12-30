package com.netpulse.scanner

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.scanner.data.AccentPalette
import com.netpulse.scanner.data.AppSettings
import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.DnsCompareResult
import com.netpulse.scanner.data.EventType
import com.netpulse.scanner.data.IpCamera
import com.netpulse.scanner.data.NearbyWifiAp
import com.netpulse.scanner.data.NetPulseRepository
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.NetworkEvent
import com.netpulse.scanner.data.NetworkInfo
import com.netpulse.scanner.data.OpenPort
import com.netpulse.scanner.data.PingSample
import com.netpulse.scanner.data.SavedNetworkProfile
import com.netpulse.scanner.data.ScanProgress
import com.netpulse.scanner.data.ScanSnapshot
import com.netpulse.scanner.data.ScanSpeed
import com.netpulse.scanner.data.SecuritySummary
import com.netpulse.scanner.data.SpeedTestResult
import com.netpulse.scanner.data.ThemeMode
import com.netpulse.scanner.data.TracerouteHop
import com.netpulse.scanner.data.TrustStatus
import com.netpulse.scanner.monitor.AlertNotifier
import com.netpulse.scanner.monitor.BackgroundMonitorWorker
import com.netpulse.scanner.network.CameraDiscoveryEngine
import com.netpulse.scanner.network.DeviceDiscoveryEngine
import com.netpulse.scanner.network.DiagnosticsEngine
import com.netpulse.scanner.network.NetworkInfoProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class SpeedTestUiState(
    val running: Boolean = false,
    val stage: String = "Ready",
    val liveMbps: Double = 0.0,
    val progress: Float = 0f,
    val latest: SpeedTestResult? = null,
    val error: String? = null
)

data class PortScanUiState(
    val running: Boolean = false,
    val target: String = "",
    val progress: Float = 0f,
    val openPorts: List<OpenPort> = emptyList(),
    val completed: Boolean = false,
    val error: String? = null
)

data class NetPulseUiState(
    val networkInfo: NetworkInfo = NetworkInfo(),
    val savedNetworks: List<SavedNetworkProfile> = emptyList(),
    val selectedNetworkKey: String? = null,
    val allDevices: List<NetworkDevice> = emptyList(),
    val allCameras: List<IpCamera> = emptyList(),
    val allEvents: List<NetworkEvent> = emptyList(),
    val allSnapshots: List<ScanSnapshot> = emptyList(),
    val speedTests: List<SpeedTestResult> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val scanProgress: ScanProgress = ScanProgress(),
    val security: SecuritySummary = SecuritySummary(100, "A", emptyList()),
    val gatewayLatencyHistory: List<Int> = emptyList(),
    val gatewayLatencyMs: Int? = null,
    val internetLatencyMs: Int? = null,
    val speedTest: SpeedTestUiState = SpeedTestUiState(),
    val portScan: PortScanUiState = PortScanUiState(),
    val pingTarget: String = "",
    val pingRunning: Boolean = false,
    val pingSamples: List<PingSample> = emptyList(),
    val tracerouteRunning: Boolean = false,
    val tracerouteHops: List<TracerouteHop> = emptyList(),
    val dnsRunning: Boolean = false,
    val dnsResults: List<DnsCompareResult> = emptyList(),
    val nearbyWifi: List<NearbyWifiAp> = emptyList(),
    val devicePingSamples: List<PingSample> = emptyList(),
    val devicePingRunning: Boolean = false,
    val cameraScanRunning: Boolean = false,
    val cameraScanStatus: String = "",
    val statusMessage: String? = null
) {
    val activeNetworkProfile: SavedNetworkProfile?
        get() = selectedNetworkKey?.let { key -> savedNetworks.firstOrNull { it.key == key } }

    val isViewingConnectedNetwork: Boolean
        get() = networkInfo.isConnected && selectedNetworkKey == networkInfo.networkKey

    val devices: List<NetworkDevice>
        get() = selectedNetworkKey?.let { key -> allDevices.filter { it.networkKey == key } } ?: emptyList()

    val cameras: List<IpCamera>
        get() = selectedNetworkKey?.let { key -> allCameras.filter { it.networkKey == key } } ?: emptyList()

    val events: List<NetworkEvent>
        get() = selectedNetworkKey?.let { key -> allEvents.filter { it.networkKey == key } } ?: allEvents

    val snapshots: List<ScanSnapshot>
        get() = selectedNetworkKey?.let { key -> allSnapshots.filter { it.networkKey == key } } ?: allSnapshots

    val onlineCount: Int get() = devices.count { it.isOnline }
    val newCount: Int get() = devices.count { it.isOnline && it.trustStatus == TrustStatus.UNKNOWN && !it.isGateway && !it.isThisDevice }
    val trustedCount: Int get() = devices.count { it.trustStatus == TrustStatus.TRUSTED || it.trustStatus == TrustStatus.FAMILY }
    val suspiciousCount: Int get() = devices.count { it.trustStatus == TrustStatus.SUSPICIOUS }
}

class NetPulseViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = NetPulseRepository(application)
    private val infoProvider = NetworkInfoProvider(application)
    private val discoveryEngine = DeviceDiscoveryEngine(application)
    val proxyServer = com.netpulse.scanner.inspector.LocalHttpProxyServer(application)

    private val _state = MutableStateFlow(NetPulseUiState())
    val state: StateFlow<NetPulseUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var pingJob: Job? = null
    private var traceJob: Job? = null
    private var devicePingJob: Job? = null

    init {
        val settings = repo.loadSettings()
        val savedNetworks = repo.loadNetworks()
        val savedDevices = repo.loadDevices()
        val savedCameras = repo.loadCameras()
        val events = repo.loadEvents()
        val snapshots = repo.loadSnapshots()
        val speedTests = repo.loadSpeedTests()
        val info = infoProvider.getCurrentNetworkInfo()

        _state.value = NetPulseUiState(
            networkInfo = info,
            savedNetworks = savedNetworks,
            selectedNetworkKey = null, // ALWAYS start on Networks Hub — never auto-scan!
            allDevices = savedDevices,
            allCameras = savedCameras,
            allEvents = events,
            allSnapshots = snapshots,
            speedTests = speedTests,
            settings = settings,
            speedTest = SpeedTestUiState(latest = speedTests.firstOrNull()),
            pingTarget = info.gatewayIp.ifBlank { "1.1.1.1" }
        )

        // Ensure connected network info is fresh without launching any subnet scan
        refreshNetworkInfo(fetchPublic = false)
    }

    fun onPermissionsUpdated() {
        refreshNetworkInfo(fetchPublic = true)
        refreshNearbyWifi()
    }

    fun selectNetwork(key: String) {
        val info = infoProvider.getCurrentNetworkInfo()
        val existing = _state.value.savedNetworks.toMutableList()
        if (info.isConnected && key == info.networkKey && existing.none { it.key == key }) {
            existing.add(
                0,
                SavedNetworkProfile(
                    key = key,
                    name = info.displayNetworkName,
                    bssid = info.bssid,
                    gatewayIp = info.gatewayIp,
                    localIp = info.localIp,
                    subnetCidr = info.scanCidr,
                    bandLabel = info.bandLabel
                )
            )
            repo.saveNetworks(existing)
        }
        val scopedDevices = _state.value.allDevices.filter { it.networkKey == key }
        val sec = DiagnosticsEngine.analyzeSecurity(scopedDevices, _state.value.gatewayLatencyMs)
        _state.update {
            it.copy(
                networkInfo = info.copy(publicIp = it.networkInfo.publicIp, ispName = it.networkInfo.ispName),
                savedNetworks = existing,
                selectedNetworkKey = key,
                security = sec,
                pingTarget = existing.firstOrNull { n -> n.key == key }?.gatewayIp?.ifBlank { "1.1.1.1" } ?: "1.1.1.1"
            )
        }
    }

    fun exitNetwork() {
        stopScan()
        _state.update { it.copy(selectedNetworkKey = null) }
    }

    fun deleteNetwork(key: String) {
        val nets = _state.value.savedNetworks.filterNot { it.key == key }
        val devs = _state.value.allDevices.filterNot { it.networkKey == key }
        val cams = _state.value.allCameras.filterNot { it.networkKey == key }
        val evs = _state.value.allEvents.filterNot { it.networkKey == key }
        val snaps = _state.value.allSnapshots.filterNot { it.networkKey == key }
        repo.saveNetworks(nets)
        repo.saveDevices(devs)
        repo.saveCameras(cams)
        repo.saveEvents(evs)
        repo.saveSnapshots(snaps)
        _state.update {
            it.copy(
                savedNetworks = nets,
                allDevices = devs,
                allCameras = cams,
                allEvents = evs,
                allSnapshots = snaps,
                selectedNetworkKey = if (it.selectedNetworkKey == key) null else it.selectedNetworkKey
            )
        }
        showMessage("Network removed")
    }

    fun refreshNetworkInfo(fetchPublic: Boolean = false) {
        val info = infoProvider.getCurrentNetworkInfo()
        _state.update { current ->
            current.copy(
                networkInfo = info.copy(
                    publicIp = current.networkInfo.publicIp,
                    ispName = current.networkInfo.ispName
                ),
                pingTarget = if (current.pingTarget.isBlank()) info.gatewayIp.ifBlank { "1.1.1.1" } else current.pingTarget
            )
        }
        if (info.isConnected && fetchPublic) {
            viewModelScope.launch {
                val (pubIp, isp) = infoProvider.fetchPublicIpInfo()
                if (pubIp != null || isp != null) {
                    _state.update {
                        it.copy(networkInfo = it.networkInfo.copy(publicIp = pubIp, ispName = isp))
                    }
                }
            }
        }
    }

    fun startNetworkScan() {
        if (_state.value.scanProgress.isScanning) return
        val info = infoProvider.getCurrentNetworkInfo()
        _state.update {
            it.copy(networkInfo = info.copy(publicIp = it.networkInfo.publicIp, ispName = it.networkInfo.ispName))
        }
        if (!info.isConnected || info.localIp.isBlank()) {
            showMessage("Connect to Wi-Fi first to scan devices.")
            return
        }

        val targetKey = info.networkKey
        // Keep the user scoped to the connected network when scanning
        if (_state.value.selectedNetworkKey != targetKey) {
            selectNetwork(targetKey)
        }

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val existingForNet = _state.value.allDevices
                .filter { it.networkKey == targetKey }
                .associateBy { it.id }
            val hadPrev = existingForNet.isNotEmpty()

            _state.update {
                it.copy(
                    scanProgress = ScanProgress(
                        isScanning = true,
                        phase = "Scanning ${info.displayNetworkName}...",
                        progress = 0.02f,
                        totalHosts = 254
                    )
                )
            }

            val (rawFound, durationMs) = discoveryEngine.runFullScan(
                networkInfo = info,
                scanSpeed = _state.value.settings.scanSpeed,
                existingDevices = existingForNet
            ) { phase, progress, scanned, total, found ->
                _state.update {
                    it.copy(
                        scanProgress = ScanProgress(
                            isScanning = true,
                            phase = phase,
                            progress = progress,
                            scannedHosts = scanned,
                            totalHosts = total,
                            foundCount = found
                        )
                    )
                }
            }

            // Stamp every discovered device with THIS networkKey (scoped ID prevents cross-network collision!)
            val discovered = rawFound.map { d ->
                val scopedId = if (d.id.startsWith("${targetKey}::")) d.id else "${targetKey}::${d.id}"
                d.copy(id = scopedId, networkKey = targetKey)
            }

            val foundIds = discovered.map { it.id }.toSet()
            val foundIps = discovered.map { it.ip }.toSet()
            val offlineForNet = existingForNet.values
                .filter { it.id !in foundIds && it.ip !in foundIps }
                .map { it.copy(isOnline = false, isNewThisScan = false) }

            val updatedNetDevices = (discovered + offlineForNet).sortedWith(
                compareByDescending<NetworkDevice> { it.isGateway }
                    .thenByDescending { it.isThisDevice }
                    .thenByDescending { it.isOnline }
                    .thenBy { ipSortKey(it.ip) }
            )

            val otherNetDevices = _state.value.allDevices.filterNot { it.networkKey == targetKey }
            val allMerged = otherNetDevices + updatedNetDevices

            val newOnes = discovered.filter { it.isNewThisScan }
            val avgLat = discovered.mapNotNull { it.latencyMs }.takeIf { it.isNotEmpty() }?.average()?.toInt()
            val gwLat = discovered.firstOrNull { it.isGateway }?.latencyMs ?: _state.value.gatewayLatencyMs
            val sec = DiagnosticsEngine.analyzeSecurity(updatedNetDevices, gwLat)
            val now = System.currentTimeMillis()

            val camCount = _state.value.allCameras.count { it.networkKey == targetKey }
            val updatedProfile = SavedNetworkProfile(
                key = targetKey,
                name = info.displayNetworkName,
                bssid = info.bssid,
                gatewayIp = info.gatewayIp,
                localIp = info.localIp,
                subnetCidr = info.scanCidr,
                bandLabel = info.bandLabel,
                lastScannedMs = now,
                deviceCount = updatedNetDevices.size,
                cameraCount = camCount,
                securityScore = sec.score
            )
            val updatedNets = (listOf(updatedProfile) + _state.value.savedNetworks.filterNot { it.key == targetKey })

            val newEvents = mutableListOf<NetworkEvent>()
            if (hadPrev && newOnes.isNotEmpty()) {
                newOnes.forEach { d ->
                    newEvents.add(
                        NetworkEvent(
                            id = UUID.randomUUID().toString(),
                            timestampMs = now,
                            networkKey = targetKey,
                            type = EventType.NEW_DEVICE,
                            title = "New device on ${info.displayNetworkName}",
                            message = "${d.displayName} (${d.ip}) joined.",
                            targetIp = d.ip
                        )
                    )
                }
                if (_state.value.settings.alertOnNewDevice) {
                    AlertNotifier.notify(
                        getApplication(),
                        2001,
                        "New device on ${info.displayNetworkName}",
                        if (newOnes.size == 1) "${newOnes.first().displayName} (${newOnes.first().ip}) joined."
                        else "${newOnes.size} new devices detected."
                    )
                }
            }
            newEvents.add(
                NetworkEvent(
                    id = UUID.randomUUID().toString(),
                    timestampMs = now,
                    networkKey = targetKey,
                    type = EventType.SCAN_COMPLETE,
                    title = "Scan completed",
                    message = "${discovered.size} online device${if (discovered.size == 1) "" else "s"} on ${info.displayNetworkName} (${"%.1f".format(durationMs / 1000.0)}s)."
                )
            )

            val snapshot = ScanSnapshot(
                timestampMs = now,
                networkKey = targetKey,
                ssid = info.displayNetworkName,
                totalDevices = updatedNetDevices.size,
                onlineDevices = discovered.size,
                newDevices = newOnes.size,
                avgLatencyMs = avgLat,
                securityScore = sec.score,
                durationMs = durationMs
            )

            val allEvents = (newEvents + _state.value.allEvents).take(200)
            val allSnapshots = (listOf(snapshot) + _state.value.allSnapshots).take(60)

            repo.saveNetworks(updatedNets)
            repo.saveDevices(allMerged)
            repo.saveEvents(allEvents)
            repo.saveSnapshots(allSnapshots)

            _state.update {
                it.copy(
                    savedNetworks = updatedNets,
                    allDevices = allMerged,
                    allEvents = allEvents,
                    allSnapshots = allSnapshots,
                    security = sec,
                    gatewayLatencyMs = gwLat ?: it.gatewayLatencyMs,
                    gatewayLatencyHistory = if (gwLat != null) (it.gatewayLatencyHistory + gwLat).takeLast(24) else it.gatewayLatencyHistory,
                    scanProgress = ScanProgress(
                        isScanning = false,
                        phase = "Complete",
                        progress = 1f,
                        scannedHosts = 254,
                        totalHosts = 254,
                        foundCount = discovered.size,
                        durationMs = durationMs
                    )
                )
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        _state.update { it.copy(scanProgress = ScanProgress(isScanning = false, phase = "Cancelled")) }
    }

    fun updateDevice(
        deviceId: String,
        customName: String?,
        customCategory: DeviceCategory?,
        trustStatus: TrustStatus,
        customMac: String?,
        notes: String?
    ) {
        val updated = _state.value.allDevices.map { d ->
            if (d.id == deviceId) {
                d.copy(
                    customName = customName?.trim()?.takeIf { it.isNotBlank() },
                    customCategory = customCategory,
                    trustStatus = trustStatus,
                    userCustomMac = customMac?.trim()?.uppercase()?.takeIf { it.isNotBlank() },
                    notes = notes?.trim()?.takeIf { it.isNotBlank() },
                    isNewThisScan = false
                )
            } else d
        }
        val key = _state.value.selectedNetworkKey
        val sec = DiagnosticsEngine.analyzeSecurity(updated.filter { it.networkKey == key }, _state.value.gatewayLatencyMs)
        repo.saveDevices(updated)
        _state.update { it.copy(allDevices = updated, security = sec) }
        showMessage("Saved")
    }

    fun deleteDevice(deviceId: String) {
        val updated = _state.value.allDevices.filterNot { it.id == deviceId }
        val key = _state.value.selectedNetworkKey
        val nets = _state.value.savedNetworks.map { n ->
            if (n.key == key) n.copy(deviceCount = updated.count { it.networkKey == key }) else n
        }
        repo.saveDevices(updated)
        repo.saveNetworks(nets)
        _state.update { it.copy(allDevices = updated, savedNetworks = nets) }
        showMessage("Device removed")
    }

    fun runDevicePortScan(deviceId: String, ports: List<Int>) {
        val device = _state.value.allDevices.firstOrNull { it.id == deviceId } ?: return
        showMessage("Scanning ${ports.size} ports on ${device.ip}...")
        viewModelScope.launch {
            val open = DiagnosticsEngine.scanPorts(device.ip, ports, timeoutMs = 450)
            val updated = _state.value.allDevices.map {
                if (it.id == deviceId) it.copy(openPorts = open) else it
            }
            val key = device.networkKey
            val sec = DiagnosticsEngine.analyzeSecurity(updated.filter { it.networkKey == key }, _state.value.gatewayLatencyMs)
            repo.saveDevices(updated)
            _state.update { it.copy(allDevices = updated, security = sec) }
            showMessage("Found ${open.size} open port${if (open.size == 1) "" else "s"} on ${device.ip}")
        }
    }

    fun startDeviceLivePing(ip: String) {
        devicePingJob?.cancel()
        _state.update { it.copy(devicePingSamples = emptyList(), devicePingRunning = true) }
        devicePingJob = viewModelScope.launch {
            for (seq in 1..10) {
                val rtt = DiagnosticsEngine.pingOnce(ip, 1500)
                _state.update { it.copy(devicePingSamples = it.devicePingSamples + PingSample(seq, rtt, System.currentTimeMillis())) }
                delay(700)
            }
            _state.update { it.copy(devicePingRunning = false) }
        }
    }

    fun stopDeviceLivePing() {
        devicePingJob?.cancel()
        _state.update { it.copy(devicePingRunning = false) }
    }

    // Cameras — strictly scoped per selected networkKey!
    fun scanLocalCameras() {
        if (_state.value.cameraScanRunning) return
        val info = infoProvider.getCurrentNetworkInfo()
        if (!info.isConnected) {
            showMessage("Connect to Wi-Fi first to discover cameras.")
            return
        }
        val targetKey = info.networkKey
        viewModelScope.launch {
            _state.update { it.copy(cameraScanRunning = true, cameraScanStatus = "Starting ONVIF & CCTV scan...") }
            val netDevices = _state.value.allDevices.filter { it.networkKey == targetKey }
            val netCameras = _state.value.allCameras.filter { it.networkKey == targetKey }

            val discovered = CameraDiscoveryEngine.discoverLocalCameras(
                context = getApplication(),
                networkInfo = info,
                knownDevices = netDevices,
                existingCameras = netCameras
            ) { msg ->
                _state.update { it.copy(cameraScanStatus = msg) }
            }.map { cam ->
                val scopedId = if (cam.id.startsWith("${targetKey}::")) cam.id else "${targetKey}::${cam.id}"
                cam.copy(id = scopedId, networkKey = targetKey)
            }

            val discIds = discovered.map { it.id }.toSet()
            val discIps = discovered.map { it.ip }.toSet()
            val keptNetManual = netCameras
                .filter { it.id !in discIds && it.ip !in discIps }
                .map { it.copy(isOnline = false) }
            val otherNetCams = _state.value.allCameras.filterNot { it.networkKey == targetKey }
            val merged = (otherNetCams + discovered + keptNetManual).sortedBy { it.name.lowercase() }

            val nets = _state.value.savedNetworks.map { n ->
                if (n.key == targetKey) n.copy(cameraCount = merged.count { it.networkKey == targetKey }) else n
            }

            repo.saveCameras(merged)
            repo.saveNetworks(nets)
            _state.update {
                it.copy(
                    allCameras = merged,
                    savedNetworks = nets,
                    cameraScanRunning = false,
                    cameraScanStatus = ""
                )
            }
            showMessage(
                if (discovered.isEmpty()) "No local RTSP/ONVIF/IP webcams responded. Add one manually with +"
                else "Found ${discovered.size} camera${if (discovered.size == 1) "" else "s"} on ${info.displayNetworkName}"
            )
        }
    }

    fun saveCamera(camera: IpCamera) {
        val targetKey = _state.value.selectedNetworkKey ?: _state.value.networkInfo.networkKey
        val scoped = camera.copy(
            id = if (camera.id.startsWith("${targetKey}::")) camera.id else "${targetKey}::${camera.id}",
            networkKey = targetKey
        )
        val list = _state.value.allCameras.toMutableList()
        val idx = list.indexOfFirst { it.id == scoped.id }
        if (idx >= 0) list[idx] = scoped else list.add(0, scoped)
        val nets = _state.value.savedNetworks.map { n ->
            if (n.key == targetKey) n.copy(cameraCount = list.count { it.networkKey == targetKey }) else n
        }
        repo.saveCameras(list)
        repo.saveNetworks(nets)
        _state.update { it.copy(allCameras = list, savedNetworks = nets) }
        showMessage("Saved ${scoped.name}")
    }

    fun deleteCamera(cameraId: String) {
        val removed = _state.value.allCameras.firstOrNull { it.id == cameraId }
        val updated = _state.value.allCameras.filterNot { it.id == cameraId }
        val nets = if (removed != null) {
            _state.value.savedNetworks.map { n ->
                if (n.key == removed.networkKey) n.copy(cameraCount = updated.count { it.networkKey == removed.networkKey }) else n
            }
        } else _state.value.savedNetworks
        repo.saveCameras(updated)
        repo.saveNetworks(nets)
        _state.update { it.copy(allCameras = updated, savedNetworks = nets) }
        showMessage("Camera removed")
    }

    fun testCameraStream(camera: IpCamera) {
        viewModelScope.launch {
            val (ok, detail) = CameraDiscoveryEngine.testStreamReachability(camera)
            showMessage(if (ok) "OK: $detail" else "Stream check: $detail")
        }
    }

    fun saveSnapshot(bitmap: Bitmap, cameraName: String) {
        viewModelScope.launch {
            CameraDiscoveryEngine.saveSnapshotToGallery(getApplication(), bitmap, cameraName)
                .onSuccess { showMessage(it) }
                .onFailure { showMessage("Snapshot failed: ${it.message}") }
        }
    }

    // Tools
    fun startSpeedTest() {
        if (_state.value.speedTest.running) return
        viewModelScope.launch {
            _state.update { it.copy(speedTest = SpeedTestUiState(running = true, stage = "Connecting...")) }
            val result = DiagnosticsEngine.runSpeedTest { stage, liveMbps, progress ->
                _state.update { it.copy(speedTest = it.speedTest.copy(running = true, stage = stage, liveMbps = liveMbps, progress = progress)) }
            }
            result.onSuccess { res ->
                val list = (listOf(res) + _state.value.speedTests).take(30)
                repo.saveSpeedTests(list)
                val key = _state.value.selectedNetworkKey ?: _state.value.networkInfo.networkKey
                val event = NetworkEvent(
                    id = UUID.randomUUID().toString(),
                    timestampMs = res.timestampMs,
                    networkKey = key,
                    type = EventType.SPEED_TEST,
                    title = "Speed test",
                    message = "Down ${"%.1f".format(res.downloadMbps)} · Up ${"%.1f".format(res.uploadMbps)} Mbps · ${"%.0f".format(res.pingMs)} ms"
                )
                val events = (listOf(event) + _state.value.allEvents).take(200)
                repo.saveEvents(events)
                _state.update {
                    it.copy(
                        speedTests = list,
                        allEvents = events,
                        speedTest = SpeedTestUiState(running = false, stage = "Complete", liveMbps = res.downloadMbps, progress = 1f, latest = res)
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(speedTest = it.speedTest.copy(running = false, stage = "Failed", error = err.message ?: "Speed test failed"))
                }
            }
        }
    }

    fun runPortScan(target: String, ports: List<Int>) {
        val clean = target.trim()
        if (clean.isBlank()) {
            showMessage("Enter an IP or domain")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(portScan = PortScanUiState(running = true, target = clean)) }
            val open = DiagnosticsEngine.scanPorts(clean, ports, timeoutMs = 420) { pct, _ ->
                _state.update { it.copy(portScan = it.portScan.copy(progress = pct)) }
            }
            _state.update { it.copy(portScan = PortScanUiState(running = false, target = clean, progress = 1f, openPorts = open, completed = true)) }
        }
    }

    fun togglePingMonitor(target: String) {
        if (_state.value.pingRunning) {
            pingJob?.cancel()
            _state.update { it.copy(pingRunning = false) }
            return
        }
        val clean = target.trim().ifBlank { _state.value.networkInfo.gatewayIp.ifBlank { "1.1.1.1" } }
        _state.update { it.copy(pingTarget = clean, pingRunning = true, pingSamples = emptyList()) }
        pingJob = viewModelScope.launch {
            var seq = 1
            while (isActive && seq <= 60) {
                val rtt = DiagnosticsEngine.pingOnce(clean, 1500)
                _state.update { it.copy(pingSamples = (it.pingSamples + PingSample(seq++, rtt, System.currentTimeMillis())).takeLast(40)) }
                delay(850)
            }
            _state.update { it.copy(pingRunning = false) }
        }
    }

    fun startTraceroute(target: String) {
        val clean = target.trim().ifBlank { "8.8.8.8" }
        traceJob?.cancel()
        _state.update { it.copy(tracerouteRunning = true, tracerouteHops = emptyList()) }
        traceJob = viewModelScope.launch {
            DiagnosticsEngine.runTraceroute(clean) { hop ->
                _state.update { it.copy(tracerouteHops = it.tracerouteHops + hop) }
            }
            _state.update { it.copy(tracerouteRunning = false) }
        }
    }

    fun runDnsCompare(domain: String) {
        val clean = domain.trim().ifBlank { "google.com" }
        viewModelScope.launch {
            _state.update { it.copy(dnsRunning = true, dnsResults = emptyList()) }
            val results = DiagnosticsEngine.runDnsComparison(clean)
            _state.update { it.copy(dnsRunning = false, dnsResults = results) }
        }
    }

    fun sendWakeOnLan(mac: String) {
        viewModelScope.launch {
            val localIp = _state.value.networkInfo.localIp
            val bcast = if (localIp.contains(".")) localIp.substringBeforeLast(".") + ".255" else "255.255.255.255"
            DiagnosticsEngine.sendWakeOnLan(mac, bcast)
                .onSuccess { showMessage("Magic packet sent to ${mac.uppercase()}") }
                .onFailure { showMessage(it.message ?: "Invalid MAC address") }
        }
    }

    fun refreshNearbyWifi() {
        val list = infoProvider.scanNearbyWifi(_state.value.networkInfo.bssid)
        _state.update { it.copy(nearbyWifi = list) }
    }

    // Settings
    fun setThemeMode(mode: ThemeMode) = updateSettings(_state.value.settings.copy(themeMode = mode))
    fun setAccentPalette(palette: AccentPalette) = updateSettings(_state.value.settings.copy(accentPalette = palette))
    fun setAppMode(mode: com.netpulse.scanner.data.AppMode) = updateSettings(_state.value.settings.copy(appMode = mode))
    fun setScanSpeed(speed: ScanSpeed) = updateSettings(_state.value.settings.copy(scanSpeed = speed))
    fun setAutoScanOnLaunch(enabled: Boolean) = updateSettings(_state.value.settings.copy(autoScanOnLaunch = enabled))
    fun setAlertOnNewDevice(enabled: Boolean) = updateSettings(_state.value.settings.copy(alertOnNewDevice = enabled))
    fun setAlertOnGatewayDown(enabled: Boolean) = updateSettings(_state.value.settings.copy(alertOnGatewayDown = enabled))

    fun setBackgroundMonitor(enabled: Boolean) {
        updateSettings(_state.value.settings.copy(backgroundMonitorEnabled = enabled))
        BackgroundMonitorWorker.schedule(getApplication(), enabled)
        showMessage(if (enabled) "Background monitoring enabled (15 min)" else "Background monitoring paused")
    }

    private fun updateSettings(s: AppSettings) {
        repo.saveSettings(s)
        _state.update { it.copy(settings = s) }
    }

    fun clearHistory() {
        repo.clearHistory()
        _state.update { it.copy(allEvents = emptyList(), allSnapshots = emptyList(), speedTests = emptyList()) }
        showMessage("Logs cleared")
    }

    fun createExportShareIntent(): Intent? {
        return runCatching {
            val netName = _state.value.activeNetworkProfile?.name ?: _state.value.networkInfo.displayNetworkName
            val file = repo.exportReportFile(netName, _state.value.devices, _state.value.events)
            val uri = FileProvider.getUriForFile(getApplication(), "${BuildConfig.APPLICATION_ID}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "NetPulse Report - $netName")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()
    }

    fun showMessage(msg: String) = _state.update { it.copy(statusMessage = msg) }
    fun clearMessage() = _state.update { it.copy(statusMessage = null) }

    private fun ipSortKey(ip: String): Long {
        val parts = ip.split(".")
        if (parts.size != 4) return Long.MAX_VALUE
        return parts.fold(0L) { acc, p -> (acc shl 8) + (p.toLongOrNull() ?: 0L) }
    }

    override fun onCleared() {
        proxyServer.stop()
        super.onCleared()
    }
}
