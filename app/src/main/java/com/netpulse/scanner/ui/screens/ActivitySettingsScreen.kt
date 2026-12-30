package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import com.netpulse.scanner.BuildConfig
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.AccentPalette
import com.netpulse.scanner.data.EventType
import com.netpulse.scanner.data.ScanSpeed
import com.netpulse.scanner.data.ThemeMode
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.NetPulseLogoMark
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ActivityTab(val label: String) {
    EVENTS("Activity"),
    HISTORY("Scans"),
    SETTINGS("Settings")
}

@Composable
fun ActivitySettingsScreen(
    state: NetPulseUiState,
    onSetTheme: (ThemeMode) -> Unit,
    onSetAccentPalette: (AccentPalette) -> Unit,
    onSetScanSpeed: (ScanSpeed) -> Unit,
    onToggleAutoScan: (Boolean) -> Unit,
    onToggleBackgroundMonitor: (Boolean) -> Unit,
    onToggleAlertNewDevice: (Boolean) -> Unit,
    onToggleAlertGateway: (Boolean) -> Unit,
    onExport: () -> Unit,
    onClearHistory: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var tab by remember { mutableStateOf(ActivityTab.EVENTS) }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.padding(top = 14.dp, bottom = 10.dp)) {
            Text("Monitor & Settings", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
            Text("Alerts, scan logs, appearance & preferences", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }

        // Clean Segmented Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceSubtle)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ActivityTab.entries.forEach { t ->
                val selected = tab == t
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) c.card else c.surfaceSubtle)
                        .clickable { tab = t }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = t.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) c.textPrimary else c.textMuted,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (tab) {
            ActivityTab.EVENTS -> {
                if (state.events.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.History, null, tint = c.textMuted, modifier = Modifier.size(40.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("No events logged yet", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text("Run a scan to start tracking changes.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.events, key = { it.id }) { ev ->
                            val (icon, tint, bg) = when (ev.type) {
                                EventType.NEW_DEVICE -> Triple(Icons.Rounded.NewReleases, c.warning, c.warningSoft)
                                EventType.GATEWAY_ALERT, EventType.SECURITY_ALERT -> Triple(Icons.Rounded.WarningAmber, c.danger, c.dangerSoft)
                                EventType.SPEED_TEST -> Triple(Icons.Rounded.Speed, c.accent, c.accentSoft)
                                else -> Triple(Icons.Rounded.CheckCircleOutline, c.positive, c.positiveSoft)
                            }
                            SectionCard(contentPadding = 12.dp) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(bg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(ev.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                            Text(fmt.format(Date(ev.timestampMs)), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = c.textMuted)
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(ev.message, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ActivityTab.HISTORY -> {
                if (state.snapshots.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No past scans saved yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.snapshots, key = { it.timestampMs }) { s ->
                            SectionCard(contentPadding = 14.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(s.ssid.ifBlank { "Wi-Fi Network" }, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                    StatusPill(
                                        label = "Score ${s.securityScore}",
                                        textColor = if (s.securityScore >= 80) c.positive else c.warning,
                                        backgroundColor = if (s.securityScore >= 80) c.positiveSoft else c.warningSoft
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "${s.onlineDevices} online · ${s.newDevices} new · ${"%.1f".format(s.durationMs / 1000.0)}s${s.avgLatencyMs?.let { " · avg $it ms" } ?: ""}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = c.textSecondary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(fmt.format(Date(s.timestampMs)), style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                }
            }

            ActivityTab.SETTINGS -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Appearance
                    item {
                        SectionCard {
                            Text("Appearance", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Choose Light, Dark, or follow your phone theme.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ThemeMode.entries.forEach { m ->
                                    val selected = state.settings.themeMode == m
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSetTheme(m) },
                                        label = { Text(m.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = c.accentSoft,
                                            selectedLabelColor = c.accent
                                        )
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Accent Color Palette", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AccentPalette.entries.forEach { p ->
                                    val dotColor = when (p) {
                                        AccentPalette.BLUE -> androidx.compose.ui.graphics.Color(0xFF165DFC)
                                        AccentPalette.EMERALD -> androidx.compose.ui.graphics.Color(0xFF059669)
                                        AccentPalette.AMBER -> androidx.compose.ui.graphics.Color(0xFFD97706)
                                        AccentPalette.GRAPHITE -> androidx.compose.ui.graphics.Color(0xFF475569)
                                    }
                                    val selected = state.settings.accentPalette == p
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) c.accentSoft else c.surfaceSubtle)
                                            .clickable { onSetAccentPalette(p) }
                                            .padding(vertical = 8.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = p.label.substringBefore(" "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) c.accent else c.textSecondary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Scan Speed
                    item {
                        SectionCard {
                            Text("Scan Depth", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScanSpeed.entries.forEach { sp ->
                                    FilterChip(
                                        selected = state.settings.scanSpeed == sp,
                                        onClick = { onSetScanSpeed(sp) },
                                        label = { Text(sp.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = c.accentSoft,
                                            selectedLabelColor = c.accent
                                        )
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(state.settings.scanSpeed.description, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                    }

                    // Monitoring & Alerts
                    item {
                        SectionCard {
                            Text("Monitoring & Alerts", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Spacer(modifier = Modifier.height(6.dp))
                            SettingSwitchRow("Auto-scan on launch", "Refresh connected devices when opening NetPulse", state.settings.autoScanOnLaunch, onToggleAutoScan)
                            HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 4.dp))
                            SettingSwitchRow("Background watch (15 min)", "Periodically scan your Wi-Fi via WorkManager", state.settings.backgroundMonitorEnabled, onToggleBackgroundMonitor)
                            HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 4.dp))
                            SettingSwitchRow("Alert on new device", "Notify when an unknown device joins", state.settings.alertOnNewDevice, onToggleAlertNewDevice)
                            HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 4.dp))
                            SettingSwitchRow("Alert if router drops", "Notify if gateway stops responding", state.settings.alertOnGatewayDown, onToggleAlertGateway)
                        }
                    }

                    // Data Actions
                    item {
                        SectionCard {
                            Text("Data & Backup", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                    Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export JSON", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(onClick = onClearHistory, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                    Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp), tint = c.danger)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Clear Logs", style = MaterialTheme.typography.labelMedium, color = c.danger)
                                }
                            }
                        }
                    }

                    // About & Credits (no personal name)
                    item {
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NetPulseLogoMark(size = 38.dp, badgeBackground = true)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("NetPulse v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                    Text("Network Scanner, Diagnostics & Live CCTV Suite", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Rounded.Info, null, tint = c.textMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "On Android 11+ (non-rooted devices), system ARP access is restricted for privacy. NetPulse discovers devices and local CCTV streams via parallel TCP/ICMP probing, ONVIF WS-Discovery, mDNS/Bonjour, SSDP/UPnP XML, NetBIOS UDP 137, and HTTP title fingerprinting. All scans and camera credentials remain strictly local on your device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = c.border)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Credits & Open Source", style = MaterialTheme.typography.titleSmall, color = c.textPrimary, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            KeyValueRow("Media Engine", "LibVLC 3.6.0 (FFmpeg + HW) · Media3 Audio", tabular = false)
                            KeyValueRow("UI Toolkit", "Jetpack Compose · Material 3", tabular = false)
                            KeyValueRow("Discovery", "ONVIF · mDNS · SSDP · NetBIOS · UPnP", tabular = false)
                            KeyValueRow("Local CA", "BouncyCastle (opt-in proxy debugging)", tabular = false)
                            KeyValueRow("Background Jobs", "AndroidX WorkManager · Coroutines", tabular = false)
                            KeyValueRow("Privacy", "100% On-Device · No Telemetry", tabular = false)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Crafted for clean, fast local network diagnostics and authorized CCTV/IP webcam monitoring.",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.card,
                checkedTrackColor = c.accent
            )
        )
    }
}
