package com.netpulse.scanner.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.network.TvScreenStreamClient
import com.netpulse.scanner.network.TvScreenStreamClient.StreamState
import com.netpulse.scanner.network.TvScreenStreamClient.ViewerMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Strictly READ-ONLY Android TV Live Screen Viewer.
 *
 * - H.264 Live is ALWAYS the default preferred mode.
 * - NEVER silently falls back to PNG Safe Mode — displays exact H.264 diagnostic error
 *   with manual `Retry H.264` and optional `Try PNG Mode` buttons.
 * - Contains NO remote-control buttons, NO touch forwarding, NO keyboard input.
 * - Stops temporary capture immediately on Stop Viewing, Back, App Pause, or Dispose.
 */
@Composable
fun TvScreenViewerScreen(
    device: NetworkDevice,
    adbPort: Int = 5555,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val client = remember(device.ip, adbPort) { TvScreenStreamClient() }
    var streamJob by remember { mutableStateOf<Job?>(null) }
    var streamState by remember { mutableStateOf<StreamState>(StreamState.Idle) }
    var pngBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var aspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var outputSurface by remember { mutableStateOf<Surface?>(null) }
    var pngModeOnly by remember { mutableStateOf(false) }
    var isFullScreen by remember { mutableStateOf(false) }
    var showOverlayControls by remember { mutableStateOf(true) }

    val isActive = streamState is StreamState.Connecting || streamState is StreamState.Streaming

    fun stopViewing() {
        streamJob?.cancel()
        streamJob = null
        client.stop()
        if (
            streamState !is StreamState.Error &&
            streamState !is StreamState.AuthRequired &&
            streamState !is StreamState.H264Failed
        ) {
            streamState = StreamState.Stopped
        }
    }

    fun startViewing(forcePng: Boolean = pngModeOnly) {
        stopViewing()
        pngModeOnly = forcePng
        pngBitmap = null
        val job = scope.launch {
            client.startViewing(
                host = device.ip,
                port = adbPort,
                pngModeOnly = forcePng,
                outputSurface = outputSurface,
                onState = { st -> streamState = st },
                onAspectRatio = { w, h ->
                    if (w > 0 && h > 0) aspectRatio = (w.toFloat() / h.toFloat()).coerceIn(0.5f, 2.6f)
                },
                onPngFrame = { bmp -> pngBitmap = bmp }
            )
        }
        streamJob = job
    }

    DisposableEffect(isFullScreen) {
        activity?.requestedOrientation = if (isFullScreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stopViewing()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopViewing()
            outputSurface?.release()
            outputSurface = null
        }
    }

    val statusText: String
    val statusColor: Color
    when (val st = streamState) {
        is StreamState.Idle -> {
            statusText = "Ready (H.264 Preferred)"
            statusColor = Color(0xFF94A3B8)
        }
        is StreamState.Connecting -> {
            statusText = st.detail
            statusColor = Color(0xFFFBBF24)
        }
        is StreamState.Streaming -> {
            val fpsSuffix = if (st.fps > 0) " · ${st.fps} fps" else ""
            statusText = "LIVE · ${st.mode.label} · ${st.width}×${st.height}$fpsSuffix"
            statusColor = Color(0xFF34D399)
        }
        is StreamState.AuthRequired -> {
            statusText = "Auth Required (ADB ${st.port})"
            statusColor = Color(0xFFFBBF24)
        }
        is StreamState.H264Failed -> {
            statusText = "H.264 Failed (${st.stage})"
            statusColor = Color(0xFFF87171)
        }
        is StreamState.Error -> {
            statusText = "Connection Error"
            statusColor = Color(0xFFF87171)
        }
        is StreamState.Stopped -> {
            statusText = "Stopped"
            statusColor = Color(0xFF94A3B8)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D12))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                if (isFullScreen) showOverlayControls = !showOverlayControls
            }
    ) {
        // Aspect-Ratio-Preserved Live TV Surface
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                outputSurface = Surface(st)
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                stopViewing()
                                outputSurface?.release()
                                outputSurface = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                }
            )

            val bmp = pngBitmap
            if (bmp != null && (streamState as? StreamState.Streaming)?.mode == ViewerMode.PNG_FALLBACK) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "TV screen frame",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            when (val st = streamState) {
                is StreamState.Idle, is StreamState.Stopped -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Icon(Icons.Rounded.Tv, null, tint = Color(0xFF64748B), modifier = Modifier.size(38.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Tap Start Viewing to watch ${device.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "H.264 Live preferred · Read-only · Zero TV changes",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF64748B),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is StreamState.Connecting -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(st.detail, style = MaterialTheme.typography.labelSmall, color = Color(0xFFE2E8F0), textAlign = TextAlign.Center)
                    }
                }
                is StreamState.AuthRequired -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFFBBF24), modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${st.detail}\nNetPulse does not bypass authentication or alter TV settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFDE68A),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is StreamState.H264Failed -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFF87171), modifier = Modifier.size(30.dp))
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "H.264 failed at: ${st.stage}",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFFECACA),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = st.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFE2E8F0),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { startViewing(forcePng = false) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF2563EB),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry H.264", style = MaterialTheme.typography.labelMedium)
                            }
                            if (st.canTryPng) {
                                OutlinedButton(
                                    onClick = { startViewing(forcePng = true) },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Try PNG Mode", color = Color(0xFFE2E8F0), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
                is StreamState.Error -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFF87171), modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(st.message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFECACA), textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { startViewing(forcePng = false) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB), contentColor = Color.White)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry H.264")
                        }
                    }
                }
                is StreamState.Streaming -> Unit
            }
        }

        // Top Bar
        if (!isFullScreen || showOverlayControls) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = {
                        stopViewing()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Screen Viewer · ${device.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$statusText · ${device.ip}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    isFullScreen = !isFullScreen
                    showOverlayControls = true
                }) {
                    Icon(
                        imageVector = if (isFullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = "Toggle full screen",
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom Controls — strictly viewing controls only (NO remote buttons!)
        if (!isFullScreen || showOverlayControls) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { startViewing(forcePng = pngModeOnly) },
                        enabled = !isActive,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF2563EB),
                            contentColor = Color.White,
                            disabledContainerColor = Color(0xFF1E293B),
                            disabledContentColor = Color(0xFF64748B)
                        )
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Viewing", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = { stopViewing() },
                        enabled = isActive,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            null,
                            tint = if (isActive) Color(0xFFF87171) else Color(0xFF64748B),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Stop Viewing",
                            color = if (isActive) Color(0xFFF87171) else Color(0xFF64748B),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !pngModeOnly,
                            enabled = !isActive,
                            onClick = { pngModeOnly = false },
                            label = { Text("H.264 Live", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1E293B),
                                labelColor = Color(0xFFCBD5E1),
                                selectedContainerColor = Color(0xFF1D4ED8),
                                selectedLabelColor = Color.White
                            )
                        )
                        FilterChip(
                            selected = pngModeOnly,
                            enabled = !isActive,
                            onClick = { pngModeOnly = true },
                            label = { Text("PNG Optional", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF1E293B),
                                labelColor = Color(0xFFCBD5E1),
                                selectedContainerColor = Color(0xFF0F766E),
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                    Text(
                        text = "Read-only · 720p/480p",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        }
    }
}
