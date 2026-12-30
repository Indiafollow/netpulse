package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.AppMode
import com.netpulse.scanner.inspector.InspectorScreen
import com.netpulse.scanner.inspector.LocalHttpProxyServer
import com.netpulse.scanner.network.PortDatabase
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.LatencySparkline
import com.netpulse.scanner.ui.components.PrecisionGauge
import com.netpulse.scanner.ui.components.RiskPill
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ToolTab(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val modes: Set<AppMode>
) {
    TRAFFIC("traffic", "Traffic", Icons.Rounded.DataUsage, setOf(AppMode.HOME, AppMode.PRO)),
    ROUTER("router", "Router", Icons.Rounded.Router, setOf(AppMode.HOME, AppMode.SECURITY, AppMode.PRO)),
    TR069("tr069", "TR-069", Icons.Rounded.Router, setOf(AppMode.HOME, AppMode.SECURITY, AppMode.PRO)),
    WIFI_AUDIT("wifi_audit", "Wi-Fi Audit", Icons.Rounded.Security, setOf(AppMode.SECURITY, AppMode.PRO)),
    WEB_AUDIT("web_audit", "Web Audit", Icons.Rounded.Language, setOf(AppMode.DEV, AppMode.SECURITY, AppMode.PRO)),
    APP_AUDIT("app_audit", "App Audit", Icons.Rounded.Android, setOf(AppMode.SECURITY, AppMode.PRO)),
    INSPECTOR("inspector", "Inspector", Icons.Rounded.BugReport, setOf(AppMode.DEV, AppMode.PRO)),
    DEV_TOOLS("dev_tools", "Dev Tools", Icons.Rounded.Code, setOf(AppMode.DEV, AppMode.PRO)),
    ANDROID_VIEW("android_view", "Phone View", Icons.Rounded.PhoneAndroid, setOf(AppMode.DEV, AppMode.PRO)),
    SPEED("speed", "Speed", Icons.Rounded.Speed, setOf(AppMode.HOME, AppMode.PRO)),
    PORTS("ports", "Ports", Icons.Rounded.Terminal, setOf(AppMode.SECURITY, AppMode.DEV, AppMode.PRO)),
    PING("ping", "Ping", Icons.Rounded.NetworkCheck, setOf(AppMode.HOME, AppMode.PRO)),
    TRACE("trace", "Trace", Icons.Rounded.Route, setOf(AppMode.DEV, AppMode.PRO)),
    DNS("dns", "DNS", Icons.Rounded.Dns, setOf(AppMode.HOME, AppMode.DEV, AppMode.PRO)),
    WIFI("wifi", "Wi-Fi", Icons.Rounded.WifiFind, setOf(AppMode.HOME, AppMode.PRO)),
    WOL("wol", "WoL", Icons.Rounded.PowerSettingsNew, setOf(AppMode.HOME, AppMode.PRO))
}

@Composable
fun ToolsScreen(
    state: NetPulseUiState,
    proxyServer: LocalHttpProxyServer,
    initialToolKey: String?,
    initialInspectClientIp: String? = null,
    onConsumeInspectClientIp: () -> Unit = {},
    onSetAppMode: (AppMode) -> Unit,
    onOpenLiveScreen: (hostIp: String, port: Int, label: String) -> Unit,
    onOpenTr069Inspector: (device: com.netpulse.scanner.data.NetworkDevice?, target: String, port: Int) -> Unit,
    onStartSpeedTest: () -> Unit,
    onRunPortScan: (String, List<Int>) -> Unit,
    onTogglePing: (String) -> Unit,
    onStartTrace: (String) -> Unit,
    onRunDns: (String) -> Unit,
    onRefreshWifi: () -> Unit,
    onSendWol: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val mode = state.settings.appMode
    val visibleTabs = remember(mode) {
        if (mode == AppMode.PRO) ToolTab.entries else ToolTab.entries.filter { mode in it.modes }
    }
    var activeTab by remember { mutableStateOf(ToolTab.TRAFFIC) }

    LaunchedEffect(initialToolKey) {
        if (initialToolKey != null) {
            ToolTab.entries.firstOrNull { it.key == initialToolKey }?.let { tab ->
                if (mode != AppMode.PRO && mode !in tab.modes) {
                    onSetAppMode(AppMode.PRO)
                }
                activeTab = tab
            }
        }
    }

    LaunchedEffect(mode) {
        if (activeTab !in visibleTabs) {
            activeTab = visibleTabs.firstOrNull() ?: ToolTab.TRAFFIC
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == ToolTab.WIFI || activeTab == ToolTab.WIFI_AUDIT) onRefreshWifi()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)) {
            Text("Tools · ${mode.label} Mode", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            Text(
                text = mode.shortDesc,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted
            )
        }

        // Compact 4-Mode Switcher (Home / Dev / Security / Pro)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppMode.entries.forEach { m ->
                val selected = mode == m
                FilterChip(
                    selected = selected,
                    onClick = { onSetAppMode(m) },
                    label = { Text(m.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.accent,
                        selectedLabelColor = c.accentInk,
                        containerColor = c.surfaceSubtle,
                        labelColor = c.textSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = c.border,
                        selectedBorderColor = c.accent
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Scrollable Tool Tabs filtered by current Mode (Pro = All!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            visibleTabs.forEach { tab ->
                val selected = activeTab == tab
                FilterChip(
                    selected = selected,
                    onClick = { activeTab = tab },
                    leadingIcon = {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (selected) c.accent else c.textMuted
                        )
                    },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.accentSoft,
                        selectedLabelColor = c.accent,
                        containerColor = c.card,
                        labelColor = c.textSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = c.border,
                        selectedBorderColor = c.accent.copy(alpha = 0.45f)
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (activeTab) {
            ToolTab.TRAFFIC -> TrafficMonitorPane(state)
            ToolTab.ROUTER -> RouterAuditPane(state = state, onMessage = onMessage)
            ToolTab.TR069 -> com.netpulse.scanner.tr069.Tr069ToolsPane(
                state = state,
                onOpenDeviceInspector = onOpenTr069Inspector
            )
            ToolTab.WIFI_AUDIT -> WifiSecurityAuditPane(state = state, onRefreshWifi = onRefreshWifi)
            ToolTab.WEB_AUDIT -> WebSecurityAuditPane(onMessage = onMessage)
            ToolTab.APP_AUDIT -> AppSecurityAuditPane()
            ToolTab.INSPECTOR -> InspectorScreen(
                state = state,
                proxyServer = proxyServer,
                initialClientIp = initialInspectClientIp,
                onConsumeInitialClientIp = onConsumeInspectClientIp,
                onMessage = onMessage
            )
            ToolTab.DEV_TOOLS -> DevToolkitPane(onMessage = onMessage)
            ToolTab.ANDROID_VIEW -> AndroidViewerPane(
                state = state,
                onOpenLiveScreen = onOpenLiveScreen,
                onMessage = onMessage
            )
            ToolTab.SPEED -> SpeedTestPane(state, onStartSpeedTest)
            ToolTab.PORTS -> PortScanPane(state, onRunPortScan)
            ToolTab.PING -> PingMonitorPane(state, onTogglePing)
            ToolTab.TRACE -> TraceroutePane(state, onStartTrace)
            ToolTab.DNS -> DnsComparePane(state, onRunDns)
            ToolTab.WIFI -> WifiAnalyzerPane(state, onRefreshWifi)
            ToolTab.WOL -> WakeOnLanPane(state, onSendWol)
        }
    }
}

@Composable
private fun SpeedTestPane(state: NetPulseUiState, onStart: () -> Unit) {
    val c = NetPulseThemeTokens.colors
    val st = state.speedTest
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }
    val displayMbps = if (st.running) st.liveMbps else (st.latest?.downloadMbps ?: 0.0)
    val gaugeFraction = (displayMbps / 250.0).toFloat().coerceIn(0f, 1f)

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(6.dp))
                    PrecisionGauge(
                        progress = if (st.running || st.latest != null) gaugeFraction else 0f,
                        color = c.accent,
                        modifier = Modifier.size(182.dp),
                        strokeWidth = 14.dp
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "%.1f".format(displayMbps),
                                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                                color = c.textPrimary
                            )
                            Text("Mbps", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = st.stage,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (st.error != null) c.danger else c.accent
                            )
                        }
                    }

                    if (st.running) {
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { st.progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                            color = c.accent,
                            trackColor = c.surfaceSubtle
                        )
                    }

                    st.error?.let {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = c.danger)
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatMiniBox("Download", st.latest?.let { "%.1f Mbps".format(it.downloadMbps) } ?: "—", Modifier.weight(1f))
                        StatMiniBox("Upload", st.latest?.let { "%.1f Mbps".format(it.uploadMbps) } ?: "—", Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatMiniBox("Ping", st.latest?.let { "%.0f ms".format(it.pingMs) } ?: "—", Modifier.weight(1f))
                        StatMiniBox("Jitter", st.latest?.let { "%.1f ms".format(it.jitterMs) } ?: "—", Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onStart,
                        enabled = !st.running,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (st.running) "Running Speed Test..." else "Run Speed Test", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        if (state.speedTests.isNotEmpty()) {
            item { Text("Recent Results", style = MaterialTheme.typography.titleSmall, color = c.textSecondary) }
            items(state.speedTests.take(8)) { r ->
                SectionCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "↓ %.1f   ↑ %.1f Mbps".format(r.downloadMbps, r.uploadMbps),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = c.textPrimary
                            )
                            Text(fmt.format(Date(r.timestampMs)), style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        }
                        Text(
                            text = "%.0f ms".format(r.pingMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = c.accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortScanPane(state: NetPulseUiState, onRun: (String, List<Int>) -> Unit) {
    val c = NetPulseThemeTokens.colors
    var target by remember(state.networkInfo.gatewayIp) { mutableStateOf(state.networkInfo.gatewayIp.ifBlank { "192.168.1.1" }) }
    var preset by remember { mutableStateOf("Common") }
    val presets = listOf("Common", "Web / Admin", "CCTV / IoT")

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("TCP Port Scanner", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Target IP or Domain") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.networkInfo.gatewayIp.isNotBlank()) {
                        FilterChip(
                            selected = target == state.networkInfo.gatewayIp,
                            onClick = { target = state.networkInfo.gatewayIp },
                            label = { Text("Router", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    state.devices.filter { it.isOnline && !it.isGateway }.take(5).forEach { d ->
                        FilterChip(
                            selected = target == d.ip,
                            onClick = { target = d.ip },
                            label = { Text(d.displayName.take(14), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(p, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.accentSoft, selectedLabelColor = c.accent)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        val ports = when (preset) {
                            "Web / Admin" -> PortDatabase.webAdminPorts
                            "CCTV / IoT" -> PortDatabase.cameraAndIotPorts
                            else -> PortDatabase.commonPorts
                        }
                        onRun(target, ports)
                    },
                    enabled = !state.portScan.running,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                ) {
                    Icon(Icons.Rounded.Terminal, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.portScan.running) "Scanning Ports..." else "Scan Ports")
                }
                if (state.portScan.running) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { state.portScan.progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                        color = c.accent,
                        trackColor = c.surfaceSubtle
                    )
                }
            }
        }

        if (state.portScan.openPorts.isNotEmpty()) {
            item { Text("Open Ports (${state.portScan.openPorts.size})", style = MaterialTheme.typography.titleSmall, color = c.textSecondary) }
            items(state.portScan.openPorts) { p ->
                SectionCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${p.port} / ${p.service}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = c.textPrimary
                            )
                            Text(p.banner ?: p.description, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        RiskPill(p.risk)
                    }
                }
            }
        } else if (state.portScan.completed) {
            item {
                SectionCard {
                    Text("No open ports found in this preset on ${state.portScan.target}.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
            }
        }
    }
}

@Composable
private fun PingMonitorPane(state: NetPulseUiState, onToggle: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    var target by remember(state.pingTarget) { mutableStateOf(state.pingTarget.ifBlank { state.networkInfo.gatewayIp.ifBlank { "1.1.1.1" } }) }
    val rtts = state.pingSamples.mapNotNull { it.rttMs }
    val loss = if (state.pingSamples.isNotEmpty()) ((state.pingSamples.count { it.rttMs == null } * 100f) / state.pingSamples.size).toInt() else 0

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("Live Ping Monitor", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Host / IP") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.networkInfo.gatewayIp.isNotBlank()) {
                        FilterChip(selected = target == state.networkInfo.gatewayIp, onClick = { target = state.networkInfo.gatewayIp }, label = { Text("Router") })
                    }
                    FilterChip(selected = target == "1.1.1.1", onClick = { target = "1.1.1.1" }, label = { Text("1.1.1.1") })
                    FilterChip(selected = target == "8.8.8.8", onClick = { target = "8.8.8.8" }, label = { Text("8.8.8.8") })
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onToggle(target) },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.pingRunning) c.danger else c.accent,
                        contentColor = if (state.pingRunning) c.card else c.accentInk
                    )
                ) {
                    Icon(if (state.pingRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.pingRunning) "Stop Ping" else "Start Live Ping")
                }
            }
        }

        item {
            SectionCard {
                LatencySparkline(values = rtts, lineColor = c.accent)
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatMiniBox("Min", rtts.minOrNull()?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                    StatMiniBox("Avg", rtts.takeIf { it.isNotEmpty() }?.average()?.toInt()?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                    StatMiniBox("Max", rtts.maxOrNull()?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                    StatMiniBox("Loss", "$loss%", Modifier.weight(1f))
                }
            }
        }

        if (state.pingSamples.isNotEmpty()) {
            item {
                SectionCard(contentPadding = 12.dp) {
                    Text("Recent Replies", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    state.pingSamples.reversed().take(12).forEach { s ->
                        KeyValueRow(
                            label = "Packet #${s.seq}",
                            value = s.rttMs?.let { "$it ms" } ?: "Request timeout",
                            valueColor = if (s.rttMs != null) c.positive else c.danger
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TraceroutePane(state: NetPulseUiState, onStart: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    var target by remember { mutableStateOf("8.8.8.8") }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("Traceroute", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Destination Host / IP") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onStart(target) },
                    enabled = !state.tracerouteRunning,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                ) {
                    Icon(Icons.Rounded.Route, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.tracerouteRunning) "Tracing Route..." else "Run Traceroute")
                }
            }
        }

        if (state.tracerouteHops.isNotEmpty()) {
            item {
                SectionCard(contentPadding = 12.dp) {
                    state.tracerouteHops.forEachIndexed { idx, hop ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (hop.reachedTarget) c.positiveSoft else c.surfaceSubtle),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${hop.hop}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = if (hop.reachedTarget) c.positive else c.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = hop.ip ?: "* * * (No reply)",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                                        color = if (hop.ip != null) c.textPrimary else c.textMuted
                                    )
                                    hop.hostname?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Text(
                                text = hop.rttMs?.let { "%.1f ms".format(it) } ?: "—",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = c.accent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DnsComparePane(state: NetPulseUiState, onRun: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    var domain by remember { mutableStateOf("google.com") }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("DNS Lookup & Benchmark", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("Domain Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onRun(domain) },
                    enabled = !state.dnsRunning,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                ) {
                    Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.dnsRunning) "Comparing Resolvers..." else "Compare DNS Servers")
                }
            }
        }

        items(state.dnsResults) { res ->
            SectionCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${res.serverLabel} (${res.serverIp})", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (res.error != null) res.error else res.resolvedIps.take(3).joinToString(", ").ifBlank { "No records" },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (res.error != null) c.danger else c.textMuted
                        )
                    }
                    StatusPill(
                        label = res.latencyMs?.let { "$it ms" } ?: "Err",
                        textColor = if (res.latencyMs != null) c.positive else c.danger,
                        backgroundColor = if (res.latencyMs != null) c.positiveSoft else c.dangerSoft
                    )
                }
            }
        }
    }
}

@Composable
private fun WifiAnalyzerPane(state: NetPulseUiState, onRefresh: () -> Unit) {
    val c = NetPulseThemeTokens.colors
    val info = state.networkInfo

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Current Wi-Fi Link", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    OutlinedButton(
                        onClick = onRefresh,
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Refresh", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                KeyValueRow("SSID", info.ssid ?: "—", tabular = false)
                info.bssid?.let { KeyValueRow("BSSID", it) }
                KeyValueRow("Band / Channel", "${info.bandLabel}${info.estimatedChannel?.let { " · Ch $it" } ?: ""}")
                KeyValueRow("Frequency", if (info.frequencyMhz > 0) "${info.frequencyMhz} MHz" else "—")
                KeyValueRow("Link Speed", if (info.linkSpeedMbps > 0) "${info.linkSpeedMbps} Mbps" else "—")
                KeyValueRow("Signal", "${info.rssiDbm} dBm (${info.signalQualityLabel})")
                KeyValueRow("DNS", info.dnsServers.joinToString(", ").ifBlank { "—" })
            }
        }

        item {
            Text("Nearby Networks (${state.nearbyWifi.size})", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
        }

        if (state.nearbyWifi.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        text = if (!info.locationGranted) "Allow Location permission so Android can show nearby Wi-Fi networks & channels."
                        else "No nearby Wi-Fi scan results cached yet. Tap Refresh to trigger a scan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(state.nearbyWifi, key = { it.bssid }) { ap ->
                SectionCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ap.ssid, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (ap.isCurrent) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill("Connected", c.accent, c.accentSoft)
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Ch ${ap.channel} · ${if (ap.frequencyMhz >= 4900) "5 GHz" else "2.4 GHz"} · ${ap.bssid}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted
                            )
                        }
                        Text(
                            text = "${ap.rssiDbm} dBm",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (ap.rssiDbm >= -67) c.positive else if (ap.rssiDbm >= -78) c.warning else c.danger,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WakeOnLanPane(state: NetPulseUiState, onSend: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    var mac by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("Wake on LAN", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Send a UDP magic packet (port 9/7) to power on a sleeping PC or server on your LAN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = mac,
                    onValueChange = { mac = it },
                    label = { Text("Target MAC Address") },
                    placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onSend(mac) },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                ) {
                    Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Magic Packet")
                }
            }
        }

        val withMac = state.devices.filter { !it.effectiveMac.isNullOrBlank() && !it.isThisDevice }
        if (withMac.isNotEmpty()) {
            item { Text("Saved Devices with MAC", style = MaterialTheme.typography.titleSmall, color = c.textSecondary) }
            items(withMac, key = { it.id }) { d ->
                SectionCard(
                    contentPadding = 12.dp,
                    onClick = { mac = d.effectiveMac.orEmpty() }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(d.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.textPrimary)
                            Text(d.effectiveMac.orEmpty(), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = c.textMuted)
                        }
                        Text("Use", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatMiniBox(label: String, value: String, modifier: Modifier = Modifier) {
    val c = NetPulseThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.surfaceSubtle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            color = c.textPrimary,
            maxLines = 1
        )
    }
}
