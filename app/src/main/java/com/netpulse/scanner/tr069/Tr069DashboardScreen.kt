package com.netpulse.scanner.tr069

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.netpulse.scanner.data.NetPulseRepository
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Tr069DashboardScreen(
    device: NetworkDevice?,
    initialTarget: String = device?.ip.orEmpty(),
    initialPort: Int = Tr069InspectorEngine.DEFAULT_TR069_PORT,
    onBack: (() -> Unit)? = null,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { NetPulseRepository(context.applicationContext) }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US) }

    var targetInput by remember(device?.id, initialTarget) { mutableStateOf(initialTarget) }
    var portInput by remember(initialPort) { mutableStateOf(initialPort.toString()) }
    var inspecting by remember { mutableStateOf(false) }
    var report by remember(device?.id, initialTarget) { mutableStateOf<Tr069InspectionReport?>(null) }
    var history by remember { mutableStateOf<List<Tr069HistoryEntry>>(emptyList()) }
    var expandedTopicId by remember { mutableStateOf<String?>(null) }
    var showRawHttp by remember { mutableStateOf(false) }

    val parsedPort = (portInput.toIntOrNull() ?: Tr069InspectorEngine.DEFAULT_TR069_PORT).coerceIn(1, 65535)
    val historyKey = remember(targetInput, parsedPort) {
        "${targetInput.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_")}_$parsedPort"
    }

    LaunchedEffect(historyKey) {
        if (targetInput.isNotBlank()) {
            history = repo.loadTr069History(historyKey)
        }
    }

    fun runInspection() {
        val clean = targetInput.trim()
        if (clean.isBlank()) {
            onMessage("Enter a target IP address or hostname")
            return
        }
        inspecting = true
        scope.launch {
            val res = Tr069InspectorEngine.inspect(
                targetHostOrIp = clean,
                port = parsedPort,
                knownDevice = device
            )
            report = res
            val statusCode = res.httpsInspection?.statusCode ?: res.httpInspection?.statusCode
            val entry = Tr069HistoryEntry(
                timestampMs = res.inspectedAtMs,
                ip = res.ip.ifBlank { clean },
                port = res.port,
                tcpState = res.tcpState,
                confidence = res.confidence,
                responseTimeMs = res.tcpLatencyMs,
                httpStatusCode = statusCode,
                summary = res.protocolSummary
            )
            val updated = (listOf(entry) + history).take(30)
            history = updated
            repo.saveTr069History(historyKey, updated)
            inspecting = false
        }
    }

    // Auto-run once if launched from a specific device detail screen
    LaunchedEffect(device?.id) {
        if (device != null && targetInput.isNotBlank() && report == null) {
            runInspection()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
    ) {
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.card)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TR-069 / CWMP Inspector",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = device?.displayName ?: targetInput.ifBlank { "Local LAN Device" },
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = { if (!inspecting) runInspection() }, enabled = !inspecting) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Re-inspect", tint = c.accent)
                }
            }
            HorizontalDivider(color = c.border)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (onBack != null) 16.dp else 0.dp,
                end = if (onBack != null) 16.dp else 0.dp,
                top = if (onBack != null) 12.dp else 0.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. TR-069 Service Card + Confidence Indicator
            item {
                val conf = report?.confidence
                val (confColor, confBg) = when (conf) {
                    Tr069Confidence.CONFIRMED -> c.positive to c.positiveSoft
                    Tr069Confidence.LIKELY -> c.accent to c.accentSoft
                    Tr069Confidence.SUSPECTED -> c.warning to c.warningSoft
                    Tr069Confidence.NOT_TR069 -> c.textSecondary to c.surfaceSubtle
                    Tr069Confidence.UNREACHABLE -> c.textMuted to c.surfaceSubtle
                    Tr069Confidence.ERROR -> c.danger to c.dangerSoft
                    null -> c.textMuted to c.surfaceSubtle
                }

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
                                Text("TR-069 / CWMP Service", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                Text(
                                    text = "Read-only LAN service verification",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                            }
                        }
                        StatusPill(
                            label = conf?.shortLabel ?: "Idle",
                            textColor = confColor,
                            backgroundColor = confBg,
                            leadingDot = conf == Tr069Confidence.CONFIRMED || conf == Tr069Confidence.LIKELY
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetInput,
                            onValueChange = { targetInput = it.trim() },
                            label = { Text("IP or Hostname") },
                            placeholder = { Text("192.168.31.5") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = { Text("Port") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                            modifier = Modifier.width(92.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { runInspection() },
                        enabled = !inspecting && targetInput.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        if (inspecting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accentInk)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inspecting (Read-Only)...")
                        } else {
                            Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (report == null) "Inspect TR-069 Service" else "Re-Run Inspection", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Strict Read-Only Badge
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = c.positive, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Strict Read-Only: DNS, TCP connect & HTTP GET only. No SOAP/config changes, no credential guessing.",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            lineHeight = 15.sp
                        )
                    }

                    // Confidence & Evidence Reasons
                    report?.let { r ->
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = c.border)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = r.confidence.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = confColor,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        r.confidenceReasons.forEach { reason ->
                            Text(
                                text = "• $reason",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                lineHeight = 16.sp
                            )
                        }
                        if (r.error != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Error: ${r.error}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.danger
                            )
                        }
                    }
                }
            }

            // 2. Device Information Dashboard
            item {
                val r = report
                val openPorts = device?.openPorts.orEmpty()
                SectionCard {
                    Text("Device Information", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow("IP Address", r?.ip?.ifBlank { device?.ip.orEmpty() } ?: device?.ip.orEmpty().ifBlank { "—" })
                    KeyValueRow("Hostname", r?.hostname ?: device?.hostname ?: device?.mdnsName ?: "—", tabular = false)
                    KeyValueRow("MAC Address", device?.effectiveMac ?: "Hidden by Android 11+")
                    KeyValueRow("Manufacturer", device?.vendor ?: device?.ssdpManufacturer ?: "Unidentified", tabular = false)
                    KeyValueRow("Device Type", device?.effectiveCategory?.label ?: "Unclassified LAN Target", tabular = false)
                    KeyValueRow("Detected Service", r?.detectedServiceLabel ?: "Not inspected yet", tabular = false)
                    KeyValueRow("Protocol Info", r?.protocolSummary ?: "—", tabular = false)
                    KeyValueRow(
                        "Last Discovered",
                        device?.let { fmt.format(Date(it.lastSeenMs)) } ?: r?.let { fmt.format(Date(it.inspectedAtMs)) } ?: "—"
                    )
                    KeyValueRow("Confidence", r?.confidence?.label ?: "Not Inspected", tabular = false)
                    KeyValueRow("Security Status", r?.securityStatusLabel ?: "Pending Inspection", tabular = false)

                    if (openPorts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Open Ports (${openPorts.size})", style = MaterialTheme.typography.labelSmall, color = c.textMuted, fontWeight = FontWeight.Medium)
                        Spacer(modifier = Modifier.height(5.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            openPorts.forEach { p ->
                                StatusPill(
                                    label = "${p.port} / ${p.service}",
                                    textColor = if (p.port == parsedPort) c.warning else c.accent,
                                    backgroundColor = if (p.port == parsedPort) c.warningSoft else c.accentSoft
                                )
                            }
                        }
                    }

                    val services = device?.discoveredServices.orEmpty()
                    if (services.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        KeyValueRow("mDNS / SSDP Services", services.take(4).joinToString(", "), tabular = false)
                    }
                }
            }

            // 3. Read-Only Network Diagnostics
            report?.let { r ->
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.NetworkCheck, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Network Diagnostics", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tr069MiniStat("TCP ${r.port}", r.tcpState.label, Modifier.weight(1f))
                            Tr069MiniStat("TCP RTT", r.tcpLatencyMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                            Tr069MiniStat("Ping", r.reachabilityPingMs?.let { "$it ms" } ?: "—", Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        KeyValueRow(
                            "DNS Forward",
                            if (r.dns.resolvedIps.isNotEmpty()) r.dns.resolvedIps.joinToString(", ")
                            else r.dns.error ?: "Unresolved",
                            tabular = false
                        )
                        KeyValueRow("DNS Reverse", r.dns.reverseHostname ?: "None", tabular = false)
                        KeyValueRow("DNS Latency", r.dns.latencyMs?.let { "$it ms" } ?: "—")

                        val activeHttp = r.httpsInspection?.takeIf { it.statusCode != null } ?: r.httpInspection
                        if (activeHttp != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider(color = c.border)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { showRawHttp = !showRawHttp },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (activeHttp.isEncrypted) {
                                        Icon(Icons.Rounded.Lock, null, tint = c.positive, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Text(
                                        text = "HTTP/HTTPS Read-Only Response (${activeHttp.methodUsed})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Icon(
                                    if (showRawHttp) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    null,
                                    tint = c.textMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            if (activeHttp.statusCode != null) {
                                KeyValueRow("Endpoint", activeHttp.url, tabular = false)
                                KeyValueRow("Status", activeHttp.statusLine ?: activeHttp.statusCode.toString(), tabular = false)
                                activeHttp.serverHeader?.let { KeyValueRow("Server", it, tabular = false) }
                                activeHttp.contentType?.let { KeyValueRow("Content-Type", it, tabular = false) }
                                activeHttp.wwwAuthenticate?.let { KeyValueRow("WWW-Auth", it, tabular = false) }
                                activeHttp.responseTimeMs?.let { KeyValueRow("Response Time", "$it ms") }
                            } else {
                                Text(
                                    text = activeHttp.error ?: "No HTTP response received.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                            }

                            AnimatedVisibility(visible = showRawHttp) {
                                Column(modifier = Modifier.padding(top = 6.dp)) {
                                    if (activeHttp.headers.isNotEmpty()) {
                                        Text("Headers", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.surfaceSubtle)
                                                .horizontalScroll(rememberScrollState())
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = activeHttp.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp),
                                                color = c.textPrimary
                                            )
                                        }
                                    }
                                    activeHttp.bodySnippet?.let { snippet ->
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text("Response Snippet (max 500 chars)", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.surfaceSubtle)
                                                .horizontalScroll(rememberScrollState())
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = snippet,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp),
                                                color = c.textPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Management Capability Status (Honest: Not Verified unless evidenced!)
                item {
                    SectionCard {
                        Text("Management Capability Status", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "An open port alone does not prove any TR-069 capability is active or accessible.",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        r.capabilities.asList().forEachIndexed { idx, cap ->
                            if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 7.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(cap.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                    Text(cap.evidenceNote, style = MaterialTheme.typography.labelSmall, color = c.textMuted, lineHeight = 15.sp)
                                }
                                StatusPill(
                                    label = cap.status.label,
                                    textColor = if (cap.status == CapabilityVerification.OBSERVED) c.positive else c.textSecondary,
                                    backgroundColor = if (cap.status == CapabilityVerification.OBSERVED) c.positiveSoft else c.surfaceSubtle
                                )
                            }
                        }
                    }
                }

                // 5. Security Assessment
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Security, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Security Assessment", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(r.securityStatusLabel, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Spacer(modifier = Modifier.height(8.dp))
                        r.securityFindings.forEachIndexed { idx, f ->
                            if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                            val icon = when (f.severity) {
                                Tr069SecuritySeverity.HIGH -> Icons.Rounded.ErrorOutline
                                Tr069SecuritySeverity.WARN -> Icons.Rounded.WarningAmber
                                Tr069SecuritySeverity.INFO -> Icons.Rounded.Info
                                Tr069SecuritySeverity.GOOD -> Icons.Rounded.CheckCircle
                            }
                            val tint = when (f.severity) {
                                Tr069SecuritySeverity.HIGH -> c.danger
                                Tr069SecuritySeverity.WARN -> c.warning
                                Tr069SecuritySeverity.INFO -> c.accent
                                Tr069SecuritySeverity.GOOD -> c.positive
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                                Spacer(modifier = Modifier.width(9.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(f.explanation, style = MaterialTheme.typography.labelSmall, color = c.textMuted, lineHeight = 15.sp)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Action: ${f.recommendation}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.accent,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(c.accentSoft)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Service Availability History
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.History, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Availability History (${history.size})", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        if (history.isNotEmpty()) {
                            IconButton(onClick = {
                                repo.clearTr069History(historyKey)
                                history = emptyList()
                                onMessage("TR-069 history cleared")
                            }) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history", tint = c.textMuted, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                    if (history.isEmpty()) {
                        Text(
                            text = "No inspection history recorded for this target yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                        history.take(10).forEachIndexed { idx, h ->
                            if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${h.tcpState.label} · ${h.confidence.shortLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textPrimary
                                    )
                                    Text(
                                        text = "${fmt.format(Date(h.timestampMs))} · ${h.summary}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = h.responseTimeMs?.let { "$it ms" } ?: "—",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (h.tcpState == TcpPortState.OPEN) c.positive else c.textMuted
                                )
                            }
                        }
                    }
                }
            }

            // 7. Educational TR-069 / CWMP Guide
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.School, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Learn: TR-069 / CWMP Basics", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Tr069EducationData.topics.forEachIndexed { idx, topic ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 6.dp))
                        val isOpen = expandedTopicId == topic.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedTopicId = if (isOpen) null else topic.id }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(topic.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                    Text(topic.summary, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                }
                                Icon(
                                    if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    null,
                                    tint = c.textMuted
                                )
                            }
                            AnimatedVisibility(visible = isOpen) {
                                Text(
                                    text = topic.details,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    lineHeight = 16.sp,
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.surfaceSubtle)
                                        .padding(8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact selector pane shown inside `Tools → TR-069` so users can either
 * pick a discovered device (like SetTopBox-5125.lan) or enter any custom IP/hostname.
 */
@Composable
fun Tr069ToolsPane(
    state: NetPulseUiState,
    onOpenDeviceInspector: (device: NetworkDevice?, target: String, port: Int) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var customTarget by remember(state.networkInfo.gatewayIp) {
        mutableStateOf(
            state.devices.firstOrNull { d -> d.openPorts.any { it.port == 7547 } }?.ip
                ?: state.networkInfo.gatewayIp.ifBlank { "192.168.31.5" }
        )
    }
    var customPort by remember { mutableStateOf("7547") }
    val suspected = remember(state.devices) {
        state.devices.filter { d -> d.openPorts.any { it.port == 7547 } }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Router, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("TR-069 / CWMP Inspector", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Verify whether TCP port 7547 on a router, ONT, or set-top box is actually TR-069/CWMP using strict read-only checks.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customTarget,
                        onValueChange = { customTarget = it.trim() },
                        label = { Text("IP or Hostname") },
                        placeholder = { Text("192.168.31.5") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customPort,
                        onValueChange = { customPort = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(92.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val port = (customPort.toIntOrNull() ?: 7547).coerceIn(1, 65535)
                        val match = state.devices.firstOrNull {
                            it.ip == customTarget || it.hostname.equals(customTarget, true)
                        }
                        onOpenDeviceInspector(match, customTarget, port)
                    },
                    enabled = customTarget.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open TR-069 Dashboard", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (suspected.isNotEmpty()) {
            item {
                Text("Devices with Port 7547 Open (${suspected.size})", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
            }
            items(suspected, key = { it.id }) { d ->
                SectionCard(
                    contentPadding = 12.dp,
                    onClick = { onOpenDeviceInspector(d, d.ip, 7547) }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(d.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                            Text(
                                text = "${d.ip}${d.hostname?.let { " · $it" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted
                            )
                        }
                        StatusPill("Suspected", c.warning, c.warningSoft)
                    }
                }
            }
        }

        val others = state.devices.filter { it.isOnline && !it.isThisDevice && it.openPorts.none { p -> p.port == 7547 } }.take(8)
        if (others.isNotEmpty()) {
            item {
                Text("Other Online Devices", style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
            }
            items(others, key = { it.id }) { d ->
                SectionCard(
                    contentPadding = 12.dp,
                    onClick = { onOpenDeviceInspector(d, d.ip, 7547) }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(d.displayName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = c.textPrimary)
                            Text(d.ip, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = c.textMuted)
                        }
                        Text("Inspect", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Tr069MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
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
