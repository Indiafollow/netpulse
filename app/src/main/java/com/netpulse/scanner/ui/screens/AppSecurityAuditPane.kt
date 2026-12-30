package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.netpulse.scanner.security.AppAuditEntry
import com.netpulse.scanner.security.AppSecurityAuditor
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch

@Composable
fun AppSecurityAuditPane() {
    val c = NetPulseThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppAuditEntry>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("All") }
    var search by remember { mutableStateOf("") }
    var expandedPkg by remember { mutableStateOf<String?>(null) }

    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch {
            apps = AppSecurityAuditor.scanInstalledUserApps(context)
            scanning = false
        }
    }

    LaunchedEffect(Unit) { scan() }

    val filtered = remember(apps, filter, search) {
        val q = search.trim()
        apps.filter { a ->
            val matchFilter = when (filter) {
                "High" -> a.riskLevel == "HIGH"
                "Debuggable" -> a.isDebuggable
                "Cleartext" -> a.usesCleartext
                "Sideloaded" -> a.isSideloaded
                else -> true
            }
            val matchQ = q.isEmpty() || a.appName.contains(q, true) || a.packageName.contains(q, true)
            matchFilter && matchQ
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
                        Text("Android App Security Audit", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = "Checks debuggable, backup, cleartext, SDK, permissions & sideloading.",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                    if (scanning) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search app or package...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = c.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("All", "High", "Debuggable", "Cleartext", "Sideloaded").forEach { f ->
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
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = { scan() },
                    enabled = !scanning,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Icon(Icons.Rounded.Android, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rescan Apps (${apps.size})", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        items(filtered, key = { it.packageName }) { app ->
            val isExpanded = expandedPkg == app.packageName
            val riskColor = when (app.riskLevel) {
                "HIGH" -> c.danger
                "MEDIUM" -> c.warning
                else -> c.positive
            }
            val riskBg = when (app.riskLevel) {
                "HIGH" -> c.dangerSoft
                "MEDIUM" -> c.warningSoft
                else -> c.positiveSoft
            }
            SectionCard(
                contentPadding = 12.dp,
                onClick = { expandedPkg = if (isExpanded) null else app.packageName }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.appName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(app.packageName, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill("${app.riskLevel} · ${app.riskScore}", riskColor, riskBg)
                }

                if (isExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = c.border)
                    Spacer(modifier = Modifier.height(6.dp))
                    KeyValueRow("Version / Target SDK", "${app.versionName} · API ${app.targetSdk}")
                    KeyValueRow("Source", app.installer ?: "Unknown / Sideloaded", tabular = false)
                    KeyValueRow("Cert SHA-256", app.certSha256, tabular = false)
                    KeyValueRow("Debuggable", if (app.isDebuggable) "YES (Fix!)" else "No", valueColor = if (app.isDebuggable) c.danger else c.positive, tabular = false)
                    KeyValueRow("Cleartext HTTP", if (app.usesCleartext) "Allowed" else "Blocked", valueColor = if (app.usesCleartext) c.warning else c.positive, tabular = false)
                    KeyValueRow("Allow Backup", if (app.allowBackup) "Yes" else "No", tabular = false)
                    if (app.riskyPermissions.isNotEmpty()) {
                        KeyValueRow("Sensitive Perms", app.riskyPermissions.joinToString(", "), tabular = false)
                    }
                    if (app.warnings.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        app.warnings.forEach { w ->
                            Text(
                                text = "• $w",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.warning,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.warningSoft)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
