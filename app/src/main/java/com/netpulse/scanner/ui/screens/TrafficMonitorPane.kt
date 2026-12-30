package com.netpulse.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.network.AppTrafficUsage
import com.netpulse.scanner.network.TrafficMonitorEngine
import com.netpulse.scanner.network.TrafficSnapshot
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun TrafficMonitorPane(state: NetPulseUiState) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(TrafficSnapshot()) }
    var downHistory by remember { mutableStateOf<List<Long>>(emptyList()) }
    var upHistory by remember { mutableStateOf<List<Long>>(emptyList()) }
    var hasUsageAccess by remember { mutableStateOf(TrafficMonitorEngine.hasUsageStatsPermission(context)) }
    var topApps by remember { mutableStateOf<List<AppTrafficUsage>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(false) }

    fun loadApps() {
        hasUsageAccess = TrafficMonitorEngine.hasUsageStatsPermission(context)
        if (hasUsageAccess && !loadingApps) {
            loadingApps = true
            scope.launch {
                topApps = TrafficMonitorEngine.queryTopWifiAppsLast24h(context)
                loadingApps = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadApps()
        val baseline = TrafficMonitorEngine.readCounters()
        var prev = baseline
        while (isActive) {
            delay(1000L)
            val now = TrafficMonitorEngine.readCounters()
            val dRate = (now.totalRx - prev.totalRx).coerceAtLeast(0L)
            val uRate = (now.totalTx - prev.totalTx).coerceAtLeast(0L)
            prev = now
            snapshot = TrafficSnapshot(
                downBytesPerSec = dRate,
                upBytesPerSec = uRate,
                sessionRxBytes = (now.totalRx - baseline.totalRx).coerceAtLeast(0L),
                sessionTxBytes = (now.totalTx - baseline.totalTx).coerceAtLeast(0L),
                totalWifiRxBytes = now.wifiRx,
                totalWifiTxBytes = now.wifiTx,
                rxPackets = now.rxPackets,
                txPackets = now.txPackets
            )
            downHistory = (downHistory + dRate).takeLast(32)
            upHistory = (upHistory + uRate).takeLast(32)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live RX/TX Throughput Card
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Data Flow", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    StatusPill("Real-Time (1s)", c.positive, c.positiveSoft, leadingDot = true)
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surfaceSubtle)
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ArrowDownward, null, tint = c.accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Download (RX)", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = TrafficMonitorEngine.formatRate(snapshot.downBytesPerSec),
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = c.accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Session: ${TrafficMonitorEngine.formatBytes(snapshot.sessionRxBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = c.textMuted
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surfaceSubtle)
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ArrowUpward, null, tint = c.warning, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Upload (TX)", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = TrafficMonitorEngine.formatRate(snapshot.upBytesPerSec),
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            color = c.warning,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Session: ${TrafficMonitorEngine.formatBytes(snapshot.sessionTxBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = c.textMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                DualTrafficChart(
                    downValues = downHistory,
                    upValues = upHistory,
                    downColor = c.accent,
                    upColor = c.warning
                )
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = c.border)
                Spacer(modifier = Modifier.height(6.dp))
                KeyValueRow("Wi-Fi Received (Boot)", TrafficMonitorEngine.formatBytes(snapshot.totalWifiRxBytes))
                KeyValueRow("Wi-Fi Sent (Boot)", TrafficMonitorEngine.formatBytes(snapshot.totalWifiTxBytes))
                KeyValueRow("Packets (RX / TX)", "${snapshot.rxPackets} / ${snapshot.txPackets}")
            }
        }

        // Per-App Wi-Fi Data Breakdown (Official Android NetworkStatsManager)
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Per-App Wi-Fi Usage (24h)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    OutlinedButton(
                        onClick = { loadApps() },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Refresh", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (!hasUsageAccess) {
                    Text(
                        text = "Grant Android Usage Access to see exactly how much data (Download/Upload MB) each app on this phone is sending and receiving over Wi-Fi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Enable Usage Access")
                    }
                } else if (topApps.isEmpty()) {
                    Text(
                        text = if (loadingApps) "Calculating app usage..." else "No significant Wi-Fi app traffic recorded in the last 24 hours.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                } else {
                    topApps.forEachIndexed { idx, app ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 7.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "↓ ${TrafficMonitorEngine.formatBytes(app.rxBytes)} · ↑ ${TrafficMonitorEngine.formatBytes(app.txBytes)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = c.textMuted
                                )
                            }
                            Text(
                                text = TrafficMonitorEngine.formatBytes(app.totalBytes),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = c.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Honest Android Sandbox Explanation + Router Admin shortcut
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, tint = c.textMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Android prevents non-rooted phones from capturing raw packets sent by other Wi-Fi devices. To check traffic for other home devices, open your router's Traffic/Bandwidth page directly below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
                val gw = state.activeNetworkProfile?.gatewayIp?.ifBlank { state.networkInfo.gatewayIp } ?: state.networkInfo.gatewayIp
                if (gw.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$gw"))) }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Router Admin ($gw)")
                    }
                }
            }
        }
    }
}

@Composable
private fun DualTrafficChart(
    downValues: List<Long>,
    upValues: List<Long>,
    downColor: Color,
    upColor: Color
) {
    val c = NetPulseThemeTokens.colors
    if (downValues.size < 2) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            Text("Sampling live traffic...", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        }
        return
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(82.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surfaceSubtle)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    ) {
        val maxVal = maxOf(
            downValues.maxOrNull() ?: 1L,
            upValues.maxOrNull() ?: 1L,
            1024L
        ).toFloat()
        val count = downValues.size
        val stepX = size.width / (count - 1).coerceAtLeast(1)

        fun buildPath(vals: List<Long>): Path {
            val p = Path()
            vals.forEachIndexed { idx, v ->
                val x = idx * stepX
                val y = size.height * (1f - (v / maxVal).coerceIn(0f, 1f))
                if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            return p
        }

        drawLine(color = c.border, start = Offset(0f, size.height), end = Offset(size.width, size.height), strokeWidth = 1.5f)
        drawPath(buildPath(upValues), color = upColor, style = Stroke(width = 2.6f, cap = StrokeCap.Round))
        drawPath(buildPath(downValues), color = downColor, style = Stroke(width = 3.0f, cap = StrokeCap.Round))
    }
}
