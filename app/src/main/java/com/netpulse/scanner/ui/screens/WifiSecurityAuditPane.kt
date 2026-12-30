package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.security.SecSeverity
import com.netpulse.scanner.security.SecurityFindingCard
import com.netpulse.scanner.security.WifiSecurityAuditor
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

@Composable
fun WifiSecurityAuditPane(
    state: NetPulseUiState,
    onRefreshWifi: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    LaunchedEffect(Unit) { onRefreshWifi() }

    val report = remember(state.networkInfo, state.nearbyWifi, state.activeNetworkProfile?.bssid) {
        WifiSecurityAuditor.audit(
            networkInfo = state.networkInfo,
            nearbyAps = state.nearbyWifi,
            savedBssid = state.activeNetworkProfile?.bssid
        )
    }

    var testPwd by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    val pwdResult = remember(testPwd) { WifiSecurityAuditor.checkPasswordStrength(testPwd) }

    val gradeColor = when (report.grade) {
        "A", "B" -> c.positive
        "C" -> c.warning
        else -> c.danger
    }
    val gradeBg = when (report.grade) {
        "A", "B" -> c.positiveSoft
        "C" -> c.warningSoft
        else -> c.dangerSoft
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Wi-Fi Security Audit", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = state.networkInfo.displayNetworkName,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(gradeBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = report.grade,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = gradeColor
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                KeyValueRow("Score", "${report.score} / 100")
                KeyValueRow("Encryption", report.encryptionLabel, tabular = false)
                KeyValueRow("WPS Flag", if (report.wpsEnabled) "Enabled (Risky)" else "Not Advertised", valueColor = if (report.wpsEnabled) c.warning else c.positive, tabular = false)
                KeyValueRow("PMF / Deauth Guard", if (report.pmfAdvertised) "Active / WPA3" else "Not Advertised", valueColor = if (report.pmfAdvertised) c.positive else c.textMuted, tabular = false)
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onRefreshWifi,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rescan Wi-Fi Beacons", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Findings List
        item {
            SectionCard {
                Text("Security Checks & Fixes", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                report.findings.forEachIndexed { idx, f ->
                    if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                    SecurityFindingRow(f)
                }
            }
        }

        // Offline Password Strength Checker
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Password, null, tint = c.accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Offline Wi-Fi Password Tester", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Check a planned Wi-Fi password locally (never saved or sent anywhere).",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = testPwd,
                    onValueChange = { testPwd = it },
                    label = { Text("Type password to test") },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        androidx.compose.material3.TextButton(onClick = { showPwd = !showPwd }) {
                            Text(if (showPwd) "Hide" else "Show", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                if (testPwd.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val barColor = when {
                        pwdResult.score >= 70 -> c.positive
                        pwdResult.score >= 40 -> c.warning
                        else -> c.danger
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(pwdResult.label, barColor, barColor.copy(alpha = 0.14f))
                        Text(
                            text = "${pwdResult.entropyBits} bits entropy",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = c.textMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (pwdResult.score / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                        color = barColor,
                        trackColor = c.surfaceSubtle
                    )
                    if (pwdResult.tips.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        pwdResult.tips.forEach { tip ->
                            Text("• $tip", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        }
                    }
                }
            }
        }

        // Honest scope note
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
                Icon(Icons.Rounded.Security, null, tint = c.textMuted, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Passive authorized self-audit using official Android beacon APIs. Does not launch Wi-Fi attacks (deauth, WPS PIN brute-force, or handshake capture).",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
internal fun SecurityFindingRow(f: SecurityFindingCard) {
    val c = NetPulseThemeTokens.colors
    val icon = when (f.severity) {
        SecSeverity.HIGH -> Icons.Rounded.ErrorOutline
        SecSeverity.WARN -> Icons.Rounded.WarningAmber
        SecSeverity.INFO -> Icons.Rounded.Info
        SecSeverity.GOOD -> Icons.Rounded.CheckCircle
    }
    val tint = when (f.severity) {
        SecSeverity.HIGH -> c.danger
        SecSeverity.WARN -> c.warning
        SecSeverity.INFO -> c.accent
        SecSeverity.GOOD -> c.positive
    }
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(f.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(f.detail, style = MaterialTheme.typography.labelSmall, color = c.textMuted, lineHeight = 16.sp)
            f.fixHint?.let { fix ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Fix: $fix",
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
