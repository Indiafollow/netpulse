package com.netpulse.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.network.AuditSeverity
import com.netpulse.scanner.network.LanBroadcastEntry
import com.netpulse.scanner.network.RouterAuditEngine
import com.netpulse.scanner.network.RouterAuditReport
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouterAuditPane(
    state: NetPulseUiState,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val gatewayIp = state.activeNetworkProfile?.gatewayIp?.ifBlank { state.networkInfo.gatewayIp }
        ?: state.networkInfo.gatewayIp

    var report by remember(gatewayIp) { mutableStateOf<RouterAuditReport?>(null) }
    var auditing by remember { mutableStateOf(false) }

    var broadcasts by remember { mutableStateOf<List<LanBroadcastEntry>>(emptyList()) }
    var scanningBroadcasts by remember { mutableStateOf(false) }
    var broadcastsScannedOnce by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Router Identity & Quick Audit Card
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Router, null, tint = c.accent, modifier = Modifier.size(21.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = report?.vendorHint ?: state.networkInfo.displayNetworkName,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (gatewayIp.isNotBlank()) "Gateway $gatewayIp" else "Not connected to Wi-Fi",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted
                            )
                        }
                    }
                    report?.let { r ->
                        val highCount = r.findings.count { it.severity == AuditSeverity.HIGH }
                        val warnCount = r.findings.count { it.severity == AuditSeverity.WARN }
                        StatusPill(
                            label = when {
                                highCount > 0 -> "$highCount High"
                                warnCount > 0 -> "$warnCount Warn"
                                else -> "Healthy"
                            },
                            textColor = when {
                                highCount > 0 -> c.danger
                                warnCount > 0 -> c.warning
                                else -> c.positive
                            },
                            backgroundColor = when {
                                highCount > 0 -> c.dangerSoft
                                warnCount > 0 -> c.warningSoft
                                else -> c.positiveSoft
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                KeyValueRow("DNS Servers", state.networkInfo.dnsServers.joinToString(", ").ifBlank { "—" })
                state.networkInfo.publicIp?.let { KeyValueRow("Public IP", it) }
                state.networkInfo.ispName?.let { KeyValueRow("ISP", it, tabular = false) }
                report?.adminTitle?.let { KeyValueRow("Admin Page", it, tabular = false) }
                report?.serverHeader?.let { KeyValueRow("Server Banner", it, tabular = false) }
                report?.upnp?.let { u ->
                    val modelLabel = listOfNotNull(u.manufacturer, u.modelName ?: u.friendlyName).distinct().joinToString(" · ")
                    if (modelLabel.isNotBlank()) KeyValueRow("UPnP Device", modelLabel, tabular = false)
                }

                report?.latency?.let { lat ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RouterMiniStat("Min", lat.minMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                        RouterMiniStat("Avg", lat.avgMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                        RouterMiniStat("Max", lat.maxMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                        RouterMiniStat("Loss", "${lat.lossPercent}%", Modifier.weight(1f))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (gatewayIp.isBlank()) {
                                onMessage("Connect to a Wi-Fi router first")
                                return@Button
                            }
                            auditing = true
                            scope.launch {
                                report = RouterAuditEngine.runRouterAudit(context, gatewayIp)
                                auditing = false
                            }
                        },
                        enabled = !auditing && gatewayIp.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        if (auditing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accentInk)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Auditing...")
                        } else {
                            Icon(Icons.Rounded.Security, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (report == null) "Run Audit" else "Re-Audit", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (gatewayIp.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val url = report?.preferredAdminUrl ?: "http://$gatewayIp"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Admin")
                        }
                    }
                }
            }
        }

        // Security Audit Findings
        report?.let { r ->
            item {
                SectionCard {
                    Text("Security Checklist", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    r.findings.forEachIndexed { idx, f ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                        val icon = when (f.severity) {
                            AuditSeverity.HIGH -> Icons.Rounded.ErrorOutline
                            AuditSeverity.WARN -> Icons.Rounded.WarningAmber
                            AuditSeverity.INFO -> Icons.Rounded.Info
                            AuditSeverity.GOOD -> Icons.Rounded.CheckCircle
                        }
                        val tint = when (f.severity) {
                            AuditSeverity.HIGH -> c.danger
                            AuditSeverity.WARN -> c.warning
                            AuditSeverity.INFO -> c.accent
                            AuditSeverity.GOOD -> c.positive
                        }
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                            Spacer(modifier = Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(f.detail, style = MaterialTheme.typography.labelSmall, color = c.textMuted, lineHeight = 16.sp)
                            }
                        }
                    }
                }
            }

            // Router Ports Grid
            item {
                SectionCard {
                    val openCount = r.openPorts.count { it.open }
                    Text("Gateway Ports ($openCount open)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        r.openPorts.forEach { p ->
                            StatusPill(
                                label = "${p.port} ${p.service}",
                                textColor = if (p.open) {
                                    if (p.port == 23) c.danger else if (p.port == 7547 || p.port == 80) c.warning else c.accent
                                } else c.textMuted,
                                backgroundColor = if (p.open) {
                                    if (p.port == 23) c.dangerSoft else if (p.port == 7547 || p.port == 80) c.warningSoft else c.accentSoft
                                } else c.surfaceSubtle
                            )
                        }
                    }
                }
            }
        }

        // Live LAN Broadcasts (SSDP / UPnP)
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("LAN Broadcasts (UPnP / SSDP)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = "Public service announcements sent by smart devices on Wi-Fi (not private browsing traffic).",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        scanningBroadcasts = true
                        scope.launch {
                            broadcasts = RouterAuditEngine.scanLanBroadcasts(context)
                            broadcastsScannedOnce = true
                            scanningBroadcasts = false
                            if (broadcasts.isEmpty()) onMessage("No UPnP/SSDP broadcasts heard")
                        }
                    },
                    enabled = !scanningBroadcasts,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    if (scanningBroadcasts) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Listening on 239.255.255.250:1900...")
                    } else {
                        Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (broadcastsScannedOnce) "Rescan LAN Broadcasts" else "Scan LAN Broadcasts")
                    }
                }
            }
        }

        if (broadcasts.isNotEmpty()) {
            items(broadcasts, key = { it.key }) { entry ->
                SectionCard(
                    contentPadding = 12.dp,
                    onClick = entry.locationUrl?.let { url ->
                        {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(entry.category, c.accent, c.accentSoft)
                                Text(
                                    text = entry.ip,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                                    color = c.textPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = entry.serviceType,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            entry.serverBanner?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (entry.locationUrl != null) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open", tint = c.textMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        } else if (broadcastsScannedOnce) {
            item {
                SectionCard {
                    Text(
                        text = "No UPnP/SSDP announcements received. Some routers or mesh nodes isolate multicast broadcasts (AP isolation).",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        }

        // Practical Router Logging Note
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceSubtle)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Rounded.Info, null, tint = c.textMuted, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Tip: To see network-wide per-device bandwidth or visited DNS domains without touching each device, check your router's Admin panel above (or run OpenWrt / AdGuard Home / Pi-hole on your router).",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun RouterMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = NetPulseThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(c.surfaceSubtle)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold),
            color = c.textPrimary,
            maxLines = 1
        )
    }
}
