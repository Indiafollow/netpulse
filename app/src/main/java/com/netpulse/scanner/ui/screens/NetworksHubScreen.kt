package com.netpulse.scanner.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.SavedNetworkProfile
import com.netpulse.scanner.data.ThemeMode
import com.netpulse.scanner.ui.components.NetPulseLogoMark
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.SectionHeader
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NetworksHubScreen(
    state: NetPulseUiState,
    onOpenNetwork: (String) -> Unit,
    onDeleteNetwork: (String) -> Unit,
    onRefresh: () -> Unit,
    onCycleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestLocation: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val info = state.networkInfo
    val currentKey = if (info.isConnected) info.networkKey else null
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    val savedOthers = remember(state.savedNetworks, currentKey) {
        state.savedNetworks
            .filter { it.key != currentKey }
            .sortedByDescending { it.lastScannedMs }
    }
    val currentSaved = remember(state.savedNetworks, currentKey) {
        currentKey?.let { k -> state.savedNetworks.firstOrNull { it.key == k } }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Minimal Clean Header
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
                        Text("NetPulse", style = MaterialTheme.typography.titleMedium, color = c.textPrimary, fontWeight = FontWeight.Bold)
                        Text("Select a router or Wi-Fi network", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCycleTheme) {
                        Icon(
                            imageVector = if (state.settings.themeMode == ThemeMode.DARK || (state.settings.themeMode == ThemeMode.SYSTEM && c.isDark)) {
                                Icons.Rounded.LightMode
                            } else Icons.Rounded.DarkMode,
                            contentDescription = "Theme",
                            tint = c.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = c.textSecondary, modifier = Modifier.size(21.dp))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = c.textSecondary, modifier = Modifier.size(21.dp))
                    }
                }
            }
        }

        // Location permission banner if Wi-Fi SSID is hidden
        if (info.isConnected && !info.locationGranted) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onRequestLocation),
                    color = c.warningSoft,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = c.warning, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Allow Location permission so NetPulse can separate networks by their real Wi-Fi name (SSID).",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.warning,
                            modifier = Modifier.weight(1f)
                        )
                        Text("Allow", style = MaterialTheme.typography.labelSmall, color = c.warning, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Current Connected Network Hero Card (NO auto-scan!)
        item {
            SectionHeader("Current Network")
            Spacer(modifier = Modifier.height(6.dp))
            SectionCard(onClick = if (info.isConnected) ({ onOpenNetwork(info.networkKey) }) else null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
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
                                text = if (info.isConnected) info.displayNetworkName else "No Wi-Fi Connected",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (info.isConnected) {
                                    "${info.bandLabel} · Gateway ${info.gatewayIp.ifBlank { "—" }}${if (info.linkSpeedMbps > 0) " · ${info.linkSpeedMbps} Mbps" else ""}"
                                } else "Connect to Wi-Fi, or browse a saved network below",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    StatusPill(
                        label = if (info.isConnected) "Connected" else "Offline",
                        textColor = if (info.isConnected) c.positive else c.danger,
                        backgroundColor = if (info.isConnected) c.positiveSoft else c.dangerSoft,
                        leadingDot = true
                    )
                }

                if (info.isConnected) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = c.border)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val devCnt = currentSaved?.deviceCount ?: state.allDevices.count { it.networkKey == info.networkKey }
                        val camCnt = currentSaved?.cameraCount ?: state.allCameras.count { it.networkKey == info.networkKey }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("$devCnt devices", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = c.textSecondary)
                            Text("$camCnt cameras", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = c.textSecondary)
                        }
                        if (currentSaved != null && currentSaved.lastScannedMs > 0L) {
                            Text(
                                text = "Scanned ${fmt.format(Date(currentSaved.lastScannedMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onOpenNetwork(info.networkKey) },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                    ) {
                        Text("Open ${info.displayNetworkName}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Previously Saved / Scanned Networks (accessible even offline!)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader("Saved Networks (${savedOthers.size})")
        }

        if (savedOthers.isEmpty()) {
            item {
                SectionCard(contentPadding = 16.dp) {
                    Text(
                        text = "When you scan different Wi-Fi routers (like JioFiber, FTTH, Office), each one stays saved separately here — devices never mix together.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(savedOthers, key = { it.key }) { net ->
                SavedNetworkCard(
                    profile = net,
                    lastScannedLabel = if (net.lastScannedMs > 0L) fmt.format(Date(net.lastScannedMs)) else "Not scanned yet",
                    onOpen = { onOpenNetwork(net.key) },
                    onDelete = { onDeleteNetwork(net.key) }
                )
            }
        }
    }
}

@Composable
private fun SavedNetworkCard(
    profile: SavedNetworkProfile,
    lastScannedLabel: String,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.border)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Router, null, tint = c.textSecondary, modifier = Modifier.size(21.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Devices, null, tint = c.textMuted, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("${profile.deviceCount}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = c.textMuted)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Videocam, null, tint = c.textMuted, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("${profile.cameraCount}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = c.textMuted)
                    }
                    Text(
                        text = profile.gatewayIp.ifBlank { profile.subnetCidr },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted
                    )
                }
                Text(lastScannedLabel, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove network", tint = c.textMuted, modifier = Modifier.size(18.dp))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = c.textMuted, modifier = Modifier.size(20.dp))
        }
    }
}
