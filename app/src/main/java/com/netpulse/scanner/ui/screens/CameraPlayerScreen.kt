package com.netpulse.scanner.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netpulse.scanner.data.CameraDecoderMode
import com.netpulse.scanner.data.CameraStreamProtocol
import com.netpulse.scanner.data.IpCamera
import com.netpulse.scanner.data.RtspTransport
import com.netpulse.scanner.network.CameraDiscoveryEngine
import com.netpulse.scanner.ui.components.CameraSnapshotController
import com.netpulse.scanner.ui.components.LiveCameraSurface
import com.netpulse.scanner.ui.components.LiveStreamStats
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CameraPlayerScreen(
    cameras: List<IpCamera>,
    initialCameraId: String,
    defaultIpPrefix: String,
    onBack: () -> Unit,
    onSaveCamera: (IpCamera) -> Unit,
    onDeleteCamera: (String) -> Unit,
    onTestCamera: (IpCamera) -> Unit,
    onCaptureSnapshot: (Bitmap, String) -> Unit,
    onMessage: (String) -> Unit
) {
    if (cameras.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val startIdx = remember(cameras, initialCameraId) {
        cameras.indexOfFirst { it.id == initialCameraId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = startIdx, pageCount = { cameras.size })
    val activeIdx = pagerState.currentPage.coerceIn(0, cameras.lastIndex)
    val camera = cameras[activeIdx]

    var probing by remember { mutableStateOf(false) }
    var audioEnabled by remember(camera.id) { mutableStateOf(camera.hasAudio) }
    var volume by remember { mutableFloatStateOf(0.85f) }
    var useSubStream by remember(camera.id) { mutableStateOf(false) }
    var decoderMode by remember(camera.id) { mutableStateOf(camera.decoderMode) }
    var transport by remember(camera.id) { mutableStateOf(camera.rtspTransport) }
    var showStats by remember { mutableStateOf(true) }
    var showHud by remember { mutableStateOf(true) }
    var zoomMode by remember(camera.id) { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var reconnectKey by remember(camera.id) { mutableIntStateOf(0) }
    var stats by remember(camera.id) { mutableStateOf(LiveStreamStats()) }
    var showEdit by remember { mutableStateOf(false) }
    val snapController = remember(camera.id) { CameraSnapshotController() }

    // Live NVR digital clock overlay (HH:mm:ss)
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        while (isActive) {
            clockText = fmt.format(Date())
            delay(1000L)
        }
    }

    DisposableEffect(landscape) {
        activity?.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Swipeable Camera Pager (only active page runs LibVLC to keep Samsung A04 smooth!)
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !zoomMode && cameras.size > 1,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { showHud = !showHud }
        ) { page ->
            val pageCam = cameras[page]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (page == activeIdx) {
                    LiveCameraSurface(
                        camera = pageCam,
                        useSubStream = useSubStream,
                        audioEnabled = audioEnabled,
                        volume = volume,
                        decoderMode = decoderMode,
                        rtspTransport = transport,
                        enableZoom = zoomMode,
                        reconnectKey = reconnectKey,
                        snapshotController = snapController,
                        onStats = { stats = it },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = pageCam.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Release to connect · ${pageCam.ip}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            }
        }

        // Prev / Next Floating Side Buttons (when multiple cameras exist & HUD visible)
        if (cameras.size > 1 && showHud) {
            if (activeIdx > 0) {
                IconButton(
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(activeIdx - 1) }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous camera",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            if (activeIdx < cameras.lastIndex) {
                IconButton(
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(activeIdx + 1) }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next camera",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // Top Overlay NVR Bar
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = camera.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (cameras.size > 1) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.White.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "${activeIdx + 1}/${cameras.size}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = Color.White,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                stats.isPlaying -> Color(0xFF22C55E)
                                                stats.error != null -> Color(0xFFEF4444)
                                                else -> Color(0xFFF59E0B)
                                            }
                                        )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stats.status} · ${camera.ip}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (clockText.isNotBlank()) {
                            Text(
                                text = clockText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                        IconButton(onClick = { showStats = !showStats }) {
                            Icon(Icons.Rounded.Info, contentDescription = "Stats", tint = if (showStats) Color(0xFF60A5FA) else Color.White)
                        }
                        IconButton(onClick = { showEdit = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit camera", tint = Color.White)
                        }
                        IconButton(onClick = {
                            val delId = camera.id
                            onDeleteCamera(delId)
                            if (cameras.size <= 1) onBack()
                        }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete camera", tint = Color(0xFFF87171))
                        }
                    }
                }

                // Technical Stats HUD
                if (showStats) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(camera.protocol.name, style = MaterialTheme.typography.labelSmall, color = Color(0xFF93C5FD))
                        stats.resolution?.let { Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = Color.White) }
                        stats.videoCodec?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White) }
                        stats.audioCodec?.let { Text("♪ $it", style = MaterialTheme.typography.labelSmall, color = Color(0xFF86EFAC)) }
                        stats.fps?.let { Text("$it fps", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = Color.White) }
                        stats.decoderName?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFE2E8F0)) }
                        if (camera.protocol == CameraStreamProtocol.RTSP) {
                            Text(transport.name, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFCD34D))
                        }
                    }
                }
            }
        }

        // Bottom TinyCam Pro–style Control Deck
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                // Page indicator dots when multiple cameras exist
                if (cameras.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(cameras.size.coerceAtMost(10)) { idx ->
                            val isCurrent = idx == activeIdx
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .height(6.dp)
                                    .width(if (isCurrent) 18.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (isCurrent) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.35f))
                            )
                        }
                    }
                }

                // Audio Volume & Quick Actions Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { audioEnabled = !audioEnabled }) {
                        Icon(
                            imageVector = if (audioEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = "Audio toggle",
                            tint = if (audioEnabled) Color(0xFF34D399) else Color(0xFF94A3B8)
                        )
                    }
                    Slider(
                        value = if (audioEnabled) volume else 0f,
                        onValueChange = {
                            volume = it
                            audioEnabled = it > 0.01f
                        },
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF60A5FA),
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                        )
                    )
                    IconButton(onClick = { zoomMode = !zoomMode }) {
                        Icon(
                            Icons.Rounded.ZoomIn,
                            contentDescription = "Toggle pinch zoom",
                            tint = if (zoomMode) Color(0xFF60A5FA) else Color.White
                        )
                    }
                    IconButton(onClick = {
                        snapController.captureAsync { bmp ->
                            if (bmp != null) onCaptureSnapshot(bmp, camera.name)
                            else onMessage("Wait for live video frame before taking a snapshot")
                        }
                    }) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = "Save Snapshot", tint = Color.White)
                    }
                    IconButton(onClick = { reconnectKey++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reconnect", tint = Color.White)
                    }
                    IconButton(onClick = { landscape = !landscape }) {
                        Icon(Icons.Rounded.ScreenRotation, contentDescription = "Rotate fullscreen", tint = if (landscape) Color(0xFF60A5FA) else Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Quick Decoder, Transport & Stream Quality Pills
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!camera.subStreamUrl.isNullOrBlank()) {
                        FilterChip(
                            selected = !useSubStream,
                            onClick = { useSubStream = !useSubStream },
                            label = { Text(if (useSubStream) "Sub SD" else "Main HD", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF1D4ED8),
                                selectedLabelColor = Color.White,
                                containerColor = Color.White.copy(alpha = 0.14f),
                                labelColor = Color.White
                            )
                        )
                    }

                    CameraDecoderMode.entries.forEach { d ->
                        FilterChip(
                            selected = decoderMode == d,
                            onClick = { decoderMode = d },
                            label = { Text(d.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF2563EB),
                                selectedLabelColor = Color.White,
                                containerColor = Color.White.copy(alpha = 0.14f),
                                labelColor = Color(0xFFE2E8F0)
                            )
                        )
                    }

                    if (camera.protocol == CameraStreamProtocol.RTSP) {
                        FilterChip(
                            selected = probing,
                            onClick = {
                                if (probing) return@FilterChip
                                probing = true
                                onMessage("Scanning RTSP paths on ${camera.ip}...")
                                scope.launch {
                                    val report = CameraDiscoveryEngine.probeRtspPaths(
                                        ip = camera.ip,
                                        port = camera.port,
                                        username = camera.username,
                                        password = camera.password
                                    )
                                    probing = false
                                    onMessage(report.summary)
                                    if (report.mainUrl != null && !report.authRequired) {
                                        onSaveCamera(
                                            camera.copy(
                                                streamUrl = report.mainUrl,
                                                subStreamUrl = report.subUrl ?: camera.subStreamUrl
                                            )
                                        )
                                        reconnectKey++
                                    } else if (report.mainUrl != null && report.authRequired) {
                                        onSaveCamera(camera.copy(streamUrl = report.mainUrl))
                                        showEdit = true
                                    }
                                }
                            },
                            label = { Text(if (probing) "Finding..." else "Auto-Find", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF334155),
                                labelColor = Color.White,
                                selectedContainerColor = Color(0xFF1D4ED8),
                                selectedLabelColor = Color.White
                            )
                        )
                        RtspTransport.entries.forEach { tr ->
                            FilterChip(
                                selected = transport == tr,
                                onClick = { transport = tr },
                                label = { Text(tr.name, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF059669),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color.White.copy(alpha = 0.14f),
                                    labelColor = Color(0xFFE2E8F0)
                                )
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        zoomMode -> "Zoom ON: pinch or double-tap (tap Zoom icon again to swipe cameras)"
                        cameras.size > 1 -> "Swipe left/right for next camera · Tap video to hide controls"
                        else -> "Tap video to hide controls · Tap Zoom icon to pinch-zoom 4.5×"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8)
                )
            }
        }
    }

    if (showEdit) {
        AddEditCameraDialog(
            initial = camera,
            defaultIp = defaultIpPrefix,
            onDismiss = { showEdit = false },
            onTest = onTestCamera,
            onSave = { updated ->
                onSaveCamera(updated)
                decoderMode = updated.decoderMode
                transport = updated.rtspTransport
                showEdit = false
                reconnectKey++
            }
        )
    }
}
