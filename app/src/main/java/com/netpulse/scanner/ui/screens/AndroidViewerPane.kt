package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.network.AdbTcpClient
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch

/**
 * Read-Only Wireless Android Phone / TV Dev Viewer.
 * Lets developers without a PC connect to their own Android phone or TV over ADB TCP
 * (default 5555 or custom connect port), watch its live H.264 screen, and list installed apps.
 */
@Composable
fun AndroidViewerPane(
    state: NetPulseUiState,
    onOpenLiveScreen: (hostIp: String, port: Int, label: String) -> Unit,
    onMessage: (String) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()

    var hostIp by remember(state.networkInfo.gatewayIp) {
        mutableStateOf(
            state.devices.firstOrNull { !it.isGateway && !it.isThisDevice }?.ip ?: ""
        )
    }
    var portText by remember { mutableStateOf("5555") }
    var adbStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deviceInfo by remember { mutableStateOf<String?>(null) }
    var packages by remember { mutableStateOf<List<String>>(emptyList()) }
    var pkgFilter by remember { mutableStateOf("") }

    val parsedPort = (portText.toIntOrNull() ?: 5555).coerceIn(1, 65535)
    val filteredPkgs = remember(packages, pkgFilter) {
        val q = pkgFilter.trim()
        if (q.isEmpty()) packages else packages.filter { it.contains(q, true) }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PhoneAndroid, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Wireless Android Screen & Apps", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "For app devs without a PC: view your own test Android phone or TV screen (read-only H.264) & list installed apps over ADB TCP.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hostIp,
                        onValueChange = { hostIp = it.trim() },
                        label = { Text("Device IP") },
                        placeholder = { Text("192.168.1.24") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.width(96.dp)
                    )
                }

                val quickDevices = state.devices.filter { it.isOnline && !it.isGateway && !it.isThisDevice }.take(6)
                if (quickDevices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickDevices.forEach { d ->
                            FilterChip(
                                selected = hostIp == d.ip,
                                onClick = { hostIp = d.ip },
                                label = { Text(d.displayName.take(14), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (hostIp.isBlank()) {
                            onMessage("Enter the target Android device IP")
                            return@Button
                        }
                        val label = state.devices.firstOrNull { it.ip == hostIp }?.displayName ?: hostIp
                        onOpenLiveScreen(hostIp, parsedPort, label)
                    },
                    enabled = hostIp.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.Cast, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Live Screen (H.264)", fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (hostIp.isBlank()) return@OutlinedButton
                            busy = true
                            scope.launch {
                                adbStatus = AdbTcpClient.checkAdbPort(hostIp, parsedPort)
                                busy = false
                            }
                        },
                        enabled = !busy && hostIp.isNotBlank(),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Check Port", style = MaterialTheme.typography.labelSmall) }

                    OutlinedButton(
                        onClick = {
                            if (hostIp.isBlank()) return@OutlinedButton
                            busy = true
                            scope.launch {
                                val res = AdbTcpClient.runShellCommand(hostIp, "pm list packages -3", parsedPort)
                                when (res) {
                                    is AdbTcpClient.AdbResult.Success -> {
                                        packages = res.output.lineSequence()
                                            .map { it.removePrefix("package:").trim() }
                                            .filter { it.isNotBlank() }
                                            .sorted()
                                            .toList()
                                        adbStatus = "Loaded ${packages.size} user-installed apps"
                                    }
                                    is AdbTcpClient.AdbResult.AuthRequired -> {
                                        adbStatus = "Port $parsedPort requires RSA pairing approval on that device first."
                                    }
                                    is AdbTcpClient.AdbResult.Error -> {
                                        adbStatus = "Error: ${res.message}"
                                    }
                                }
                                val info = AdbTcpClient.runShellCommand(
                                    hostIp,
                                    "echo Model: $(getprop ro.product.model); echo Android: $(getprop ro.build.version.release) / API $(getprop ro.build.version.sdk); wm size",
                                    parsedPort
                                )
                                if (info is AdbTcpClient.AdbResult.Success) deviceInfo = info.output.trim()
                                busy = false
                            }
                        },
                        enabled = !busy && hostIp.isNotBlank(),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Apps, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("List Apps", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                adbStatus?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (it.startsWith("Error") || it.contains("requires RSA")) c.warning else c.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .padding(8.dp)
                    )
                }

                deviceInfo?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = c.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceSubtle)
                            .padding(8.dp)
                    )
                }
            }
        }

        // Honest Android 11+ Wireless Debugging PIN Pairing Note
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
                    text = "Android 11+ Note: Wireless Debugging's 6-digit PIN pairing uses SPAKE2+TLS mutual authentication, which is not yet built into this lightweight client. Enter the device IP & Connect Port above when ADB TCP (e.g. `adb tcpip 5555` or an open TV ADB port) is active. Strictly read-only — no remote taps or settings changes.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    lineHeight = 16.sp
                )
            }
        }

        if (packages.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = pkgFilter,
                    onValueChange = { pkgFilter = it },
                    placeholder = { Text("Filter installed packages...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = c.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(filteredPkgs) { pkg ->
                SectionCard(contentPadding = 10.dp) {
                    Text(
                        text = pkg,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = c.textPrimary
                    )
                }
            }
        }
    }
}
