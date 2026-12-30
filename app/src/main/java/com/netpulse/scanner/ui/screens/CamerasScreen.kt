package com.netpulse.scanner.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netpulse.scanner.NetPulseUiState
import com.netpulse.scanner.data.CameraDecoderMode
import com.netpulse.scanner.data.CameraPreset
import com.netpulse.scanner.data.CameraStreamProtocol
import com.netpulse.scanner.data.IpCamera
import com.netpulse.scanner.data.RtspTransport
import com.netpulse.scanner.network.CameraDiscoveryEngine
import com.netpulse.scanner.ui.components.ActiveScanIndicator
import com.netpulse.scanner.ui.components.LiveCameraSurface
import com.netpulse.scanner.ui.components.LiveStreamStats
import com.netpulse.scanner.ui.components.SectionCard
import com.netpulse.scanner.ui.components.StatusPill
import com.netpulse.scanner.ui.theme.NetPulseThemeTokens
import java.util.UUID

@Composable
fun CamerasScreen(
    state: NetPulseUiState,
    onScanCameras: () -> Unit,
    onSaveCamera: (IpCamera) -> Unit,
    onTestCamera: (IpCamera) -> Unit,
    onOpenPlayer: (IpCamera) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var quadWall by remember { mutableStateOf(false) }
    var liveWallActive by remember { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf("All") }
    var editingCamera by remember { mutableStateOf<IpCamera?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val groups = remember(state.cameras) {
        listOf("All") + state.cameras.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val filtered = remember(state.cameras, selectedGroup) {
        if (selectedGroup == "All") state.cameras else state.cameras.filter { it.group == selectedGroup }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Cameras", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Text(
                    text = "${state.cameras.size} saved · 2×2 Wall · Swipe left/right in player",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.textMuted
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { quadWall = !quadWall }) {
                    Icon(
                        imageVector = if (quadWall) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                        contentDescription = "Toggle grid layout",
                        tint = c.textSecondary
                    )
                }
                IconButton(onClick = {
                    editingCamera = null
                    showAddDialog = true
                }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add camera", tint = c.accent)
                }
            }
        }

        // Action Bar (Scan + Live Wall toggle)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onScanCameras,
                enabled = !state.cameraScanRunning,
                modifier = Modifier.weight(1f).height(42.dp),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                if (state.cameraScanRunning) {
                    ActiveScanIndicator(size = 15.dp, color = c.accentInk)
                    Spacer(modifier = Modifier.width(7.dp))
                    Text("Scanning...", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan CCTV", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }

            if (filtered.isNotEmpty()) {
                OutlinedButton(
                    onClick = { liveWallActive = !liveWallActive },
                    modifier = Modifier.height(42.dp),
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, if (liveWallActive) c.positive else c.border)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (liveWallActive) c.positive else c.textMuted)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (liveWallActive) "Live Wall ON" else "Play All",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (liveWallActive) c.positive else c.textPrimary
                    )
                }
            }
        }

        if (state.cameraScanRunning && state.cameraScanStatus.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.cameraScanStatus,
                style = MaterialTheme.typography.labelSmall,
                color = c.accent
            )
        }

        // Room/Group Filter Chips
        if (groups.size > 1) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groups.forEach { g ->
                    val selected = selectedGroup == g
                    FilterChip(
                        selected = selected,
                        onClick = { selectedGroup = g },
                        label = { Text(g, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.accentSoft,
                            selectedLabelColor = c.accent
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SectionCard(contentPadding = 20.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Videocam, null, tint = c.accent, modifier = Modifier.size(28.dp))
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("No CCTV / IP cameras added yet", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap Scan CCTV to auto-find ONVIF, RTSP, Hikvision, Dahua / CP Plus, Tapo, EZVIZ, ESP32-CAM & Android IP Webcam streams on your Wi-Fi — or tap + to add any authorized camera URL.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onScanCameras,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
                            ) {
                                Text("Scan Wi-Fi")
                            }
                            OutlinedButton(
                                onClick = {
                                    editingCamera = null
                                    showAddDialog = true
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Camera")
                            }
                        }
                    }
                }
            }
        } else if (quadWall) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered.chunked(2)) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { cam ->
                            CameraTileCard(
                                camera = cam,
                                livePreview = liveWallActive,
                                compact = true,
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenPlayer(cam) },
                                onEdit = {
                                    editingCamera = cam
                                    showAddDialog = true
                                }
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { cam ->
                    CameraTileCard(
                        camera = cam,
                        livePreview = liveWallActive,
                        compact = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenPlayer(cam) },
                        onEdit = {
                            editingCamera = cam
                            showAddDialog = true
                        }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddEditCameraDialog(
            initial = editingCamera,
            defaultIp = state.networkInfo.localIp.takeIf { it.contains(".") }?.substringBeforeLast(".")?.plus(".") ?: "192.168.1.",
            onDismiss = { showAddDialog = false },
            onTest = onTestCamera,
            onSave = { cam ->
                onSaveCamera(cam)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun CameraTileCard(
    camera: IpCamera,
    livePreview: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var stats by remember(camera.id) { mutableStateOf(LiveStreamStats(status = if (livePreview) "Connecting..." else "Tap to play")) }
    val reconnectKey by remember { mutableIntStateOf(0) }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.border)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color(0xFF0A0D12)),
                contentAlignment = Alignment.Center
            ) {
                if (livePreview) {
                    LiveCameraSurface(
                        camera = camera,
                        useSubStream = compact || !camera.subStreamUrl.isNullOrBlank(),
                        audioEnabled = false, // muted inside multi-view grid
                        volume = 0f,
                        decoderMode = CameraDecoderMode.LOW_LATENCY,
                        rtspTransport = camera.rtspTransport,
                        enableZoom = false,
                        reconnectKey = reconnectKey,
                        onStats = { stats = it },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(if (compact) 34.dp else 44.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(if (compact) 22.dp else 26.dp))
                        }
                        if (!compact) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = camera.protocol.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }
                }

                // Top-left live status badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        stats.isPlaying -> Color(0xFF22C55E)
                                        livePreview -> Color(0xFFF59E0B)
                                        camera.isOnline -> Color(0xFF60A5FA)
                                        else -> Color(0xFFEF4444)
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (livePreview) stats.status else if (camera.isOnline) "READY" else "OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }

                // Top-right audio indicator
                if (!compact) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = if (camera.hasAudio) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 7.dp else 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (compact) camera.ip else "${camera.ip}:${camera.port} · ${camera.group}${stats.resolution?.let { " · $it" } ?: ""}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(camera.preset.label.take(10), c.accent, c.accentSoft)
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = c.textMuted, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddEditCameraDialog(
    initial: IpCamera?,
    defaultIp: String,
    onDismiss: () -> Unit,
    onTest: (IpCamera) -> Unit,
    onSave: (IpCamera) -> Unit
) {
    val c = NetPulseThemeTokens.colors
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var group by remember { mutableStateOf(initial?.group ?: "Home") }
    var ip by remember { mutableStateOf(initial?.ip ?: defaultIp) }
    var portStr by remember { mutableStateOf((initial?.port ?: 554).toString()) }
    var preset by remember { mutableStateOf(initial?.preset ?: CameraPreset.GENERIC_RTSP) }
    var protocol by remember { mutableStateOf(initial?.protocol ?: CameraStreamProtocol.RTSP) }
    var streamUrl by remember { mutableStateOf(initial?.streamUrl ?: "rtsp://${defaultIp}:554/stream1") }
    var subUrl by remember { mutableStateOf(initial?.subStreamUrl.orEmpty()) }
    var audioUrl by remember { mutableStateOf(initial?.audioUrl.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var decoder by remember { mutableStateOf(initial?.decoderMode ?: CameraDecoderMode.AUTO) }
    var transport by remember { mutableStateOf(initial?.rtspTransport ?: RtspTransport.TCP) }

    fun applyPreset(p: CameraPreset) {
        preset = p
        protocol = p.protocol
        portStr = p.defaultPort.toString()
        val host = ip.trim().ifBlank { "192.168.1.100" }
        val built = CameraDiscoveryEngine.buildCameraFromPreset(host, name.ifBlank { p.label }, p, port = p.defaultPort)
        streamUrl = built.streamUrl
        subUrl = built.subStreamUrl.orEmpty()
        audioUrl = built.audioUrl.orEmpty()
    }

    fun buildCamera(): IpCamera {
        val portNum = portStr.toIntOrNull()?.coerceIn(1, 65535) ?: preset.defaultPort
        val cleanIp = ip.trim()
        return IpCamera(
            id = initial?.id ?: "cam_${UUID.randomUUID()}",
            name = name.trim().ifBlank { "${preset.label} ($cleanIp)" },
            group = group.trim().ifBlank { "Home" },
            ip = cleanIp,
            port = portNum,
            streamUrl = streamUrl.trim(),
            subStreamUrl = subUrl.trim().takeIf { it.isNotBlank() },
            audioUrl = audioUrl.trim().takeIf { it.isNotBlank() },
            username = username.trim().takeIf { it.isNotBlank() },
            password = password.takeIf { it.isNotBlank() },
            protocol = protocol,
            preset = preset,
            decoderMode = decoder,
            rtspTransport = transport,
            vendor = initial?.vendor ?: preset.label,
            model = initial?.model,
            isOnline = true,
            autoDiscovered = initial?.autoDiscovered ?: false,
            hasAudio = protocol == CameraStreamProtocol.RTSP || audioUrl.isNotBlank()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        title = { Text(if (initial == null) "Add CCTV / IP Webcam" else "Edit Camera", color = c.textPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Brand / Stream Preset", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CameraPreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { applyPreset(p) },
                            label = { Text(p.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.accentSoft,
                                selectedLabelColor = c.accent
                            )
                        )
                    }
                }

                val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.border)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Camera Name") }, placeholder = { Text("Main Gate CCTV") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("IP / Host") }, singleLine = true, colors = fieldColors, modifier = Modifier.weight(0.66f))
                    OutlinedTextField(value = portStr, onValueChange = { portStr = it }, label = { Text("Port") }, singleLine = true, colors = fieldColors, modifier = Modifier.weight(0.34f))
                }
                OutlinedTextField(value = group, onValueChange = { group = it }, label = { Text("Room / Group") }, placeholder = { Text("Gate, Parking, Living Room") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = streamUrl, onValueChange = { streamUrl = it }, label = { Text("Main Stream URL") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = subUrl, onValueChange = { subUrl = it }, label = { Text("Sub-Stream URL (optional, faster grid)") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                if (protocol == CameraStreamProtocol.MJPEG) {
                    OutlinedTextField(value = audioUrl, onValueChange = { audioUrl = it }, label = { Text("Audio URL (optional, e.g. /audio.wav)") }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, colors = fieldColors, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors, modifier = Modifier.weight(1f))
                }

                Text("Protocol", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CameraStreamProtocol.entries.forEach { proto ->
                        FilterChip(selected = protocol == proto, onClick = { protocol = proto }, label = { Text(proto.name, style = MaterialTheme.typography.labelSmall) })
                    }
                }

                Text("Decoder & RTSP Transport", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CameraDecoderMode.entries.forEach { d ->
                        FilterChip(selected = decoder == d, onClick = { decoder = d }, label = { Text(d.label, style = MaterialTheme.typography.labelSmall) })
                    }
                    RtspTransport.entries.forEach { tr ->
                        FilterChip(selected = transport == tr, onClick = { transport = tr }, label = { Text(tr.name, style = MaterialTheme.typography.labelSmall) })
                    }
                }

                val dialogScope = rememberCoroutineScope()
                var probeMsg by remember { mutableStateOf<String?>(null) }
                var probing by remember { mutableStateOf(false) }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (protocol == CameraStreamProtocol.RTSP) {
                        OutlinedButton(
                            onClick = {
                                if (probing) return@OutlinedButton
                                probing = true
                                probeMsg = "Probing 22 RTSP paths on $ip..."
                                dialogScope.launch {
                                    val portNum = portStr.toIntOrNull()?.coerceIn(1, 65535) ?: 554
                                    val report = CameraDiscoveryEngine.probeRtspPaths(
                                        ip = ip.trim(),
                                        port = portNum,
                                        username = username.trim().takeIf { it.isNotBlank() },
                                        password = password.takeIf { it.isNotBlank() }
                                    )
                                    probing = false
                                    probeMsg = report.summary
                                    if (report.mainUrl != null) streamUrl = report.mainUrl
                                    if (report.subUrl != null) subUrl = report.subUrl
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (probing) "Finding..." else "Auto-Find Path", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    OutlinedButton(
                        onClick = { onTest(buildCamera()) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Test Stream", style = MaterialTheme.typography.labelSmall)
                    }
                }
                probeMsg?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = c.accent)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(buildCamera()) },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentInk)
            ) {
                Text("Save Camera")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = c.textMuted) }
        }
    )
}
