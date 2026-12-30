package com.netpulse.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.PingSample
import com.netpulse.scanner.data.TrustStatus
import com.netpulse.scanner.network.AdbTcpClient
import com.netpulse.scanner.ui.components.DeviceIconBadge
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.LatencySparkline
import com.netpulse.scanner.ui.components.RiskPill
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.components.TrustPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DeviceDetailScreen(
    device: NetworkDevice,
    pingSamples: List<PingSample>,
    pingRunning: Boolean,
    onBack: () -> Unit,
    onSave: (name: String?, category: DeviceCategory?, trust: TrustStatus, mac: String?, notes: String?) -> Unit,
    onDelete: () -> Unit,
    onScanPorts: (List<Int>) -> Unit,
    onStartPing: () -> Unit,
    onStopPing: () -> Unit,
    onWakeOnLan: (String) -> Unit,
    onOpenScreenViewer: (() -> Unit)? = null,
    proxyHostIp: String = "",
    proxyPort: Int = 8888,
    onInspectViaProxy: (() -> Unit)? = null,
    onOpenRemoteService: ((com.netpulse.scanner.remote.RemoteServiceTab) -> Unit)? = null,
    onOpenTr069: ((Int) -> Unit)? = null,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var customName by remember(device.id) { mutableStateOf(device.customName.orEmpty()) }
    var customMac by remember(device.id) { mutableStateOf(device.userCustomMac ?: device.mac.orEmpty()) }
    var notes by remember(device.id) { mutableStateOf(device.notes.orEmpty()) }
    var trust by remember(device.id) { mutableStateOf(device.trustStatus) }
    var selectedCategory by remember(device.id) { mutableStateOf(device.customCategory ?: device.category) }

    // ADB Remote & Security Audit State
    var adbStatus by remember(device.id) { mutableStateOf<String?>(null) }
    var castInfo by remember(device.id) { mutableStateOf<String?>(null) }
    var commandInput by remember(device.id) { mutableStateOf("getprop ro.product.model") }
    var commandOutput by remember(device.id) { mutableStateOf<String?>(null) }
    var runningCmd by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    fun sendAdb(cmd: String) {
        if (runningCmd) return
        runningCmd = true
        scope.launch {
            val res = AdbTcpClient.runShellCommand(device.ip, cmd)
            commandOutput = when (res) {
                is AdbTcpClient.AdbResult.Success -> "$ $cmd\n${res.output}"
                is AdbTcpClient.AdbResult.AuthRequired -> "ADB port ${res.port} is OPEN, and this device requires RSA pairing/approval on screen before running commands."
                is AdbTcpClient.AdbResult.Error -> "Error: ${res.message}"
            }
            runningCmd = false
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopPing() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                }
                Text("Device & Security", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            }
            IconButton(onClick = {
                onDelete()
                onBack()
            }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = c.danger)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Header Card
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(selectedCategory, device.isOnline, device.isGateway, size = 50.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.displayName, style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(
                                    label = if (device.isOnline) "Online" else "Offline",
                                    textColor = if (device.isOnline) c.positive else c.textMuted,
                                    backgroundColor = if (device.isOnline) c.positiveSoft else c.surfaceSubtle,
                                    leadingDot = true
                                )
                                TrustPill(trust)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(device.ip))
                                onMessage("Copied ${device.ip}")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Copy IP", style = MaterialTheme.typography.labelMedium)
                        }
                        val webPort = listOf(80, 443, 8080, 8443).firstOrNull { p -> device.openPorts.any { it.port == p } }
                        if (webPort != null || device.isGateway) {
                            val targetPort = webPort ?: 80
                            val scheme = if (targetPort == 443 || targetPort == 8443) "https" else "http"
                            OutlinedButton(
                                onClick = {
                                    val url = if (targetPort == 80 || targetPort == 443) "$scheme://${device.ip}" else "$scheme://${device.ip}:$targetPort"
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Web UI", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Built-in Remote Services Client (SMB 445, MySQL 3306, RDP 3389, NetBIOS 139, MS-RPC 135, SSH 22)
            if (onOpenRemoteService != null && !device.isThisDevice) {
                item {
                    val detectedTabs = com.netpulse.scanner.remote.RemoteServiceTab.entries.filter { tab ->
                        device.openPorts.any { it.port == tab.port }
                    }
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Terminal, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Connect to Services", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (detectedTabs.isNotEmpty()) {
                                "Detected ${detectedTabs.joinToString(", ") { it.label }} — connect directly inside NetPulse."
                            } else {
                                "Open SMB files (445), MySQL (3306), RDP inspector/launcher (3389), NetBIOS (139), MS-RPC (135), or SSH (22)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val chipsToShow = if (detectedTabs.isNotEmpty()) detectedTabs else listOf(
                            com.netpulse.scanner.remote.RemoteServiceTab.SMB,
                            com.netpulse.scanner.remote.RemoteServiceTab.MYSQL,
                            com.netpulse.scanner.remote.RemoteServiceTab.RDP,
                            com.netpulse.scanner.remote.RemoteServiceTab.NETBIOS
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            chipsToShow.forEach { tab ->
                                FilterChip(
                                    selected = true,
                                    onClick = { onOpenRemoteService(tab) },
                                    leadingIcon = {
                                        Icon(tab.icon, null, modifier = Modifier.size(15.dp), tint = c.accent)
                                    },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = c.accentSoft,
                                        selectedLabelColor = c.accent
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                onOpenRemoteService(
                                    detectedTabs.firstOrNull() ?: com.netpulse.scanner.remote.RemoteServiceTab.SMB
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text("Open All Service Clients", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // TR-069 / CWMP Read-Only Inspector card (especially useful for routers, ONTs & set-top boxes)
            if (onOpenTr069 != null && !device.isThisDevice) {
                item {
                    val has7547 = device.openPorts.any { it.port == 7547 }
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Security, null, tint = if (has7547) c.warning else c.accent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("TR-069 / CWMP Inspector", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            if (has7547) {
                                StatusPill("Port 7547", c.warning, c.warningSoft)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (has7547) {
                                "TCP port 7547 is open. Verify read-only whether it is actually TR-069/CWMP, inspect diagnostics, and review security status."
                            } else {
                                "Run a safe read-only check for TR-069/CWMP service fingerprinting, diagnostics, capability status, and security analysis."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { onOpenTr069(7547) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(
                                text = if (has7547) "Inspect Suspected TR-069 (7547)" else "Open TR-069 / CWMP Dashboard",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Authorized Per-Device Proxy Inspection shortcut
            if (onInspectViaProxy != null && !device.isThisDevice) {
                item {
                    val hostLabel = proxyHostIp.ifBlank { "this phone's IP" }
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.SwapHoriz, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inspect Requests (Proxy)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "See which websites & HTTP/HTTPS requests this device sends once you manually set its Wi-Fi proxy to $hostLabel:$proxyPort (opt-in only — no silent interception).",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onInspectViaProxy,
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Proxy Inspector (${device.ip})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Security Audit (all devices) + Smart TV Remote & Send-to-TV (TV devices only!)
            item {
                val isTvDevice = selectedCategory in setOf(
                    DeviceCategory.SMART_TV,
                    DeviceCategory.CONSOLE,
                    DeviceCategory.SPEAKER
                ) || device.openPorts.any { it.port in setOf(5555, 8008, 8009, 6466, 6467) }
                var sendToTvInput by remember(device.id) { mutableStateOf("") }

                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Security, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isTvDevice) "Smart TV Remote & Security" else "Security Audit",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isTvDevice) "Send URLs, text, apps, or remote controls to this TV via ADB (port 5555) and audit open ports."
                        else "Scan 78 high-risk ports and check whether ADB (5555) is exposed on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onScanPorts(AdbTcpClient.fullSecurityPorts) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Terminal, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Full Audit (78)", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    adbStatus = AdbTcpClient.checkAdbPort(device.ip, 5555)
                                    if (device.openPorts.any { it.port == 8008 }) {
                                        castInfo = AdbTcpClient.fetchCastDeviceInfo(device.ip)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Check ADB 5555", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    adbStatus?.let { st ->
                        Spacer(modifier = Modifier.height(8.dp))
                        val isOpen = st.startsWith("OPEN", true)
                        StatusPill(
                            label = st,
                            textColor = if (isOpen) c.danger else c.positive,
                            backgroundColor = if (isOpen) c.dangerSoft else c.positiveSoft
                        )
                    }

                    castInfo?.let { ci ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = ci,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = c.textSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surfaceSubtle)
                                .padding(10.dp)
                        )
                    }

                    if (isTvDevice) {
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = c.border)
                        Spacer(modifier = Modifier.height(10.dp))

                        if (onOpenScreenViewer != null) {
                            Button(
                                onClick = onOpenScreenViewer,
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.accent,
                                    contentColor = c.accentInk
                                )
                            ) {
                                Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Screen Viewer (Read-Only)", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        // Send Link / Text straight to TV screen
                        Text("Send to TV Screen", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "YouTube" to "am start -a android.intent.action.VIEW -d https://www.youtube.com",
                                "Netflix" to "monkey -p com.netflix.ninja -c android.intent.category.LAUNCHER 1",
                                "Prime" to "monkey -p com.amazon.amazonvideo.livingroom -c android.intent.category.LAUNCHER 1",
                                "Settings" to "am start -a android.settings.SETTINGS"
                            ).forEach { (label, cmd) ->
                                FilterChip(
                                    selected = false,
                                    onClick = { sendAdb(cmd) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = sendToTvInput,
                                onValueChange = { sendToTvInput = it },
                                placeholder = { Text("YouTube link, URL, or text for TV") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val txt = sendToTvInput.trim()
                                    if (txt.isBlank()) return@Button
                                    val cmd = if (txt.startsWith("http://", true) || txt.startsWith("https://", true)) {
                                        "am start -a android.intent.action.VIEW -d \"$txt\""
                                    } else {
                                        val escaped = txt.replace(" ", "%s").replace("\"", "")
                                        "input text \"$escaped\""
                                    }
                                    sendAdb(cmd)
                                },
                                enabled = !runningCmd,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send to TV", modifier = Modifier.size(18.dp))
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text("TV Remote Controls", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RemoteButton("Power", Icons.Rounded.PowerSettingsNew, Modifier.weight(1f)) { sendAdb("input keyevent 26") }
                            RemoteButton("Home", Icons.Rounded.Home, Modifier.weight(1f)) { sendAdb("input keyevent 3") }
                            RemoteButton("Back", Icons.AutoMirrored.Rounded.ArrowBack, Modifier.weight(1f)) { sendAdb("input keyevent 4") }
                            RemoteButton("Mute", Icons.AutoMirrored.Rounded.VolumeOff, Modifier.weight(1f)) { sendAdb("input keyevent 164") }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RemoteButton("Up", Icons.Rounded.KeyboardArrowUp, Modifier.weight(1f)) { sendAdb("input keyevent 19") }
                            RemoteButton("Down", Icons.Rounded.KeyboardArrowDown, Modifier.weight(1f)) { sendAdb("input keyevent 20") }
                            RemoteButton("Left", Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.weight(1f)) { sendAdb("input keyevent 21") }
                            RemoteButton("Right", Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.weight(1f)) { sendAdb("input keyevent 22") }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RemoteButton("OK", Icons.AutoMirrored.Rounded.Send, Modifier.weight(1f)) { sendAdb("input keyevent 23") }
                            RemoteButton("Vol −", Icons.AutoMirrored.Rounded.VolumeOff, Modifier.weight(1f)) { sendAdb("input keyevent 25") }
                            RemoteButton("Vol +", Icons.AutoMirrored.Rounded.VolumeUp, Modifier.weight(1f)) { sendAdb("input keyevent 24") }
                            RemoteButton("Play", Icons.Rounded.PlayArrow, Modifier.weight(1f)) { sendAdb("input keyevent 85") }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Advanced ADB Shell", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "Model" to "getprop ro.product.model",
                                "Android" to "getprop ro.build.version.release",
                                "IP" to "ip addr show wlan0",
                                "Screen" to "dumpsys power | grep mWakefulness",
                                "Apps" to "pm list packages -3"
                            ).forEach { (label, cmd) ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        commandInput = cmd
                                        sendAdb(cmd)
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = commandInput,
                                onValueChange = { commandInput = it },
                                placeholder = { Text("ADB shell command") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { sendAdb(commandInput) },
                                enabled = !runningCmd,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", modifier = Modifier.size(18.dp))
                            }
                        }

                        commandOutput?.let { out ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = out,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = c.textPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surfaceSubtle)
                                    .padding(10.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Tip: Change Device Type below to Smart TV if you want to send remote commands to this device.",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
            }

            // Live Ping Widget
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Ping", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        OutlinedButton(
                            onClick = if (pingRunning) onStopPing else onStartPing,
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.NetworkCheck, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(if (pingRunning) "Stop" else "Ping (10x)", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val rtts = pingSamples.mapNotNull { it.rttMs }
                    LatencySparkline(values = rtts, lineColor = c.accent)
                }
            }

            // Open Ports & Security
            item {
                SectionCard {
                    Text("Open Ports (${device.openPorts.size})", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (device.openPorts.isEmpty()) {
                        Text("No open TCP ports detected yet. Tap Full Audit (78) above.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    } else {
                        device.openPorts.forEachIndexed { idx, p ->
                            if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${p.port} / ${p.service}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = c.textPrimary)
                                    Text(p.banner ?: p.description, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                RiskPill(p.risk)
                            }
                        }
                    }
                }
            }

            // Identity Card
            item {
                SectionCard {
                    Text("Identity", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    KeyValueRow("IP Address", device.ip)
                    KeyValueRow("MAC Address", device.effectiveMac ?: "Hidden by Android 11+")
                    device.vendor?.let { KeyValueRow("Vendor", it, tabular = false) }
                    device.hostname?.let { KeyValueRow("Hostname", it, tabular = false) }
                    device.mdnsName?.let { KeyValueRow("mDNS", it, tabular = false) }
                    device.netbiosName?.let { KeyValueRow("NetBIOS", it, tabular = false) }
                    device.httpTitle?.let { KeyValueRow("Web Title", it, tabular = false) }
                    KeyValueRow("Last Seen", fmt.format(Date(device.lastSeenMs)))
                }
            }

            // Label & Controls
            item {
                SectionCard {
                    Text("Label & Wake-on-LAN", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Custom Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TrustStatus.entries.forEach { t ->
                            FilterChip(selected = trust == t, onClick = { trust = t }, label = { Text(t.label, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DeviceCategory.entries.forEach { cat ->
                            FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customMac,
                        onValueChange = { customMac = it },
                        label = { Text("MAC Address (for Wake-on-LAN)") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onSave(customName, selectedCategory, trust, customMac, notes) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                        ) {
                            Icon(Icons.Rounded.Save, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save")
                        }
                        OutlinedButton(
                            onClick = {
                                if (customMac.isNotBlank()) onWakeOnLan(customMac)
                                else onMessage("Add MAC address first")
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Wake PC")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = c.textPrimary, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textPrimary, maxLines = 1)
    }
}
