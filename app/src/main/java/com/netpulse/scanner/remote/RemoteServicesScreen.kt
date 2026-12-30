package com.netpulse.scanner.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.netpulse.scanner.BuildConfig
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.network.TrafficMonitorEngine
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch
import java.io.File

enum class RemoteServiceTab(val label: String, val port: Int, val icon: ImageVector) {
    SMB("SMB 445", 445, Icons.Rounded.Folder),
    MYSQL("MySQL 3306", 3306, Icons.Rounded.Storage),
    RDP("RDP 3389", 3389, Icons.Rounded.Computer),
    NETBIOS("NetBIOS 139", 139, Icons.Rounded.Dns),
    MSRPC("MS-RPC 135", 135, Icons.Rounded.Radar),
    SSH("SSH 22", 22, Icons.Rounded.Terminal)
}

@Composable
fun RemoteServicesScreen(
    device: NetworkDevice,
    initialTab: RemoteServiceTab = RemoteServiceTab.SMB,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var activeTab by remember(device.id, initialTab) { mutableStateOf(initialTab) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.card)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Services · ${device.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.ip} · Authorized LAN client connections",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted
                )
            }
        }
        HorizontalDivider(color = c.border)

        // Service Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RemoteServiceTab.entries.forEach { tab ->
                val selected = activeTab == tab
                val isOpen = device.openPorts.any { it.port == tab.port }
                FilterChip(
                    selected = selected,
                    onClick = { activeTab = tab },
                    leadingIcon = {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (selected) c.accent else if (isOpen) c.positive else c.textMuted
                        )
                    },
                    label = {
                        Text(
                            text = if (isOpen) "${tab.label} ●" else tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected || isOpen) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.accentSoft,
                        selectedLabelColor = c.accent,
                        containerColor = c.card,
                        labelColor = c.textSecondary
                    )
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            when (activeTab) {
                RemoteServiceTab.SMB -> SmbBrowserPane(host = device.ip, onMessage = onMessage)
                RemoteServiceTab.MYSQL -> MySqlPane(host = device.ip)
                RemoteServiceTab.RDP -> RdpPane(host = device.ip, onMessage = onMessage)
                RemoteServiceTab.NETBIOS -> NetBiosPane(host = device.ip)
                RemoteServiceTab.MSRPC -> MsRpcPane(host = device.ip)
                RemoteServiceTab.SSH -> SshPane(host = device.ip)
            }
        }
    }
}

@Composable
private fun SmbBrowserPane(host: String, onMessage: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf("") }
    var guestMode by remember { mutableStateOf(true) }
    var shareName by remember { mutableStateOf("Users") }
    var currentPath by remember { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var foundShares by remember { mutableStateOf<List<SmbShareProbe>>(emptyList()) }
    var entries by remember { mutableStateOf<List<SmbEntry>>(emptyList()) }
    var previewTitle by remember { mutableStateOf<String?>(null) }
    var previewContent by remember { mutableStateOf<String?>(null) }
    var previewPath by remember { mutableStateOf<String?>(null) }

    fun loadDir(targetShare: String, path: String) {
        busy = true
        errorMsg = null
        scope.launch {
            SmbClientEngine.listDirectory(
                host = host,
                shareName = targetShare,
                path = path,
                username = username,
                password = password,
                domain = domain,
                guest = guestMode
            ).onSuccess {
                shareName = targetShare
                currentPath = path
                entries = it
            }.onFailure {
                errorMsg = it.message ?: it.javaClass.simpleName
            }
            busy = false
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard {
                Text("SMB2/SMB3 File Browser (Port 445)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Guest / Anonymous Login", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Switch(
                        checked = guestMode,
                        onCheckedChange = { guestMode = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = c.card, checkedTrackColor = c.accent)
                    )
                }
                if (!guestMode) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = domain,
                            onValueChange = { domain = it },
                            label = { Text("Domain") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                            modifier = Modifier.width(105.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                OutlinedTextField(
                    value = shareName,
                    onValueChange = { shareName = it },
                    label = { Text("Share Name (e.g. Users, Public, D$)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { loadDir(shareName, "") },
                        enabled = !busy && shareName.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = c.accentInk)
                        else Text("Open Share", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            busy = true
                            errorMsg = null
                            scope.launch {
                                SmbClientEngine.probeShares(host, 445, username, password, domain, guestMode)
                                    .onSuccess {
                                        foundShares = it
                                        if (it.isEmpty()) errorMsg = "No common shares responded (try entering exact share name or credentials)."
                                    }
                                    .onFailure { errorMsg = it.message ?: it.javaClass.simpleName }
                                busy = false
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Find Shares", style = MaterialTheme.typography.labelMedium) }
                }

                if (foundShares.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        foundShares.forEach { sh ->
                            FilterChip(
                                selected = shareName.equals(sh.shareName, true),
                                onClick = { if (sh.accessible) loadDir(sh.shareName, "") },
                                label = { Text("${sh.shareName} (${if (sh.accessible) "OK" else "Denied"})", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                errorMsg?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger)
                }
            }
        }

        if (entries.isNotEmpty() || currentPath.isNotBlank()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "\\\\$host\\$shareName${if (currentPath.isNotBlank()) "\\$currentPath" else ""}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = c.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (currentPath.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val parent = currentPath.substringBeforeLast('\\', "")
                                loadDir(shareName, if (parent == currentPath) "" else parent)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) { Text("Up", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }

            items(entries, key = { it.path }) { entry ->
                SectionCard(
                    contentPadding = 11.dp,
                    onClick = {
                        if (entry.isDirectory) {
                            loadDir(shareName, entry.path)
                        } else {
                            busy = true
                            scope.launch {
                                SmbClientEngine.readFilePreview(
                                    host, 445, shareName, entry.path, username, password, domain, guestMode
                                ).onSuccess { text ->
                                    previewTitle = entry.name
                                    previewPath = entry.path
                                    previewContent = text
                                }.onFailure { onMessage("Preview failed: ${it.message}") }
                                busy = false
                            }
                        }
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                            contentDescription = null,
                            tint = if (entry.isDirectory) c.warning else c.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (entry.isDirectory) "Folder" else TrafficMonitorEngine.formatBytes(entry.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                }
            }
        }
    }

    if (previewTitle != null && previewContent != null) {
        Dialog(onDismissRequest = { previewTitle = null; previewContent = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(modifier = Modifier.fillMaxWidth(0.95f).heightIn(max = 640.dp), shape = RoundedCornerShape(16.dp), color = c.card) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(previewTitle!!, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { previewTitle = null; previewContent = null }) { Icon(Icons.Rounded.Close, null, tint = c.textPrimary) }
                    }
                    Box(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 140.dp, max = 420.dp)
                            .clip(RoundedCornerShape(10.dp)).background(c.surfaceSubtle).verticalScroll(rememberScrollState()).padding(10.dp)
                    ) {
                        Text(previewContent!!, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val fp = previewPath ?: return@Button
                            val fn = previewTitle ?: return@Button
                            scope.launch {
                                SmbClientEngine.downloadFile(context, host, 445, shareName, fp, fn, username, password, domain, guestMode)
                                    .onSuccess { file -> shareRemoteFile(context, file, fn) }
                                    .onFailure { onMessage("Download failed: ${it.message}") }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download & Open / Share")
                    }
                }
            }
        }
    }
}

@Composable
private fun MySqlPane(host: String) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()

    var portText by remember { mutableStateOf("3306") }
    var username by remember { mutableStateOf("root") }
    var password by remember { mutableStateOf("") }
    var database by remember { mutableStateOf("") }
    var sql by remember { mutableStateOf("SHOW DATABASES;") }
    var banner by remember { mutableStateOf<MySqlBanner?>(null) }
    var result by remember { mutableStateOf<MySqlQueryResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    val port = (portText.toIntOrNull() ?: 3306).coerceIn(1, 65535)

    fun runSql(q: String) {
        sql = q
        busy = true
        err = null
        scope.launch {
            val res = MySqlClient.executeQuery(host, port, username, password, database, q)
            result = res
            err = res.error
            busy = false
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard {
                Text("MySQL / MariaDB Client (Port 3306)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username, onValueChange = { username = it }, label = { Text("User") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portText, onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("Port") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(92.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, label = { Text("Password (optional)") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = database, onValueChange = { database = it }, label = { Text("DB (opt)") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(110.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = sql, onValueChange = { sql = it }, label = { Text("SQL Query") }, minLines = 2, maxLines = 4,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SHOW DATABASES;", "SHOW TABLES;", "SELECT VERSION();", "SHOW STATUS;").forEach { q ->
                        FilterChip(selected = false, onClick = { runSql(q) }, label = { Text(q.removeSuffix(";"), style = MaterialTheme.typography.labelSmall) })
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { runSql(sql) }, enabled = !busy && sql.isNotBlank(),
                        shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (busy) "Running..." else "Run Query", fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = {
                            busy = true; err = null
                            scope.launch {
                                MySqlClient.probeBanner(host, port)
                                    .onSuccess { banner = it }
                                    .onFailure { err = it.message ?: it.javaClass.simpleName }
                                busy = false
                            }
                        },
                        enabled = !busy, shape = RoundedCornerShape(10.dp)
                    ) { Text("Banner") }
                }
                banner?.let { b ->
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow("Server Version", b.serverVersion, tabular = false)
                    KeyValueRow("Auth Plugin", b.authPlugin, tabular = false)
                    KeyValueRow("TLS Flag", if (b.supportsSsl) "Supported" else "Not advertised", tabular = false)
                }
                err?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger)
                }
            }
        }

        result?.takeIf { it.error == null }?.let { r ->
            item {
                SectionCard {
                    if (r.okMessage != null) {
                        Text(r.okMessage, style = MaterialTheme.typography.bodySmall, color = c.positive)
                    } else {
                        Text("Results (${r.rows.size} rows)", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            if (r.columns.isNotEmpty()) {
                                Text(
                                    text = r.columns.joinToString("  |  "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                    color = c.accent
                                )
                                HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            r.rows.forEach { row ->
                                Text(
                                    text = row.joinToString("  |  "),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = c.textPrimary,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RdpPane(host: String, onMessage: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var portText by remember { mutableStateOf("3389") }
    var username by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<RdpReport?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val port = (portText.toIntOrNull() ?: 3389).coerceIn(1, 65535)

    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard {
                Text("Windows RDP Inspector & Launcher (3389)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username, onValueChange = { username = it }, label = { Text("Username (optional)") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portText, onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("Port") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(92.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true; err = null
                        scope.launch {
                            RdpInspector.probe(host, port)
                                .onSuccess { report = it }
                                .onFailure { err = it.message ?: it.javaClass.simpleName }
                            busy = false
                        }
                    },
                    enabled = !busy, shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Inspecting RDP..." else "Inspect RDP / NLA / Cert", fontWeight = FontWeight.SemiBold) }

                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val file = RdpInspector.generateRdpConfigFile(context, host, port, username)
                                val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/x-rdp")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Open RDP Session"))
                            }.onFailure {
                                val share = runCatching {
                                    val file = RdpInspector.generateRdpConfigFile(context, host, port, username)
                                    shareRemoteFile(context, file, file.name)
                                }
                                if (share.isFailure) onMessage("Export failed: ${it.message}")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Open .rdp File", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val uri = Uri.parse("rdp://full%20address=s:$host:$port")
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }.onFailure { onMessage("No RDP viewer app installed for rdp:// links (use Open .rdp File or Windows App)") }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Launch rdp://", style = MaterialTheme.typography.labelSmall) }
                }

                err?.let { Spacer(modifier = Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger) }
            }
        }

        report?.let { r ->
            item {
                SectionCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Negotiation Result", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        StatusPill(
                            label = if (r.nlaRequired) "NLA ON" else "Check NLA",
                            textColor = if (r.nlaRequired) c.positive else c.warning,
                            backgroundColor = if (r.nlaRequired) c.positiveSoft else c.warningSoft
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    KeyValueRow("Protocol", r.negotiatedProtocol, tabular = false)
                    r.tlsProtocol?.let { KeyValueRow("TLS Version", it, tabular = false) }
                    r.tlsCipher?.let { KeyValueRow("Cipher", it, tabular = false) }
                    r.certSubject?.let { KeyValueRow("Cert Subject", it, tabular = false) }
                    r.certDaysLeft?.let { KeyValueRow("Cert Expiry", "$it days left") }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(r.detail, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.surfaceSubtle).border(1.dp, c.border, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Rounded.Info, null, tint = c.textMuted, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Full live RDP desktop video/mouse rendering requires native FreeRDP C/NDK binaries (unavailable on Maven Central). NetPulse checks the real X.224/NLA/TLS protocol & certificate in-app and generates a 1-tap .rdp file for instant launch in Microsoft Remote Desktop / Windows App / aFreeRDP.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun NetBiosPane(host: String) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<NetBiosReport?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard {
                Text("NetBIOS Name Table (UDP 137 / Port 139)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Reads PC name, workgroup, active Windows services & adapter MAC (same as nbtstat -A).", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true; err = null
                        scope.launch {
                            NetBiosInspector.query(host)
                                .onSuccess { report = it }
                                .onFailure { err = it.message ?: it.javaClass.simpleName }
                            busy = false
                        }
                    },
                    enabled = !busy, shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Querying..." else "Query NetBIOS Table", fontWeight = FontWeight.SemiBold) }
                err?.let { Spacer(modifier = Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger) }
            }
        }
        report?.let { r ->
            item {
                SectionCard {
                    r.macAddress?.let { KeyValueRow("Adapter MAC", it) }
                    Spacer(modifier = Modifier.height(6.dp))
                    r.names.forEachIndexed { idx, n ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 5.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${n.name} <${n.suffixHex}>", style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold), color = c.textPrimary)
                                Text(n.typeLabel, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                            StatusPill(if (n.isGroup) "GROUP" else "UNIQUE", c.accent, c.accentSoft)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MsRpcPane(host: String) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<MsRpcReport?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard {
                Text("MS-RPC Endpoint Mapper (Port 135)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Read-only DCE/RPC Bind probe to inspect RPC protocol version & endpoint mapper response.", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        busy = true; err = null
                        scope.launch {
                            MsRpcInspector.probe(host, 135)
                                .onSuccess { report = it }
                                .onFailure { err = it.message ?: it.javaClass.simpleName }
                            busy = false
                        }
                    },
                    enabled = !busy, shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Probing..." else "Probe MS-RPC (135)", fontWeight = FontWeight.SemiBold) }
                err?.let { Spacer(modifier = Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.labelSmall, color = c.danger) }
            }
        }
        report?.let { r ->
            item {
                SectionCard {
                    KeyValueRow("RPC Version", r.rpcVersion, tabular = false)
                    KeyValueRow("Bind Ack", if (r.bindAccepted) "Accepted" else "Rejected", valueColor = if (r.bindAccepted) c.positive else c.warning, tabular = false)
                    r.secondaryEndpoint?.let { KeyValueRow("Endpoint", it, tabular = false) }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(r.detail, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
            }
        }
    }
}

@Composable
private fun SshPane(host: String) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()
    var portText by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cmd by remember { mutableStateOf("uname -a") }
    var output by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val port = (portText.toIntOrNull() ?: 22).coerceIn(1, 65535)

    fun run(command: String) {
        cmd = command
        busy = true
        scope.launch {
            output = SshClientEngine.runCommand(host, port, username, password, command)
                .getOrElse { "Error: ${it.message ?: it.javaClass.simpleName}" }
            busy = false
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard {
                Text("SSH Command Client (Port 22)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portText, onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) }, label = { Text("Port") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(86.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = cmd, onValueChange = { cmd = it }, label = { Text("Command") }, singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(10.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("whoami", "uname -a", "ip addr", "ls -la").forEach { quick ->
                        FilterChip(selected = false, onClick = { run(quick) }, label = { Text(quick, style = MaterialTheme.typography.labelSmall) })
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { run(cmd) }, enabled = !busy && username.isNotBlank() && cmd.isNotBlank(),
                    shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Executing..." else "Run SSH Command", fontWeight = FontWeight.SemiBold) }
            }
        }
        output?.let { text ->
            item {
                SectionCard {
                    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.surfaceSubtle).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), color = c.textPrimary)
                    }
                }
            }
        }
    }
}

private fun shareRemoteFile(context: Context, file: File, fileName: String) {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, fileName))
}
