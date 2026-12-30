package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.TrustStatus
import com.netpulse.scanner.ui.components.ActiveScanIndicator
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

private enum class DeviceFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    NEW("New"),
    TRUSTED("Trusted"),
    SUSPICIOUS("Flagged"),
    OFFLINE("Offline")
}

@Composable
fun DevicesScreen(
    state: NetPulseUiState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onExport: () -> Unit,
    onSelectDevice: (NetworkDevice) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(DeviceFilter.ALL) }

    val filtered = remember(state.devices, query, filter) {
        state.devices.filter { d ->
            val matchesFilter = when (filter) {
                DeviceFilter.ALL -> true
                DeviceFilter.ONLINE -> d.isOnline
                DeviceFilter.NEW -> d.isOnline && d.trustStatus == TrustStatus.UNKNOWN && !d.isGateway && !d.isThisDevice
                DeviceFilter.TRUSTED -> d.trustStatus == TrustStatus.TRUSTED || d.trustStatus == TrustStatus.FAMILY
                DeviceFilter.SUSPICIOUS -> d.trustStatus == TrustStatus.SUSPICIOUS
                DeviceFilter.OFFLINE -> !d.isOnline
            }
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() || listOfNotNull(
                d.displayName, d.ip, d.mac, d.userCustomMac, d.vendor, d.hostname, d.httpTitle, d.mdnsName, d.effectiveCategory.label
            ).any { it.lowercase().contains(q) }
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Devices", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Text(
                    text = "${state.onlineCount} online · ${state.devices.size} total seen",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onExport) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = "Export JSON", tint = c.textSecondary)
                }
                Spacer(modifier = Modifier.width(2.dp))
                if (state.scanProgress.isScanning) {
                    Button(
                        onClick = onStopScan,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.dangerSoft, contentColor = c.danger),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onStartScan,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Live scan progress banner
        if (state.scanProgress.isScanning) {
            SectionCard(contentPadding = 12.dp, modifier = Modifier.padding(bottom = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        ActiveScanIndicator(size = 16.dp, color = c.accent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = state.scanProgress.phase,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${(state.scanProgress.progress * 100).toInt()}%",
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
                    trackColor = c.surfaceSubtle
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "Hosts swept: ${state.scanProgress.scannedHosts}/${state.scanProgress.totalHosts}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted
                    )
                    Text(
                        text = "${state.scanProgress.foundCount} active",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.positive,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search name, IP, vendor, port...", style = MaterialTheme.typography.bodySmall, color = c.textMuted) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = c.textMuted, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, null, tint = c.textMuted, modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = c.card,
                unfocusedContainerColor = c.card,
                focusedBorderColor = c.accent,
                unfocusedBorderColor = c.border,
                focusedTextColor = c.textPrimary,
                unfocusedTextColor = c.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DeviceFilter.entries.forEach { f ->
                val count = when (f) {
                    DeviceFilter.ALL -> state.devices.size
                    DeviceFilter.ONLINE -> state.onlineCount
                    DeviceFilter.NEW -> state.newCount
                    DeviceFilter.TRUSTED -> state.trustedCount
                    DeviceFilter.SUSPICIOUS -> state.suspiciousCount
                    DeviceFilter.OFFLINE -> state.devices.count { !it.isOnline }
                }
                val selected = filter == f
                FilterChip(
                    selected = selected,
                    onClick = { filter = f },
                    label = {
                        Text(
                            text = "${f.label} ($count)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                        )
                    },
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
                        selectedBorderColor = c.accent.copy(alpha = 0.4f)
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Rounded.Radar, null, tint = c.textMuted, modifier = Modifier.size(44.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (state.devices.isEmpty()) "No devices scanned yet" else "No matching devices",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (state.devices.isEmpty()) "Tap Scan to discover routers, phones, PCs, TVs, cameras, and smart devices on your Wi-Fi."
                        else "Try clearing your search or switching the filter chip.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                    if (state.devices.isEmpty() && !state.scanProgress.isScanning) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(onClick = onStartScan) {
                            Text("Start First Scan", color = c.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { device ->
                    CompactDeviceRow(device = device, onClick = { onSelectDevice(device) })
                }
            }
        }
    }
}
