package com.netpulse.scanner

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netpulse.scanner.data.ThemeMode
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.screens.ActivitySettingsScreen
import com.netpulse.scanner.ui.screens.CameraPlayerScreen
import com.netpulse.scanner.ui.screens.CamerasScreen
import com.netpulse.scanner.ui.screens.DeviceDetailScreen
import com.netpulse.scanner.ui.screens.DevicesScreen
import com.netpulse.scanner.ui.screens.NetworksHubScreen
import com.netpulse.scanner.ui.screens.ToolsScreen
import com.netpulse.scanner.ui.screens.TvScreenViewerScreen
import com.netpulse.scanner.ui.theme.NetPulseTheme
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

private enum class NetworkTab(val label: String, val icon: ImageVector) {
    DEVICES("Devices", Icons.Rounded.Devices),
    CAMERAS("Cameras", Icons.Rounded.Videocam),
    TOOLS("Tools", Icons.Rounded.Build),
    MORE("More", Icons.Rounded.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: NetPulseViewModel = viewModel()
            val state by vm.state.collectAsState()
            NetPulseTheme(
                themeMode = state.settings.themeMode,
                accentPalette = state.settings.accentPalette
            ) {
                NetPulseRoot(vm)
            }
        }
    }
}

@Composable
private fun NetPulseRoot(vm: NetPulseViewModel) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val state by vm.state.collectAsState()

    var currentTab by remember { mutableStateOf(NetworkTab.DEVICES) }
    var selectedDeviceId by remember { mutableStateOf<String?>(null) }
    var selectedCameraId by remember { mutableStateOf<String?>(null) }
    var selectedScreenViewerDeviceId by remember { mutableStateOf<String?>(null) }
    var showHubSettings by remember { mutableStateOf(false) }
    var requestedToolKey by remember { mutableStateOf<String?>(null) }
    var inspectClientIp by remember { mutableStateOf<String?>(null) }
    var customViewerTarget by remember { mutableStateOf<Triple<String, Int, String>?>(null) }
    var remoteServicesTarget by remember { mutableStateOf<Pair<String, com.netpulse.scanner.remote.RemoteServiceTab>?>(null) }
    var tr069Target by remember { mutableStateOf<Triple<com.netpulse.scanner.data.NetworkDevice?, String, Int>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.onPermissionsUpdated()
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    LaunchedEffect(Unit) {
        if (!state.networkInfo.locationGranted) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearMessage()
        }
    }

    val selectedDevice = selectedDeviceId?.let { id -> state.allDevices.firstOrNull { it.id == id } }
    val selectedCamera = selectedCameraId?.let { id -> state.allCameras.firstOrNull { it.id == id } }
    val selectedScreenViewerDevice = selectedScreenViewerDeviceId?.let { id -> state.allDevices.firstOrNull { it.id == id } }

    // Proper step-by-step Android Back button behavior (NEVER closes the app unless at the root Networks Hub!)
    BackHandler(
        enabled = tr069Target != null ||
            remoteServicesTarget != null ||
            customViewerTarget != null ||
            selectedScreenViewerDevice != null ||
            selectedCamera != null ||
            selectedDevice != null ||
            showHubSettings ||
            state.selectedNetworkKey != null
    ) {
        when {
            tr069Target != null -> tr069Target = null
            remoteServicesTarget != null -> remoteServicesTarget = null
            customViewerTarget != null -> customViewerTarget = null
            selectedScreenViewerDevice != null -> selectedScreenViewerDeviceId = null
            selectedCamera != null -> selectedCameraId = null
            selectedDevice != null -> selectedDeviceId = null
            showHubSettings -> showHubSettings = false
            currentTab != NetworkTab.DEVICES -> currentTab = NetworkTab.DEVICES
            else -> vm.exitNetwork()
        }
    }

    val shareExport = {
        val intent = vm.createExportShareIntent()
        if (intent != null) {
            context.startActivity(android.content.Intent.createChooser(intent, "Export NetPulse Report"))
        } else {
            vm.showMessage("Could not export report")
        }
    }

    // Layer 00a: TR-069 / CWMP Read-Only Device Management Dashboard
    tr069Target?.let { (dev, target, port) ->
        Scaffold(
            modifier = Modifier.fillMaxSize().background(c.canvas).statusBarsPadding().navigationBarsPadding(),
            containerColor = c.canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { pad ->
            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                com.netpulse.scanner.tr069.Tr069DashboardScreen(
                    device = dev,
                    initialTarget = target,
                    initialPort = port,
                    onBack = { tr069Target = null },
                    onMessage = { vm.showMessage(it) }
                )
            }
        }
        return
    }

    // Layer 00: Remote Services Client (SMB 445, MySQL 3306, RDP 3389, NetBIOS 139, MS-RPC 135, SSH 22)
    remoteServicesTarget?.let { (devId, initialTab) ->
        val dev = state.allDevices.firstOrNull { it.id == devId }
        if (dev != null) {
            Scaffold(
                modifier = Modifier.fillMaxSize().background(c.canvas).statusBarsPadding().navigationBarsPadding(),
                containerColor = c.canvas,
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { pad ->
                Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                    com.netpulse.scanner.remote.RemoteServicesScreen(
                        device = dev,
                        initialTab = initialTab,
                        onBack = { remoteServicesTarget = null },
                        onMessage = { vm.showMessage(it) }
                    )
                }
            }
            return
        }
    }

    // Layer 0a: Custom Wireless Android Phone / TV Screen Viewer (custom port)
    customViewerTarget?.let { (hostIp, port, label) ->
        val tempDevice = remember(hostIp, label) {
            com.netpulse.scanner.data.NetworkDevice(
                id = "custom-$hostIp-$port",
                ip = hostIp,
                customName = label,
                isOnline = true
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0A0D12)).statusBarsPadding().navigationBarsPadding()) {
            TvScreenViewerScreen(
                device = tempDevice,
                adbPort = port,
                onBack = { customViewerTarget = null }
            )
        }
        return
    }

    // Layer 0b: Read-Only Android TV Live Screen Viewer
    if (selectedScreenViewerDevice != null) {
        Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0A0D12)).statusBarsPadding().navigationBarsPadding()) {
            TvScreenViewerScreen(
                device = selectedScreenViewerDevice,
                adbPort = 5555,
                onBack = { selectedScreenViewerDeviceId = null }
            )
        }
        return
    }

    // Layer 1: Fullscreen Swipeable Camera Player (TinyCam Pro style)
    if (selectedCamera != null) {
        val camList = state.cameras.ifEmpty { listOf(selectedCamera) }
        Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).statusBarsPadding().navigationBarsPadding()) {
            CameraPlayerScreen(
                cameras = camList,
                initialCameraId = selectedCamera.id,
                defaultIpPrefix = state.networkInfo.localIp.takeIf { it.contains(".") }?.substringBeforeLast(".")?.plus(".") ?: "192.168.1.",
                onBack = { selectedCameraId = null },
                onSaveCamera = { vm.saveCamera(it) },
                onDeleteCamera = { id -> vm.deleteCamera(id) },
                onTestCamera = { vm.testCameraStream(it) },
                onCaptureSnapshot = { bmp, name -> vm.saveSnapshot(bmp, name) },
                onMessage = { vm.showMessage(it) }
            )
            SnackbarHost(snackbarHostState)
        }
        return
    }

    // Layer 2: Global Settings opened from Networks Hub
    if (showHubSettings && state.selectedNetworkKey == null) {
        Scaffold(
            modifier = Modifier.fillMaxSize().background(c.canvas).statusBarsPadding().navigationBarsPadding(),
            containerColor = c.canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showHubSettings = false }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                    }
                    Text("Settings & Credits", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
            }
        ) { pad ->
            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                ActivitySettingsScreen(
                    state = state,
                    onSetTheme = { vm.setThemeMode(it) },
                    onSetAccentPalette = { vm.setAccentPalette(it) },
                    onSetScanSpeed = { vm.setScanSpeed(it) },
                    onToggleAutoScan = { vm.setAutoScanOnLaunch(it) },
                    onToggleBackgroundMonitor = { vm.setBackgroundMonitor(it) },
                    onToggleAlertNewDevice = { vm.setAlertOnNewDevice(it) },
                    onToggleAlertGateway = { vm.setAlertOnGatewayDown(it) },
                    onExport = shareExport,
                    onClearHistory = { vm.clearHistory() }
                )
            }
        }
        return
    }

    // Layer 3: Root Start Screen — Networks & Routers Hub (NO auto-scan!)
    if (state.selectedNetworkKey == null) {
        Scaffold(
            modifier = Modifier.fillMaxSize().background(c.canvas).statusBarsPadding().navigationBarsPadding(),
            containerColor = c.canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { pad ->
            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                NetworksHubScreen(
                    state = state,
                    onOpenNetwork = { key ->
                        currentTab = NetworkTab.DEVICES
                        vm.selectNetwork(key)
                    },
                    onDeleteNetwork = { vm.deleteNetwork(it) },
                    onRefresh = { vm.refreshNetworkInfo(fetchPublic = true) },
                    onCycleTheme = {
                        val next = when (state.settings.themeMode) {
                            ThemeMode.SYSTEM -> if (c.isDark) ThemeMode.LIGHT else ThemeMode.DARK
                            ThemeMode.LIGHT -> ThemeMode.DARK
                            ThemeMode.DARK -> ThemeMode.LIGHT
                        }
                        vm.setThemeMode(next)
                    },
                    onOpenSettings = { showHubSettings = true },
                    onRequestLocation = { permissionLauncher.launch(requiredPermissions) }
                )
            }
        }
        return
    }

    // Layer 4: Inside a Specific Selected Network Workspace
    val activeProfile = state.activeNetworkProfile
    val netTitle = activeProfile?.name ?: state.networkInfo.displayNetworkName

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .statusBarsPadding(),
        containerColor = c.canvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectedDevice == null) {
                Column(modifier = Modifier.fillMaxWidth().background(c.card)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = { vm.exitNetwork() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "All Networks", tint = c.textPrimary)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = netTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeProfile?.gatewayIp?.takeIf { it.isNotBlank() }?.let { "Router $it" } ?: "Saved Network",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = c.textMuted
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPill(
                            label = if (state.isViewingConnectedNetwork) "Connected" else "Saved",
                            textColor = if (state.isViewingConnectedNetwork) c.positive else c.textSecondary,
                            backgroundColor = if (state.isViewingConnectedNetwork) c.positiveSoft else c.surfaceSubtle,
                            leadingDot = state.isViewingConnectedNetwork,
                            modifier = Modifier.padding(end = 10.dp)
                        )
                    }
                    HorizontalDivider(color = c.border)
                }
            }
        },
        bottomBar = {
            if (selectedDevice == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.card)
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(color = c.border, thickness = 1.dp)
                    NavigationBar(containerColor = c.card, tonalElevation = 0.dp) {
                        NetworkTab.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label, modifier = Modifier.size(21.dp)) },
                                label = { Text(dest.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = c.accent,
                                    selectedTextColor = c.accent,
                                    unselectedIconColor = c.textMuted,
                                    unselectedTextColor = c.textMuted,
                                    indicatorColor = c.accentSoft
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (selectedDevice != null) {
                val activeProxyPort by vm.proxyServer.port.collectAsState()
                DeviceDetailScreen(
                    device = selectedDevice,
                    pingSamples = state.devicePingSamples,
                    pingRunning = state.devicePingRunning,
                    onBack = { selectedDeviceId = null },
                    onSave = { name, cat, trust, mac, notes ->
                        vm.updateDevice(selectedDevice.id, name, cat, trust, mac, notes)
                    },
                    onDelete = { vm.deleteDevice(selectedDevice.id) },
                    onScanPorts = { ports -> vm.runDevicePortScan(selectedDevice.id, ports) },
                    onStartPing = { vm.startDeviceLivePing(selectedDevice.ip) },
                    onStopPing = { vm.stopDeviceLivePing() },
                    onWakeOnLan = { mac -> vm.sendWakeOnLan(mac) },
                    onOpenScreenViewer = { selectedScreenViewerDeviceId = selectedDevice.id },
                    proxyHostIp = state.networkInfo.localIp,
                    proxyPort = activeProxyPort,
                    onInspectViaProxy = {
                        inspectClientIp = selectedDevice.ip
                        requestedToolKey = com.netpulse.scanner.ui.screens.ToolTab.INSPECTOR.key
                        selectedDeviceId = null
                        currentTab = NetworkTab.TOOLS
                    },
                    onOpenRemoteService = { tab ->
                        remoteServicesTarget = selectedDevice.id to tab
                    },
                    onOpenTr069 = { port ->
                        tr069Target = Triple(selectedDevice, selectedDevice.ip, port)
                    },
                    onMessage = { vm.showMessage(it) }
                )
            } else {
                when (currentTab) {
                    NetworkTab.DEVICES -> DevicesScreen(
                        state = state,
                        onStartScan = { vm.startNetworkScan() },
                        onStopScan = { vm.stopScan() },
                        onExport = shareExport,
                        onSelectDevice = { selectedDeviceId = it.id }
                    )

                    NetworkTab.CAMERAS -> CamerasScreen(
                        state = state,
                        onScanCameras = { vm.scanLocalCameras() },
                        onSaveCamera = { vm.saveCamera(it) },
                        onTestCamera = { vm.testCameraStream(it) },
                        onOpenPlayer = { selectedCameraId = it.id }
                    )

                    NetworkTab.TOOLS -> ToolsScreen(
                        state = state,
                        proxyServer = vm.proxyServer,
                        initialToolKey = requestedToolKey,
                        initialInspectClientIp = inspectClientIp,
                        onConsumeInspectClientIp = {
                            inspectClientIp = null
                            requestedToolKey = null
                        },
                        onSetAppMode = { vm.setAppMode(it) },
                        onOpenLiveScreen = { hostIp, port, label ->
                            customViewerTarget = Triple(hostIp, port, label)
                        },
                        onOpenTr069Inspector = { dev, target, port ->
                            tr069Target = Triple(dev, target, port)
                        },
                        onStartSpeedTest = { vm.startSpeedTest() },
                        onRunPortScan = { t, ports -> vm.runPortScan(t, ports) },
                        onTogglePing = { t -> vm.togglePingMonitor(t) },
                        onStartTrace = { t -> vm.startTraceroute(t) },
                        onRunDns = { d -> vm.runDnsCompare(d) },
                        onRefreshWifi = { vm.refreshNearbyWifi() },
                        onSendWol = { mac -> vm.sendWakeOnLan(mac) },
                        onMessage = { vm.showMessage(it) }
                    )

                    NetworkTab.MORE -> ActivitySettingsScreen(
                        state = state,
                        onSetTheme = { vm.setThemeMode(it) },
                        onSetAccentPalette = { vm.setAccentPalette(it) },
                        onSetScanSpeed = { vm.setScanSpeed(it) },
                        onToggleAutoScan = { vm.setAutoScanOnLaunch(it) },
                        onToggleBackgroundMonitor = { vm.setBackgroundMonitor(it) },
                        onToggleAlertNewDevice = { vm.setAlertOnNewDevice(it) },
                        onToggleAlertGateway = { vm.setAlertOnGatewayDown(it) },
                        onExport = shareExport,
                        onClearHistory = { vm.clearHistory() }
                    )
                }
            }
        }
    }
}
