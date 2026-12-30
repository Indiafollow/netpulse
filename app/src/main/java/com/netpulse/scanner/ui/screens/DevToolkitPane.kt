package com.netpulse.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.scanner.security.DevToolkitUtils
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens

private enum class DevSubTab(val label: String) {
    JWT("JWT"),
    JSON("JSON"),
    ENCODE("Encode / Hash"),
    DEEPLINK("Deep Link")
}

@Composable
fun DevToolkitPane(onMessage: (String) -> Unit) {
    val c = NetPulseThemeTokens.colors
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var subTab by remember { mutableStateOf(DevSubTab.JWT) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DevSubTab.entries.forEach { t ->
                    FilterChip(
                        selected = subTab == t,
                        onClick = { subTab = t },
                        label = { Text(t.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.accentSoft,
                            selectedLabelColor = c.accent
                        )
                    )
                }
            }
        }

        when (subTab) {
            DevSubTab.JWT -> item {
                var jwtInput by remember { mutableStateOf("") }
                val decoded = remember(jwtInput) {
                    if (jwtInput.isBlank()) null else DevToolkitUtils.decodeJwt(jwtInput)
                }
                SectionCard {
                    Row {
                        Icon(Icons.Rounded.Key, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Offline JWT Decoder", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Inspect header, payload, expiry & alg:none risks (100% local).", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = jwtInput,
                        onValueChange = { jwtInput = it },
                        label = { Text("Paste JWT token") },
                        minLines = 3,
                        maxLines = 6,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    decoded?.let { res ->
                        Spacer(modifier = Modifier.height(8.dp))
                        if (res.error != null) {
                            Text(res.error, style = MaterialTheme.typography.bodySmall, color = c.danger)
                        } else {
                            res.warnings.forEach { w ->
                                Text(
                                    text = "• $w",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (w.contains("HIGH") || w.contains("EXPIRED")) c.danger else c.warning,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (w.contains("HIGH") || w.contains("EXPIRED")) c.dangerSoft else c.warningSoft)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Header", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                            MonoResultBox(res.headerPretty)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Payload", style = MaterialTheme.typography.labelSmall, color = c.accent, fontWeight = FontWeight.SemiBold)
                            MonoResultBox(res.payloadPretty)
                        }
                    }
                }
            }

            DevSubTab.JSON -> item {
                var jsonIn by remember { mutableStateOf("{\"app\":\"NetPulse\",\"ok\":true}") }
                var jsonOut by remember { mutableStateOf("") }
                var jsonErr by remember { mutableStateOf<String?>(null) }

                SectionCard {
                    Row {
                        Icon(Icons.Rounded.Code, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("JSON Formatter & Validator", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = jsonIn,
                        onValueChange = { jsonIn = it },
                        label = { Text("Raw JSON") },
                        minLines = 4,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                DevToolkitUtils.formatJson(jsonIn, 2)
                                    .onSuccess { jsonOut = it; jsonErr = null }
                                    .onFailure { jsonErr = it.message }
                            },
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                            modifier = Modifier.weight(1f)
                        ) { Text("Pretty Print") }
                        OutlinedButton(
                            onClick = {
                                DevToolkitUtils.formatJson(jsonIn, 0)
                                    .onSuccess { jsonOut = it; jsonErr = null }
                                    .onFailure { jsonErr = it.message }
                            },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Minify") }
                    }
                    jsonErr?.let {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Invalid JSON: $it", style = MaterialTheme.typography.bodySmall, color = c.danger)
                    }
                    if (jsonOut.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        MonoResultBox(jsonOut)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(jsonOut)); onMessage("Copied JSON") },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Output")
                        }
                    }
                }
            }

            DevSubTab.ENCODE -> item {
                var input by remember { mutableStateOf("") }
                var output by remember { mutableStateOf("") }
                SectionCard {
                    Row {
                        Icon(Icons.Rounded.Transform, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Base64 / URL / Hash", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Input text") },
                        minLines = 3,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "B64 Enc" to { output = DevToolkitUtils.base64Encode(input) },
                            "B64 Dec" to { output = DevToolkitUtils.base64Decode(input).getOrElse { "Error: ${it.message}" } },
                            "URL Enc" to { output = DevToolkitUtils.urlEncode(input) },
                            "URL Dec" to { output = DevToolkitUtils.urlDecode(input).getOrElse { "Error: ${it.message}" } },
                            "SHA-256" to { output = DevToolkitUtils.hashHex(input, "SHA-256") },
                            "SHA-1" to { output = DevToolkitUtils.hashHex(input, "SHA-1") },
                            "MD5" to { output = DevToolkitUtils.hashHex(input, "MD5") }
                        ).forEach { (label, act) ->
                            FilterChip(selected = false, onClick = act, label = { Text(label, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    if (output.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        MonoResultBox(output)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(output)); onMessage("Copied output") },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Output")
                        }
                    }
                }
            }

            DevSubTab.DEEPLINK -> item {
                var uriStr by remember { mutableStateOf("https://example.com") }
                SectionCard {
                    Row {
                        Icon(Icons.Rounded.Link, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Android Deep Link Tester", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Test custom URI schemes (myapp://path) or App Links on this phone.", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = uriStr,
                        onValueChange = { uriStr = it },
                        label = { Text("URI / App Link") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr.trim()))
                                context.startActivity(intent)
                            }.onFailure {
                                onMessage("No app found to handle URI: ${it.message}")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Fire Deep Link Intent", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonoResultBox(text: String) {
    val c = NetPulseThemeTokens.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.surfaceSubtle)
            .horizontalScroll(rememberScrollState())
            .padding(8.dp)
    ) {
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
}
