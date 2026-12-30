package com.netpulse.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.PortRisk
import com.netpulse.scanner.data.ThemeMode
import com.netpulse.scanner.ui.components.ActiveScanIndicator
import com.netpulse.scanner.ui.components.DeviceIconBadge
import com.netpulse.scanner.ui.components.LatencySparkline
import com.netpulse.scanner.ui.components.NetPulseLogoMark
import com.netpulse.scanner.ui.components.PrecisionGauge
import com.netpulse.scanner.ui.components.RiskPill
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.SectionHeader
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.components.TrustPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

@Composable
fun OverviewScreen(
    state: NetPulseUiState,
    onScan: () -> Unit,
    onRefresh: () -> Unit,
    onCycleTheme: () -> Unit,
    onRequestLocation: () -> Unit,
    onOpenDevicesTab: () -> Unit,
    onOpenTool: (String) -> Unit,
    onSelectDevice: (NetworkDevice) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val info = state.networkInfo

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Brand Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NetPulseLogoMark(size = 34.dp, badgeBackground = true)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "NetPulse",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Home Network Monitor",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCycleTheme) {
                        Icon(
                            imageVector = if (state.settings.themeMode == ThemeMode.DARK || (state.settings.themeMode == ThemeMode.SYSTEM && c.isDark)) {
                                Icons.Rounded.LightMode
                            } else {
                                Icons.Rounded.DarkMode
                            },
                            contentDescription = "Switch theme",
                            tint = c.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh network",
                            tint = c.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        // Network Hero Card
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (info.isConnected) c.accentSoft else c.dangerSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (info.isConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = if (info.isConnected) c.accent else c.danger,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = info.ssid ?: info.connectionType,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (info.isConnected) {
                                    "${info.bandLabel} · ${info.signalQualityLabel}${if (info.linkSpeedMbps > 0) " · ${info.linkSpeedMbps} Mbps" else ""}"
                                } else "Connect to your home Wi-Fi",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusPill(
                        label = if (info.isConnected) "Online" else "Offline",
                        textColor = if (info.isConnected) c.positive else c.danger,
                        backgroundColor = if (info.isConnected) c.positiveSoft else c.dangerSoft,
                        leadingDot = true
                    )
                }

                if (info.isConnected && !info.locationGranted) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onRequestLocation),
                        color = c.warningSoft,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.WarningAmber, null, tint = c.warning, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Grant Location permission to read Wi-Fi name & nearby channels.",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.warning,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Allow",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.warning,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (info.isConnected && info.frequencyMhz > 0) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Signal strength", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Text(
                            text = "${info.rssiDbm} dBm (${info.signalPercent}%)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = c.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { info.signalPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = when {
                            info.signalPercent >= 70 -> c.positive
                            info.signalPercent >= 45 -> c.accent
                            else -> c.warning
                        },
                        trackColor = c.surfaceSubtle
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = c.border, thickness = 1.dp)
                Spacer(modifier = Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetricCell("Local IP", info.localIp.ifBlank { "—" }, Modifier.weight(1f))
                    MetricCell("Gateway", info.gatewayIp.ifBlank { "—" }, Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetricCell("Subnet", info.scanCidr.ifBlank { "—" }, Modifier.weight(1f))
                    MetricCell(
                        "Public IP",
                        info.publicIp ?: "Tap refresh",
                        Modifier.weight(1f),
                        subtitle = info.ispName
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (state.scanProgress.isScanning) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft)
                            .padding(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                ActiveScanIndicator(size = 16.dp, color = c.accent)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = state.scanProgress.phase,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${state.scanProgress.foundCount} found",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = c.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { state.scanProgress.progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                            color = c.accent,
                            trackColor = c.card
                        )
                    }
                } else {
                    Button(
                        onClick = onScan,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.accent,
                            contentColor = c.accentInk
                        )
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Network", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Security Score & Device Stats Row
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionCard(
                    modifier = Modifier.weight(0.46f),
                    contentPadding = 14.dp
                ) {
                    Text("Security", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                    Spacer(modifier = Modifier.height(10.dp))
                    val secColor = when {
                        state.security.score >= 85 -> c.positive
                        state.security.score >= 65 -> c.warning
                        else -> c.danger
                    }
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        PrecisionGauge(
                            progress = state.security.score / 100f,
                            color = secColor,
                            modifier = Modifier.size(86.dp),
                            strokeWidth = 8.dp
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${state.security.score}",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                                    color = c.textPrimary
                                )
                                Text(
                                    text = "Grade ${state.security.grade}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                SectionCard(
                    modifier = Modifier.weight(0.54f),
                    onClick = onOpenDevicesTab,
                    contentPadding = 14.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Devices", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Icon(Icons.Rounded.ChevronRight, null, tint = c.textMuted, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniCountTile("Online", state.onlineCount, c.positive, Modifier.weight(1f))
                        MiniCountTile("New", state.newCount, c.warning, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniCountTile("Trusted", state.trustedCount, c.accent, Modifier.weight(1f))
                        MiniCountTile("Flagged", state.suspiciousCount, c.danger, Modifier.weight(1f))
                    }
                }
            }
        }

        // Quick Tools Grid
        item {
            Column {
                SectionHeader("Quick Actions")
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionTile("Cameras", Icons.Rounded.Videocam, Modifier.weight(1f)) { onOpenTool("cameras") }
                    QuickActionTile("Speed", Icons.Rounded.Speed, Modifier.weight(1f)) { onOpenTool("speed") }
                    QuickActionTile("Ports", Icons.Rounded.Terminal, Modifier.weight(1f)) { onOpenTool("ports") }
                    QuickActionTile("Router UI", Icons.Rounded.OpenInBrowser, Modifier.weight(1f)) {
                        val gw = info.gatewayIp
                        if (gw.isNotBlank()) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$gw")))
                            }
                        }
                    }
                }
            }
        }

        // Latency Card
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Gateway Latency", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Router", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            Text(
                                text = state.gatewayLatencyMs?.let { "$it ms" } ?: "—",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = c.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Internet", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            Text(
                                text = state.internetLatencyMs?.let { "$it ms" } ?: "—",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = c.positive,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LatencySparkline(values = state.gatewayLatencyHistory, lineColor = c.accent)
            }
        }

        // Security Findings (only when issues exist)
        if (state.security.issues.isNotEmpty()) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Security, null, tint = c.warning, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Security Notes", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    state.security.issues.take(4).forEachIndexed { idx, issue ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(issue.title, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            RiskPill(issue.severity)
                        }
                    }
                }
            }
        }

        // Recent Devices Preview
        if (state.devices.isNotEmpty()) {
            item {
                SectionHeader("Connected Devices", actionLabel = "View all (${state.devices.size})", onAction = onOpenDevicesTab)
            }
            items(state.devices.take(5), key = { it.id }) { device ->
                CompactDeviceRow(device = device, onClick = { onSelectDevice(device) })
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val c = NetPulseThemeTokens.colors
    Column(modifier = modifier) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniCountTile(
    label: String,
    count: Int,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val c = NetPulseThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.surfaceSubtle)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Spacer(modifier = Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted, maxLines = 1)
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = c.textPrimary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.border)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = c.accent, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CompactDeviceRow(
    device: NetworkDevice,
    onClick: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    SectionCard(onClick = onClick, contentPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DeviceIconBadge(
                category = device.effectiveCategory,
                isOnline = device.isOnline,
                isGateway = device.isGateway,
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (device.isOnline) c.textPrimary else c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (device.isGateway) {
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPill("Router", c.accent, c.accentSoft)
                    } else if (device.isThisDevice) {
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPill("You", c.positive, c.positiveSoft)
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (device.isOnline) c.positive else c.textMuted)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = buildString {
                            append(device.ip)
                            device.vendor?.let { append(" · $it") }
                            if (device.openPorts.isNotEmpty()) append(" · ${device.openPorts.size} ports")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (device.isOnline && device.latencyMs != null) {
                    Text(
                        text = "${device.latencyMs} ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (device.latencyMs < 25) c.positive else c.textSecondary,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                if (!device.isGateway && !device.isThisDevice) {
                    TrustPill(device.trustStatus)
                } else if (device.highestRisk == PortRisk.HIGH) {
                    RiskPill(PortRisk.HIGH)
                }
            }
        }
    }
}
