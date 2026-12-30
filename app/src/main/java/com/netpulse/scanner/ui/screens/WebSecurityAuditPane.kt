package com.netpulse.scanner.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.netpulse.scanner.security.WebSecurityAuditor
import com.netpulse.scanner.security.WebSecurityReport
import com.netpulse.scanner.ui.components.KeyValueRow
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import kotlinx.coroutines.launch

@Composable
fun WebSecurityAuditPane(onMessage: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    val scope = rememberCoroutineScope()

    var urlInput by remember { mutableStateOf("https://example.com") }
    var auditing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<WebSecurityReport?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard {
                Text("Website & API Security Audit", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Passive OWASP-aligned check: headers, cookies, CORS, SSL expiry & SPF/DMARC DNS.",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Website / API URL") },
                    placeholder = { Text("https://your-site.com") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (urlInput.isBlank()) {
                            onMessage("Enter a domain or URL")
                            return@Button
                        }
                        auditing = true
                        scope.launch {
                            report = WebSecurityAuditor.audit(urlInput)
                            auditing = false
                        }
                    },
                    enabled = !auditing && urlInput.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    if (auditing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accentInk)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Auditing...")
                    } else {
                        Icon(Icons.Rounded.Security, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Security Audit", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        report?.let { r ->
            val gradeColor = when (r.grade) {
                "A", "B" -> c.positive
                "C" -> c.warning
                else -> c.danger
            }
            val gradeBg = when (r.grade) {
                "A", "B" -> c.positiveSoft
                "C" -> c.warningSoft
                else -> c.dangerSoft
            }

            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(r.host.ifBlank { r.targetUrl }, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(
                                text = "HTTP ${r.statusCode} · ${r.responseTimeMs} ms · ${r.score}/100",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = c.textMuted
                            )
                        }
                        Box(
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(gradeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(r.grade, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = gradeColor)
                        }
                    }

                    if (r.redirectChain.size > 1) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Redirect Chain", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                        r.redirectChain.forEachIndexed { idx, u ->
                            Text(
                                text = "${idx + 1}. $u",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = c.textMuted
                            )
                        }
                    }
                }
            }

            // SSL / TLS Certificate Card
            r.tls?.let { tls ->
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = if (tls.error == null) c.positive else c.danger, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("SSL / TLS Certificate", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (tls.error != null) {
                            Text(tls.error, style = MaterialTheme.typography.bodySmall, color = c.danger)
                        } else {
                            KeyValueRow("Protocol", tls.protocol, tabular = false)
                            KeyValueRow("Cipher", tls.cipherSuite, tabular = false)
                            tls.daysUntilExpiry?.let {
                                KeyValueRow("Expiry", "$it days left", valueColor = if (it < 15) c.warning else c.positive)
                            }
                            if (tls.issuer.isNotBlank()) KeyValueRow("Issuer", tls.issuer, tabular = false)
                            if (tls.sanHosts.isNotEmpty()) KeyValueRow("SANs", tls.sanHosts.take(4).joinToString(", "), tabular = false)
                        }
                    }
                }
            }

            // Findings with copy-paste fixes
            item {
                SectionCard {
                    Text("Findings & Fix Guide", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    r.findings.forEachIndexed { idx, f ->
                        if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 8.dp))
                        SecurityFindingRow(f)
                    }
                }
            }

            // DNS Records (SPF/DMARC/MX/A/NS)
            if (r.dnsRecords.isNotEmpty()) {
                item {
                    SectionCard {
                        Text("DNS Records (DoH)", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        r.dnsRecords.forEachIndexed { idx, rec ->
                            if (idx > 0) HorizontalDivider(color = c.border, modifier = Modifier.padding(vertical = 6.dp))
                            Text(rec.type, style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.Bold)
                            rec.values.forEach { v ->
                                Text(
                                    text = v,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
