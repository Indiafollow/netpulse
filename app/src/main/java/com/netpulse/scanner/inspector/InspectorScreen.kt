package com.netpulse.scanner.inspector

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.netpulse.scanner.BuildConfig
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.network.TrafficMonitorEngine
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class InspectorTab(val label: String, val icon: ImageVector) {
    PROXY("Proxy", Icons.Rounded.SwapHoriz),
    PACKETS("Packets", Icons.Rounded.Visibility),
    DNS("DNS", Icons.Rounded.Dns),
    REPEATER("Repeater", Icons.Rounded.Repeat)
}

@Composable
fun InspectorScreen(
    state: NetPulseUiState,
    proxyServer: LocalHttpProxyServer,
    initialClientIp: String? = null,
    onConsumeInitialClientIp: () -> Unit = {},
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var subTab by remember { mutableStateOf(InspectorTab.PROXY) }

    LaunchedEffect(initialClientIp) {
        if (!initialClientIp.isNullOrBlank()) {
            subTab = InspectorTab.PROXY
        }
    }

    // Shared Repeater state so "Send to Repeater" from Proxy detail works seamlessly
    var repMethod by remember { mutableStateOf("GET") }
    var repUrl by remember { mutableStateOf("https://httpbin.org/get") }
    var repHeaders by remember { mutableStateOf("Accept: application/json\nUser-Agent: NetPulse-Inspector/5.1") }
    var repBody by remember { mutableStateOf("") }
    var repResponse by remember { mutableStateOf<HttpTransaction?>(null) }
    var repError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact segmented sub-tab row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InspectorTab.entries.forEach { tab ->
                val selected = subTab == tab
                FilterChip(
                    selected = selected,
                    onClick = { subTab = tab },
                    leadingIcon = {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (selected) c.accent else c.textMuted
                        )
                    },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium) },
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

        when (subTab) {
            InspectorTab.PROXY -> ProxyInspectorTab(
                state = state,
                proxyServer = proxyServer,
                initialClientIp = initialClientIp,
                onConsumeInitialClientIp = onConsumeInitialClientIp,
                onSendToRepeater = { tx ->
                    repMethod = if (tx.method == "CONNECT") "GET" else tx.method
                    repUrl = tx.url
                    repHeaders = tx.requestHeaders
                        .filterKeys {
                            !it.equals("Content-Length", true) &&
                                !it.equals("Proxy-Connection", true) &&
                                !it.equals("Accept-Encoding", true) &&
                                !it.equals("Connection", true) &&
                                !it.equals("Transfer-Encoding", true)
                        }
                        .entries.joinToString("\n") { "${it.key}: ${it.value}" }
                    repBody = tx.requestBody
                    repResponse = null
                    repError = null
                    subTab = InspectorTab.REPEATER
                },
                onMessage = onMessage
            )

            InspectorTab.PACKETS -> PacketsCaptureTab(onMessage = onMessage)

            InspectorTab.DNS -> DnsLogTab()

            InspectorTab.REPEATER -> RepeaterTab(
                method = repMethod,
                onMethodChange = { repMethod = it },
                url = repUrl,
                onUrlChange = { repUrl = it },
                headers = repHeaders,
                onHeadersChange = { repHeaders = it },
                body = repBody,
                onBodyChange = { repBody = it },
                response = repResponse,
                onResponse = { repResponse = it },
                error = repError,
                onError = { repError = it }
            )
        }
    }
}

@Composable
private fun ProxyInspectorTab(
    state: NetPulseUiState,
    proxyServer: LocalHttpProxyServer,
    initialClientIp: String? = null,
    onConsumeInitialClientIp: () -> Unit = {},
    onSendToRepeater: (HttpTransaction) -> Unit,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val isRunning by proxyServer.running.collectAsState()
    val activePort by proxyServer.port.collectAsState()
    val transactions by proxyServer.transactions.collectAsState()

    var portText by remember { mutableStateOf(activePort.toString()) }
    var decryptHttps by remember { mutableStateOf(proxyServer.decryptHttps) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var selectedClientIp by remember { mutableStateOf<String?>(null) }
    var proxyViewMode by remember { mutableStateOf("History") } // "History" or "Sites"
    var showSetupGuide by remember { mutableStateOf(false) }
    var selectedTx by remember { mutableStateOf<HttpTransaction?>(null) }

    LaunchedEffect(initialClientIp) {
        if (!initialClientIp.isNullOrBlank()) {
            selectedClientIp = InspectorHelpers.normalizeClientIp(initialClientIp)
            proxyViewMode = "History"
            showSetupGuide = true
            onConsumeInitialClientIp()
        }
    }

    val localIp = state.networkInfo.localIp.ifBlank { "127.0.0.1" }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    fun clientLabel(ip: String): String {
        val norm = InspectorHelpers.normalizeClientIp(ip)
        if (norm == "127.0.0.1") return "This Phone ($norm)"
        val match = state.allDevices.firstOrNull { it.ip == norm }
        return if (match != null) "${match.displayName} ($norm)" else norm
    }

    val discoveredClients = remember(transactions, selectedClientIp) {
        val set = linkedSetOf<String>()
        selectedClientIp?.let { set.add(InspectorHelpers.normalizeClientIp(it)) }
        transactions.forEach { tx ->
            if (tx.clientIp.isNotBlank()) set.add(InspectorHelpers.normalizeClientIp(tx.clientIp))
        }
        set.toList()
    }

    val filtered = remember(transactions, search, filter, selectedClientIp) {
        transactions.filter { tx ->
            val matchClient = selectedClientIp == null ||
                InspectorHelpers.normalizeClientIp(tx.clientIp) == selectedClientIp
            val matchFilter = when (filter) {
                "GET" -> tx.method == "GET"
                "POST" -> tx.method == "POST"
                "HTTPS" -> tx.scheme.equals("https", true)
                "Decrypted" -> tx.isDecryptedHttps
                else -> true
            }
            val q = search.trim()
            val matchQuery = q.isEmpty() ||
                tx.host.contains(q, true) ||
                tx.path.contains(q, true) ||
                tx.method.contains(q, true) ||
                tx.statusCode.toString().contains(q) ||
                tx.clientIp.contains(q)
            matchClient && matchFilter && matchQuery
        }
    }

    val siteSummaries = remember(transactions, selectedClientIp, search) {
        val q = search.trim()
        InspectorHelpers.summarizeSites(transactions, selectedClientIp).filter { s ->
            q.isEmpty() || s.host.contains(q, true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("HTTP/HTTPS Proxy", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = "Burp-style request inspector & history",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                    StatusPill(
                        label = if (isRunning) "Listening" else "Stopped",
                        textColor = if (isRunning) c.positive else c.textMuted,
                        backgroundColor = if (isRunning) c.positiveSoft else c.surfaceSubtle,
                        leadingDot = isRunning
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        enabled = !isRunning,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(108.dp)
                    )
                    Button(
                        onClick = {
                            if (isRunning) {
                                proxyServer.stop()
                                onMessage("Proxy stopped")
                            } else {
                                val p = (portText.toIntOrNull() ?: 8888).coerceIn(1024, 65535)
                                portText = p.toString()
                                scope.launch {
                                    proxyServer.start(p, decryptHttps)
                                        .onSuccess { onMessage("Proxy listening on $localIp:$p") }
                                        .onFailure { onMessage("Failed to start proxy: ${it.message}") }
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRunning) c.danger else c.accent,
                            contentColor = if (isRunning) Color.White else c.accentInk
                        ),
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) {
                        Icon(if (isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isRunning) "Stop Proxy" else "Start Proxy", fontWeight = FontWeight.SemiBold)
                    }
                }

                if (isRunning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow("This Phone", "127.0.0.1:$activePort")
                    KeyValueRow("Wi-Fi LAN Proxy", "$localIp:$activePort", valueColor = c.accent)
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = c.border)
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Decrypt HTTPS (Local CA)", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(
                            text = "Opt-in only: trusting apps or your own APIs",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                    Switch(
                        checked = decryptHttps,
                        onCheckedChange = {
                            decryptHttps = it
                            proxyServer.decryptHttps = it
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = c.card, checkedTrackColor = c.accent)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    val crtFile = proxyServer.getCaManager().exportPublicCaPemFile()
                                    shareFile(context, crtFile, "application/x-x509-ca-cert", "NetPulse Local CA Certificate")
                                }.onFailure { onMessage("CA export failed: ${it.message}") }
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Export CA .crt", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            if (transactions.isEmpty()) {
                                onMessage("No HTTP history to export")
                            } else {
                                runCatching {
                                    val file = exportProxyHistoryJson(context, transactions)
                                    shareFile(context, file, "application/json", "NetPulse Proxy History")
                                }.onFailure { onMessage("Export failed: ${it.message}") }
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Export JSON", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }

        // Authorized Device Proxy Setup Guide (collapsible, explicit opt-in)
        item {
            val proxyPortStr = if (isRunning) activePort.toString() else portText.ifBlank { "8888" }
            SectionCard(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSetupGuide = !showSetupGuide },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Devices, null, tint = c.accent, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Monitor a Specific Device (Proxy Setup)", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                            Text(
                                text = "Opt-in only · configure Wi-Fi proxy on that device",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                    Icon(
                        if (showSetupGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = c.textMuted
                    )
                }

                if (showSetupGuide) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = c.border)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(localIp))
                                onMessage("Copied Proxy IP: $localIp")
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("IP: $localIp", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(proxyPortStr))
                                onMessage("Copied Port: $proxyPortStr")
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(0.7f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Port: $proxyPortStr", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "1. Tap Start Proxy above so NetPulse listens on $localIp:$proxyPortStr.\n" +
                            "2. On your own test device (phone / laptop / TV on the same Wi-Fi), open Wi-Fi → Edit / Modify → Proxy → Manual and enter Host $localIp & Port $proxyPortStr.\n" +
                            "3. Websites/requests sent by that device appear right here tagged with its IP. For HTTPS bodies/headers on apps you control, toggle 'Decrypt HTTPS' and install the exported NetPulse_Local_CA.crt on that device.\n" +
                            "Note: Android & security rules do NOT allow silent interception (ARP spoofing/MITM) of unconfigured devices. Certificate-pinned apps reject local CAs.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Client Device Filter Chips
        if (discoveredClients.isNotEmpty() || selectedClientIp != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Device Filter",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedClientIp == null,
                            onClick = { selectedClientIp = null },
                            label = { Text("All Devices", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.accentSoft,
                                selectedLabelColor = c.accent
                            )
                        )
                        discoveredClients.forEach { cip ->
                            FilterChip(
                                selected = selectedClientIp == cip,
                                onClick = { selectedClientIp = cip },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Devices,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = if (selectedClientIp == cip) c.accent else c.textMuted
                                    )
                                },
                                label = { Text(clientLabel(cip), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.accentSoft,
                                    selectedLabelColor = c.accent
                                )
                            )
                        }
                    }
                }
            }
        }

        // Search, View Toggle (History / Sites) & Filters
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Filter site, path, IP, status...", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = c.textMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { proxyServer.clear(); onMessage("Proxy history cleared") }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history", tint = c.textMuted)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("History" to filtered.size, "Sites" to siteSummaries.size).forEach { (mode, count) ->
                            FilterChip(
                                selected = proxyViewMode == mode,
                                onClick = { proxyViewMode = mode },
                                leadingIcon = if (mode == "Sites") {
                                    {
                                        Icon(
                                            Icons.Rounded.Language,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = if (proxyViewMode == mode) c.accent else c.textMuted
                                        )
                                    }
                                } else null,
                                label = { Text("$mode ($count)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.accentSoft,
                                    selectedLabelColor = c.accent
                                )
                            )
                        }
                    }
                }
                if (proxyViewMode == "History") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("All", "GET", "POST", "HTTPS", "Decrypted").forEach { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = { Text(f, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.accentSoft,
                                    selectedLabelColor = c.accent
                                )
                            )
                        }
                    }
                }
            }
        }

        if (proxyViewMode == "Sites") {
            if (siteSummaries.isEmpty()) {
                item {
                    SectionCard {
                        Text(
                            text = if (selectedClientIp != null) "No websites seen from ${clientLabel(selectedClientIp!!)} yet. Make sure that device's Wi-Fi proxy is set to $localIp:$activePort."
                            else "No websites recorded yet. Start Proxy and send requests from this phone or a configured test device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                }
            } else {
                items(siteSummaries, key = { it.host }) { site ->
                    SiteSummaryRow(
                        site = site,
                        lastSeenText = timeFmt.format(Date(site.lastTimestampMs)),
                        onClick = {
                            search = site.host
                            proxyViewMode = "History"
                        }
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        text = when {
                            !isRunning -> "Tap Start Proxy to capture HTTP/HTTPS requests sent through this proxy."
                            selectedClientIp != null -> "Waiting for requests from ${clientLabel(selectedClientIp!!)} via $localIp:$activePort..."
                            else -> "Waiting for proxied HTTP/HTTPS requests on port $activePort..."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { tx ->
                HttpTxRow(
                    tx = tx,
                    clientDisplay = if (tx.clientIp.isNotBlank()) clientLabel(tx.clientIp) else "",
                    onClick = { selectedTx = tx }
                )
            }
        }
    }

    selectedTx?.let { tx ->
        HttpTxDetailDialog(
            tx = tx,
            clientDisplay = if (tx.clientIp.isNotBlank()) clientLabel(tx.clientIp) else "Unknown",
            onDismiss = { selectedTx = null },
            onSendToRepeater = {
                selectedTx = null
                onSendToRepeater(tx)
            }
        )
    }
}

@Composable
private fun SiteSummaryRow(
    site: SiteSummary,
    lastSeenText: String,
    onClick: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    SectionCard(contentPadding = 12.dp, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (site.hasDecrypted) c.positiveSoft else c.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (site.hasHttps) Icons.Rounded.Lock else Icons.Rounded.Language,
                        contentDescription = null,
                        tint = if (site.hasDecrypted) c.positive else c.accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = site.host,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${site.clients.size} device${if (site.clients.size == 1) "" else "s"} · Last $lastSeenText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(
                    label = "${site.hitCount} req",
                    textColor = c.accent,
                    backgroundColor = c.accentSoft
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = TrafficMonitorEngine.formatBytes(site.totalBytes),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun HttpTxRow(
    tx: HttpTransaction,
    clientDisplay: String = "",
    onClick: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val statusColor = when {
        tx.statusCode in 200..299 -> c.positive
        tx.statusCode in 300..399 -> c.accent
        tx.statusCode in 400..599 -> c.danger
        else -> c.warning
    }
    val statusBg = when {
        tx.statusCode in 200..299 -> c.positiveSoft
        tx.statusCode in 300..399 -> c.accentSoft
        tx.statusCode in 400..599 -> c.dangerSoft
        else -> c.warningSoft
    }

    SectionCard(contentPadding = 12.dp, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (tx.isTunnel) c.surfaceSubtle else c.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = tx.method,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (tx.isTunnel) c.textSecondary else c.accent
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tx.scheme.equals("https", true)) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (tx.isDecryptedHttps) c.positive else c.textMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        Text(
                            text = tx.host,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = tx.path,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (clientDisplay.isNotBlank()) {
                        Text(
                            text = "From: $clientDisplay",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.accent,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(
                    label = if (tx.statusCode > 0) tx.statusCode.toString() else "TLS",
                    textColor = statusColor,
                    backgroundColor = statusBg
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${tx.durationMs}ms · ${TrafficMonitorEngine.formatBytes(tx.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun HttpTxDetailDialog(
    tx: HttpTransaction,
    clientDisplay: String = "Unknown",
    onDismiss: () -> Unit,
    onSendToRepeater: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var viewMode by remember { mutableStateOf("Request") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(16.dp),
            color = c.card
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${tx.method} ${tx.host}",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = tx.url,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = c.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Client: $clientDisplay",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.accent,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = c.textPrimary)
                    }
                }

                tx.note?.let {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.warning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.warningSoft)
                            .padding(8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Request", "Response").forEach { tab ->
                        FilterChip(
                            selected = viewMode == tab,
                            onClick = { viewMode = tab },
                            label = { Text(tab) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.accentSoft,
                                selectedLabelColor = c.accent
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 420.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceSubtle)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    if (viewMode == "Request") {
                        Text("Headers", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        val hdrText = if (tx.requestHeaders.isEmpty()) "(none)"
                        else tx.requestHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
                        MonospaceBlock(hdrText)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Body", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        MonospaceBlock(tx.prettyRequestBody().ifBlank { "(empty)" })
                    } else {
                        Text("Status", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(2.dp))
                        MonospaceBlock(tx.statusLine.ifBlank { "—" })
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Headers", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        val hdrText = if (tx.responseHeaders.isEmpty()) "(none)"
                        else tx.responseHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
                        MonospaceBlock(hdrText)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Body (pretty JSON if valid)", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        MonospaceBlock(tx.prettyResponseBody().ifBlank { "(empty)" })
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                val curlCtx = LocalClipboardManager.current
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cmd = com.netpulse.scanner.security.DevToolkitUtils.toCurlCommand(
                                method = if (tx.method == "CONNECT") "GET" else tx.method,
                                url = tx.url,
                                headers = tx.requestHeaders,
                                body = tx.requestBody
                            )
                            curlCtx.setText(AnnotatedString(cmd))
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(0.9f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Copy cURL", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = onSendToRepeater,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Rounded.Repeat, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Repeater", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PacketsCaptureTab(onMessage: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current

    val running by PacketCaptureVpnService.running.collectAsState()
    val statusMsg by PacketCaptureVpnService.statusMessage.collectAsState()
    val packets by PacketCaptureVpnService.packets.collectAsState()
    val totalCount by PacketCaptureVpnService.totalPacketCount.collectAsState()
    val totalBytes by PacketCaptureVpnService.totalBytes.collectAsState()

    var protoFilter by remember { mutableStateOf("All") }
    var search by remember { mutableStateOf("") }
    var selectedPacket by remember { mutableStateOf<CapturedPacket?>(null) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            PacketCaptureVpnService.startCapture(context)
            onMessage("Packet capture started")
        } else {
            onMessage("VPN permission denied — capture not started")
        }
    }

    val filtered = remember(packets, protoFilter, search) {
        packets.filter { p ->
            val matchProto = protoFilter == "All" || p.protocol.label == protoFilter
            val q = search.trim()
            val matchQuery = q.isEmpty() ||
                p.srcIp.contains(q) ||
                p.dstIp.contains(q) ||
                p.summary.contains(q, true) ||
                (p.tlsSni?.contains(q, true) == true) ||
                (p.dnsQuery?.contains(q, true) == true)
            matchProto && matchQuery
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Packet Capture (VPN TUN)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = statusMsg,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            maxLines = 2
                        )
                    }
                    StatusPill(
                        label = if (running) "Recording" else "Idle",
                        textColor = if (running) c.positive else c.textMuted,
                        backgroundColor = if (running) c.positiveSoft else c.surfaceSubtle,
                        leadingDot = running
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStat("Packets", totalCount.toString(), Modifier.weight(1f))
                    MiniStat("Volume", TrafficMonitorEngine.formatBytes(totalBytes), Modifier.weight(1f))
                    MiniStat("Buffer", "${packets.size}/400", Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (running) {
                            PacketCaptureVpnService.stopCapture(context)
                            onMessage("Capture stopped — direct routing restored")
                        } else {
                            val prep = VpnService.prepare(context)
                            if (prep != null) {
                                vpnPermissionLauncher.launch(prep)
                            } else {
                                PacketCaptureVpnService.startCapture(context)
                                onMessage("Packet capture started")
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (running) c.danger else c.accent,
                        contentColor = if (running) Color.White else c.accentInk
                    ),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(if (running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (running) "Stop Capture" else "Start Capture", fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val file = PacketCaptureVpnService.activePcapFile
                            if (file == null || !file.exists() || file.length() <= 24L) {
                                onMessage("No captured packets in PCAP yet")
                            } else {
                                runCatching {
                                    shareFile(context, file, "application/vnd.tcpdump.pcap", "NetPulse PCAP Capture")
                                }.onFailure { onMessage("PCAP export failed: ${it.message}") }
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Export .pcap", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = {
                            PacketCaptureVpnService.clearBuffers()
                            onMessage("Packet buffer cleared")
                        },
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Clear", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        item {
            ScopeNoteCard(
                text = "Captures ONLY this phone's IPv4 traffic via official Android VpnService (no root). Exported .pcap files open directly in Wireshark. Tap Stop anytime to restore direct routing instantly."
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter IP, domain, SNI, summary...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = c.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("All", "DNS", "TLS", "HTTP", "TCP", "UDP").forEach { f ->
                        FilterChip(
                            selected = protoFilter == f,
                            onClick = { protoFilter = f },
                            label = { Text(f, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.accentSoft,
                                selectedLabelColor = c.accent
                            )
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        text = if (running) "Waiting for outbound/inbound IPv4 packets from other apps..."
                        else "Tap Start Capture to inspect live TCP, UDP, DNS, TLS SNI, and HTTP packets with a Wireshark Hex/ASCII dump.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { pkt ->
                PacketRow(pkt = pkt, onClick = { selectedPacket = pkt })
            }
        }
    }

    selectedPacket?.let { pkt ->
        PacketDetailDialog(pkt = pkt, onDismiss = { selectedPacket = null })
    }
}

@Composable
private fun PacketRow(pkt: CapturedPacket, onClick: () -> Unit) {
    val c = NetPulseThemeTokens.colors
    val protoColor = when (pkt.protocol) {
        PacketProtocol.DNS -> c.warning
        PacketProtocol.TLS -> c.positive
        PacketProtocol.HTTP -> c.accent
        else -> c.textSecondary
    }
    val protoBg = when (pkt.protocol) {
        PacketProtocol.DNS -> c.warningSoft
        PacketProtocol.TLS -> c.positiveSoft
        PacketProtocol.HTTP -> c.accentSoft
        else -> c.surfaceSubtle
    }

    SectionCard(contentPadding = 11.dp, onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(
                        label = pkt.direction.label,
                        textColor = if (pkt.direction == PacketDirection.OUT) c.accent else c.positive,
                        backgroundColor = if (pkt.direction == PacketDirection.OUT) c.accentSoft else c.positiveSoft
                    )
                    StatusPill(
                        label = pkt.protocol.label,
                        textColor = protoColor,
                        backgroundColor = protoBg
                    )
                    Text(
                        text = "#${pkt.id}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted
                    )
                }
                Text(
                    text = "${pkt.length} B",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted
                )
            }
            Text(
                text = "${pkt.srcIp}:${pkt.srcPort} → ${pkt.dstIp}:${pkt.dstPort}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pkt.summary,
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PacketDetailDialog(pkt: CapturedPacket, onDismiss: () -> Unit) {
    val c = NetPulseThemeTokens.colors
    val hex = remember(pkt.id) { PacketProtocolParser.hexAsciiDump(pkt.rawBytes, maxBytes = 1500) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(16.dp),
            color = c.card
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Packet #${pkt.id} · ${pkt.protocol.label} (${pkt.direction.label})",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = c.textPrimary)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KeyValueRow("Timestamp", timeFmt.format(Date(pkt.timestampMs)))
                    KeyValueRow("Source", "${pkt.srcIp}:${pkt.srcPort}")
                    KeyValueRow("Destination", "${pkt.dstIp}:${pkt.dstPort}")
                    KeyValueRow("Length", "${pkt.length} bytes")
                    if (pkt.tcpFlags.isNotBlank()) KeyValueRow("TCP Flags", pkt.tcpFlags)
                    pkt.dnsQuery?.let { KeyValueRow("DNS Query", it, tabular = false) }
                    if (pkt.dnsAnswers.isNotEmpty()) KeyValueRow("DNS Answers", pkt.dnsAnswers.joinToString(", "))
                    pkt.tlsSni?.let { KeyValueRow("TLS SNI", it, valueColor = c.positive, tabular = false) }

                    pkt.httpPreview?.let {
                        Text("HTTP Preview", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surfaceSubtle)
                                .padding(8.dp)
                        ) {
                            MonospaceBlock(it)
                        }
                    }

                    Text("Raw Bytes (Hex / ASCII Dump)", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    ) {
                        Text(
                            text = hex.ifBlank { "(no bytes recorded)" },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp
                            ),
                            color = c.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DnsLogTab() {
    val c = NetPulseThemeTokens.colors
    val logs by PacketCaptureVpnService.dnsLogs.collectAsState()
    var search by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val filtered = remember(logs, search) {
        val q = search.trim()
        if (q.isEmpty()) logs else logs.filter {
            it.domain.contains(q, true) || it.resolvedIps.any { ip -> ip.contains(q) }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            SectionCard(contentPadding = 12.dp) {
                Text("Live DNS Query Log", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Domains looked up while Packet Capture (VPN TUN) is active.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter domain or resolved IP...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = c.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        text = "No DNS queries logged yet. Start Capture in the Packets tab to record DNS lookups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(filtered) { entry ->
                SectionCard(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.domain,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (entry.resolvedIps.isNotEmpty()) "→ ${entry.resolvedIps.joinToString(", ")}"
                                else "Query sent",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (entry.resolvedIps.isNotEmpty()) c.positive else c.textMuted
                            )
                        }
                        Text(
                            text = timeFmt.format(Date(entry.timestampMs)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = c.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepeaterTab(
    method: String,
    onMethodChange: (String) -> Unit,
    url: String,
    onUrlChange: (String) -> Unit,
    headers: String,
    onHeadersChange: (String) -> Unit,
    body: String,
    onBodyChange: (String) -> Unit,
    response: HttpTransaction?,
    onResponse: (HttpTransaction?) -> Unit,
    error: String?,
    onError: (String?) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard {
                val repClip = LocalClipboardManager.current
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Request Repeater", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    OutlinedButton(
                        onClick = {
                            val clipText = repClip.getText()?.text.orEmpty()
                            val parsed = com.netpulse.scanner.security.DevToolkitUtils.parseCurlCommand(clipText)
                            if (parsed != null) {
                                onMethodChange(parsed.method)
                                onUrlChange(parsed.url)
                                onHeadersChange(parsed.headers)
                                onBodyChange(parsed.body)
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text("Paste cURL", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Edit & resend HTTP/HTTPS requests to test your own APIs.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD").forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = { onMethodChange(m) },
                            label = { Text(m, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.accentSoft,
                                selectedLabelColor = c.accent
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    label = { Text("URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = headers,
                    onValueChange = onHeadersChange,
                    label = { Text("Headers (Key: Value per line)") },
                    minLines = 3,
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = onBodyChange,
                    label = { Text("Body (JSON / Text)") },
                    minLines = 2,
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        sending = true
                        onError(null)
                        scope.launch {
                            runCatching {
                                LocalHttpProxyServer.sendRepeatedRequest(method, url, headers, body)
                            }.onSuccess {
                                onResponse(it)
                            }.onFailure {
                                onError(it.message ?: it.javaClass.simpleName)
                            }
                            sending = false
                        }
                    },
                    enabled = !sending && url.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (sending) "Sending..." else "Send Request", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        error?.let { err ->
            item {
                SectionCard {
                    Text("Request Error", style = MaterialTheme.typography.titleSmall, color = c.danger)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
            }
        }

        response?.let { resp ->
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Response", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        StatusPill(
                            label = "${resp.statusCode} · ${resp.durationMs}ms",
                            textColor = if (resp.statusCode in 200..299) c.positive else c.danger,
                            backgroundColor = if (resp.statusCode in 200..299) c.positiveSoft else c.dangerSoft
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${resp.statusLine} · ${TrafficMonitorEngine.formatBytes(resp.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Headers", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .padding(8.dp)
                    ) {
                        MonospaceBlock(resp.responseHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }.ifBlank { "(none)" })
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Body", style = MaterialTheme.typography.labelMedium, color = c.accent, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .padding(8.dp)
                    ) {
                        MonospaceBlock(resp.prettyResponseBody().ifBlank { "(empty)" })
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeNoteCard(text: String) {
    val c = NetPulseThemeTokens.colors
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
        Text(text, style = MaterialTheme.typography.labelSmall, color = c.textMuted, lineHeight = 16.sp)
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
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

@Composable
private fun MonospaceBlock(text: String) {
    val c = NetPulseThemeTokens.colors
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 15.sp
        ),
        color = c.textPrimary
    )
}

private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
    val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

private fun exportProxyHistoryJson(context: Context, transactions: List<HttpTransaction>): File {
    val arr = JSONArray()
    transactions.forEach { tx ->
        arr.put(
            JSONObject().apply {
                put("id", tx.id)
                put("clientIp", tx.clientIp)
                put("timestampMs", tx.timestampMs)
                put("method", tx.method)
                put("url", tx.url)
                put("statusCode", tx.statusCode)
                put("statusLine", tx.statusLine)
                put("durationMs", tx.durationMs)
                put("sizeBytes", tx.sizeBytes)
                put("isTunnel", tx.isTunnel)
                put("isDecryptedHttps", tx.isDecryptedHttps)
                put("requestHeaders", JSONObject(tx.requestHeaders))
                put("requestBody", tx.requestBody)
                put("responseHeaders", JSONObject(tx.responseHeaders))
                put("responseBody", tx.responseBody)
            }
        )
    }
    val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val file = File(outDir, "netpulse_proxy_$stamp.json")
    file.writeText(arr.toString(2))
    return file
}
