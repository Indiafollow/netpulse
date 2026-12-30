package com.netpulse.scanner.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.netpulse.scanner.data.CameraDecoderMode
import com.netpulse.scanner.data.CameraStreamProtocol
import com.netpulse.scanner.data.IpCamera
import com.netpulse.scanner.data.RtspTransport
import com.netpulse.scanner.network.CameraDiscoveryEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class LiveStreamStats(
    val status: String = "Connecting...",
    val isPlaying: Boolean = false,
    val error: String? = null,
    val resolution: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val decoderName: String? = null,
    val fps: Int? = null
)

class CameraSnapshotController {
    var asyncCaptureFn: (((Bitmap?) -> Unit) -> Unit)? = null
    fun captureAsync(callback: (Bitmap?) -> Unit) {
        val fn = asyncCaptureFn
        if (fn != null) fn(callback) else callback(null)
    }
}

@Composable
fun LiveCameraSurface(
    camera: IpCamera,
    useSubStream: Boolean,
    audioEnabled: Boolean,
    volume: Float,
    decoderMode: CameraDecoderMode,
    rtspTransport: RtspTransport,
    enableZoom: Boolean,
    reconnectKey: Int,
    snapshotController: CameraSnapshotController? = null,
    onStats: (LiveStreamStats) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var scale by remember(reconnectKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(reconnectKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(reconnectKey) { mutableFloatStateOf(0f) }

    val gestureModifier = if (enableZoom) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.2f) {
                        scale = 1f; offsetX = 0f; offsetY = 0f
                    } else {
                        scale = 2.4f
                    }
                })
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 4.5f)
                    scale = newScale
                    if (newScale > 1.02f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
    } else Modifier

    Box(
        modifier = modifier
            .background(Color.Black)
            .then(gestureModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        ) {
            when (camera.protocol) {
                CameraStreamProtocol.RTSP, CameraStreamProtocol.HLS -> {
                    VlcCameraPlayer(
                        camera = camera,
                        useSubStream = useSubStream,
                        audioEnabled = audioEnabled,
                        volume = volume,
                        requestedDecoderMode = decoderMode,
                        rtspTransport = rtspTransport,
                        reconnectKey = reconnectKey,
                        snapshotController = snapshotController,
                        onStats = onStats
                    )
                }

                CameraStreamProtocol.MJPEG -> {
                    MjpegCameraPlayer(
                        camera = camera,
                        useSubStream = useSubStream,
                        audioEnabled = audioEnabled,
                        volume = volume,
                        reconnectKey = reconnectKey,
                        snapshotController = snapshotController,
                        onStats = onStats
                    )
                }

                CameraStreamProtocol.SNAPSHOT -> {
                    SnapshotCameraPlayer(
                        camera = camera,
                        reconnectKey = reconnectKey,
                        snapshotController = snapshotController,
                        onStats = onStats
                    )
                }
            }
        }
    }
}

@Composable
private fun VlcCameraPlayer(
    camera: IpCamera,
    useSubStream: Boolean,
    audioEnabled: Boolean,
    volume: Float,
    requestedDecoderMode: CameraDecoderMode,
    rtspTransport: RtspTransport,
    reconnectKey: Int,
    snapshotController: CameraSnapshotController?,
    onStats: (LiveStreamStats) -> Unit
) {
    val context = LocalContext.current
    // Strip embedded credentials so LibVLC handles Digest/Basic auth cleanly via :rtsp-user/:rtsp-pwd (NO double auth bug!)
    val cleanStreamUrl = remember(camera, useSubStream) {
        val raw = if (useSubStream && !camera.subStreamUrl.isNullOrBlank()) camera.subStreamUrl else camera.streamUrl
        CameraDiscoveryEngine.stripUrlCredentials(raw.trim())
    }

    var effectiveDecoder by remember(cleanStreamUrl, requestedDecoderMode, rtspTransport, reconnectKey) {
        mutableStateOf(requestedDecoderMode)
    }
    var didAutoFallback by remember(cleanStreamUrl, requestedDecoderMode, rtspTransport, reconnectKey) {
        mutableStateOf(false)
    }
    var preflightError by remember(cleanStreamUrl, reconnectKey) { mutableStateOf<String?>(null) }
    var preflightChecked by remember(cleanStreamUrl, reconnectKey) { mutableStateOf(false) }

    var stats by remember(cleanStreamUrl, effectiveDecoder, rtspTransport, reconnectKey) {
        mutableStateOf(
            LiveStreamStats(
                status = if (effectiveDecoder == CameraDecoderMode.SOFTWARE) "Opening (FFmpeg SW)..." else "Connecting...",
                decoderName = if (effectiveDecoder == CameraDecoderMode.SOFTWARE) "VLC SW" else "VLC HW"
            )
        )
    }

    // Real pre-flight RTSP DESCRIBE diagnostic so user gets exact root cause (401 auth / 404 wrong path / closed port)!
    LaunchedEffect(cleanStreamUrl, reconnectKey) {
        preflightError = null
        preflightChecked = false
        if (camera.protocol == CameraStreamProtocol.RTSP) {
            val desc = CameraDiscoveryEngine.inspectSingleRtspUrl(camera, useSubStream)
            when (desc.statusCode) {
                401 -> {
                    preflightError = "Auth required (RTSP 401)\nTap Edit and enter camera username & password."
                    stats = stats.copy(status = "Auth 401", error = preflightError, isPlaying = false)
                    onStats(stats)
                    preflightChecked = true
                    return@LaunchedEffect
                }
                404 -> {
                    preflightError = "Wrong stream path (RTSP 404)\nTap Auto-Find Path below to detect exact camera URL."
                    stats = stats.copy(status = "Path 404", error = preflightError, isPlaying = false)
                    onStats(stats)
                    preflightChecked = true
                    return@LaunchedEffect
                }
                200 -> {
                    stats = stats.copy(
                        videoCodec = desc.videoCodec ?: stats.videoCodec,
                        audioCodec = desc.audioCodec ?: stats.audioCodec
                    )
                    onStats(stats)
                }
                -1 -> {
                    preflightError = "Cannot reach ${camera.ip}:${camera.port}\nCheck Wi-Fi connection or camera power."
                    stats = stats.copy(status = "Unreachable", error = preflightError, isPlaying = false)
                    onStats(stats)
                    preflightChecked = true
                    return@LaunchedEffect
                }
            }
        }
        preflightChecked = true
    }

    if (preflightError != null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ErrorOverlay(preflightError!!)
        }
        return
    }

    if (!preflightChecked) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.height(6.dp))
                Text("Checking stream...", style = MaterialTheme.typography.labelSmall, color = Color(0xFFCBD5E1))
            }
        }
        return
    }

    // KEY guarantees VLCVideoLayout is ALWAYS freshly created & attached BEFORE mediaPlayer.play() runs!
    key(cleanStreamUrl, effectiveDecoder, rtspTransport, reconnectKey) {
        val libVlc = remember {
            val caching = when (effectiveDecoder) {
                CameraDecoderMode.LOW_LATENCY -> 250
                CameraDecoderMode.SOFTWARE -> 480
                CameraDecoderMode.AUTO -> 380
            }
            val args = arrayListOf(
                "--network-caching=$caching",
                "--live-caching=280",
                "--rtsp-frame-buffer-size=500000",
                "--clock-jitter=0",
                "--clock-synchro=0",
                "--drop-late-frames",
                "--skip-frames",
                "--avcodec-fast",
                "--verbose=0"
            )
            if (rtspTransport == RtspTransport.TCP) args.add("--rtsp-tcp")
            if (effectiveDecoder == CameraDecoderMode.SOFTWARE) args.add("--avcodec-hw=none")
            else args.add("--avcodec-hw=any")
            LibVLC(context, args)
        }
        val mediaPlayer = remember(libVlc) { MediaPlayer(libVlc) }
        var videoLayoutRef by remember { mutableStateOf<VLCVideoLayout?>(null) }

        LaunchedEffect(audioEnabled, volume, stats.isPlaying) {
            if (stats.isPlaying) {
                runCatching {
                    mediaPlayer.volume = if (audioEnabled) (volume.coerceIn(0f, 1f) * 100f).toInt() else 0
                }
            }
        }

        // Watchdog: if HW decoder doesn't deliver video in 6s, auto-switch to FFmpeg SW!
        LaunchedEffect(Unit) {
            if (effectiveDecoder != CameraDecoderMode.SOFTWARE && !didAutoFallback) {
                delay(6500L)
                if (!stats.isPlaying && stats.error == null) {
                    didAutoFallback = true
                    effectiveDecoder = CameraDecoderMode.SOFTWARE
                }
            }
        }

        DisposableEffect(mediaPlayer) {
            snapshotController?.asyncCaptureFn = { cb ->
                val layout = videoLayoutRef
                val surfaceView = layout?.let { findSurfaceView(it) }
                val textureView = layout?.let { findTextureView(it) }
                if (textureView != null && textureView.isAvailable) {
                    cb(textureView.bitmap)
                } else if (surfaceView != null && surfaceView.width > 0 && surfaceView.height > 0) {
                    val bmp = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
                    runCatching {
                        PixelCopy.request(
                            surfaceView,
                            bmp,
                            { res -> cb(if (res == PixelCopy.SUCCESS) bmp else null) },
                            Handler(Looper.getMainLooper())
                        )
                    }.onFailure { cb(null) }
                } else cb(null)
            }

            val listener = MediaPlayer.EventListener { event ->
                when (event.type) {
                    MediaPlayer.Event.Opening -> {
                        stats = stats.copy(status = "Opening...", error = null)
                        onStats(stats)
                    }
                    MediaPlayer.Event.Buffering -> {
                        if (!stats.isPlaying) {
                            stats = stats.copy(status = "Buffering ${event.buffering.toInt()}%...", error = null)
                            onStats(stats)
                        }
                    }
                    MediaPlayer.Event.Playing, MediaPlayer.Event.Vout -> {
                        val vt = mediaPlayer.videoTrack
                        val at = mediaPlayer.audioTrack
                        val m = mediaPlayer.media
                        val tracks = if (m != null) (0 until m.trackCount).mapNotNull { m.getTrack(it) } else emptyList()
                        val vTrack = tracks.firstOrNull { it.type == IMedia.Track.Type.Video } as? IMedia.VideoTrack
                        val aTrack = tracks.firstOrNull { it.type == IMedia.Track.Type.Audio } as? IMedia.AudioTrack
                        val res = if (vTrack != null && vTrack.width > 0 && vTrack.height > 0) "${vTrack.width}×${vTrack.height}" else stats.resolution
                        val fps = if (vTrack != null && vTrack.frameRateNum > 0 && vTrack.frameRateDen > 0) (vTrack.frameRateNum / vTrack.frameRateDen) else stats.fps
                        stats = stats.copy(
                            status = "LIVE",
                            isPlaying = true,
                            error = null,
                            resolution = res,
                            videoCodec = vTrack?.codec?.uppercase()?.take(8) ?: if (vt >= 0) stats.videoCodec else stats.videoCodec,
                            audioCodec = aTrack?.codec?.uppercase()?.take(8) ?: if (at >= 0) stats.audioCodec else stats.audioCodec,
                            decoderName = if (effectiveDecoder == CameraDecoderMode.SOFTWARE) "VLC FFmpeg SW" else "VLC HW",
                            fps = fps
                        )
                        runCatching {
                            mediaPlayer.volume = if (audioEnabled) (volume.coerceIn(0f, 1f) * 100f).toInt() else 0
                        }
                        onStats(stats)
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        if (effectiveDecoder != CameraDecoderMode.SOFTWARE && !didAutoFallback) {
                            didAutoFallback = true
                            effectiveDecoder = CameraDecoderMode.SOFTWARE
                        } else {
                            stats = stats.copy(
                                status = "Error",
                                isPlaying = false,
                                error = "Could not play stream.\nTry Auto-Find Path, Sub SD, or check credentials in Edit."
                            )
                            onStats(stats)
                        }
                    }
                }
            }
            mediaPlayer.setEventListener(listener)

            onDispose {
                snapshotController?.asyncCaptureFn = null
                runCatching {
                    mediaPlayer.stop()
                    mediaPlayer.detachViews()
                    mediaPlayer.release()
                    libVlc.release()
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VLCVideoLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        videoLayoutRef = this
                        // Attach surface FIRST, then prepare media & play (fixes blank/black frame root cause!)
                        runCatching {
                            mediaPlayer.attachViews(this, null, false, false)
                            val media = Media(libVlc, Uri.parse(cleanStreamUrl)).apply {
                                setHWDecoderEnabled(effectiveDecoder != CameraDecoderMode.SOFTWARE, false)
                                addOption(":network-caching=${if (effectiveDecoder == CameraDecoderMode.LOW_LATENCY) 250 else 420}")
                                addOption(":rtsp-frame-buffer-size=500000")
                                if (rtspTransport == RtspTransport.TCP) addOption(":rtsp-tcp")
                                if (!camera.username.isNullOrBlank()) {
                                    addOption(":rtsp-user=${camera.username}")
                                    addOption(":rtsp-pwd=${camera.password.orEmpty()}")
                                }
                            }
                            mediaPlayer.media = media
                            media.release()
                            mediaPlayer.play()
                        }
                    }
                },
                update = { layout -> videoLayoutRef = layout }
            )

            if (stats.error != null) {
                ErrorOverlay(stats.error!!)
            } else if (!stats.isPlaying) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(stats.status, style = MaterialTheme.typography.labelSmall, color = Color(0xFFCBD5E1))
                }
            }
        }
    }
}

private fun findSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findSurfaceView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

private fun findTextureView(view: View): TextureView? {
    if (view is TextureView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findTextureView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

@OptIn(UnstableApi::class)
@Composable
private fun MjpegCameraPlayer(
    camera: IpCamera,
    useSubStream: Boolean,
    audioEnabled: Boolean,
    volume: Float,
    reconnectKey: Int,
    snapshotController: CameraSnapshotController?,
    onStats: (LiveStreamStats) -> Unit
) {
    val context = LocalContext.current
    val streamUrl = remember(camera, useSubStream) { camera.effectiveStreamUrl(useSubStream) }
    val audioUrl = remember(camera) { camera.effectiveAudioUrl() }
    var currentBitmap by remember(streamUrl, reconnectKey) { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember(streamUrl, reconnectKey) { mutableStateOf<String?>(null) }

    val audioPlayer = remember(audioUrl, audioEnabled, reconnectKey) {
        if (!audioEnabled || audioUrl.isNullOrBlank()) null
        else {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(4000)
                .setReadTimeoutMs(8000)
            if (!camera.username.isNullOrBlank()) {
                val auth = Base64.encodeToString(
                    "${camera.username}:${camera.password.orEmpty()}".toByteArray(),
                    Base64.NO_WRAP
                )
                httpFactory.setDefaultRequestProperties(mapOf("Authorization" to "Basic $auth"))
            }
            ExoPlayer.Builder(context)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                    false
                )
                .build().apply {
                    setMediaSource(
                        ProgressiveMediaSource.Factory(httpFactory)
                            .createMediaSource(MediaItem.fromUri(audioUrl))
                    )
                    this.volume = volume
                    playWhenReady = true
                    prepare()
                }
        }
    }

    LaunchedEffect(audioPlayer, volume) { audioPlayer?.volume = volume.coerceIn(0f, 1f) }
    DisposableEffect(audioPlayer) { onDispose { audioPlayer?.release() } }
    DisposableEffect(currentBitmap) {
        snapshotController?.asyncCaptureFn = { cb -> cb(currentBitmap) }
        onDispose {}
    }

    LaunchedEffect(streamUrl, reconnectKey) {
        errorMsg = null
        onStats(LiveStreamStats(status = "Connecting MJPEG...", isPlaying = false))
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 7000
                    useCaches = false
                    if (!camera.username.isNullOrBlank()) {
                        val auth = Base64.encodeToString(
                            "${camera.username}:${camera.password.orEmpty()}".toByteArray(),
                            Base64.NO_WRAP
                        )
                        setRequestProperty("Authorization", "Basic $auth")
                    }
                }
                val code = conn.responseCode
                if (code == 401) {
                    errorMsg = "Auth required (HTTP 401)\nEnter username & password in Edit."
                    onStats(LiveStreamStats(status = "Auth 401", error = errorMsg))
                    return@withContext
                }
                if (code !in 200..299) {
                    errorMsg = "HTTP $code from webcam"
                    onStats(LiveStreamStats(status = "Offline", error = errorMsg))
                    return@withContext
                }

                val input = BufferedInputStream(conn.inputStream, 32 * 1024)
                val out = ByteArrayOutputStream(64 * 1024)
                var prev = -1
                var inJpeg = false
                var frames = 0
                var lastFpsTime = System.currentTimeMillis()

                while (isActive) {
                    val b = input.read()
                    if (b == -1) break
                    if (!inJpeg) {
                        if (prev == 0xFF && b == 0xD8) {
                            inJpeg = true
                            out.reset()
                            out.write(0xFF)
                            out.write(0xD8)
                        }
                    } else {
                        out.write(b)
                        if (prev == 0xFF && b == 0xD9) {
                            inJpeg = false
                            val bytes = out.toByteArray()
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) {
                                currentBitmap = bmp
                                frames++
                                val now = System.currentTimeMillis()
                                if (now - lastFpsTime >= 1000L || frames == 1) {
                                    val fps = if (now > lastFpsTime) (frames * 1000L / (now - lastFpsTime)).toInt() else 1
                                    frames = 0
                                    lastFpsTime = now
                                    onStats(
                                        LiveStreamStats(
                                            status = "LIVE",
                                            isPlaying = true,
                                            resolution = "${bmp.width}×${bmp.height}",
                                            videoCodec = "MJPEG",
                                            audioCodec = if (audioUrl != null && audioEnabled) "HTTP Audio" else null,
                                            decoderName = "SW JPEG",
                                            fps = fps
                                        )
                                    )
                                }
                            }
                        }
                    }
                    prev = b
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "MJPEG stream disconnected"
                onStats(LiveStreamStats(status = "Offline", error = errorMsg))
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val bmp = currentBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = camera.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else if (errorMsg != null) {
            ErrorOverlay(errorMsg!!)
        } else {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun SnapshotCameraPlayer(
    camera: IpCamera,
    reconnectKey: Int,
    snapshotController: CameraSnapshotController?,
    onStats: (LiveStreamStats) -> Unit
) {
    val url = remember(camera) { camera.effectiveStreamUrl(false) }
    var bitmap by remember(url, reconnectKey) { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember(url, reconnectKey) { mutableStateOf<String?>(null) }

    DisposableEffect(bitmap) {
        snapshotController?.asyncCaptureFn = { cb -> cb(bitmap) }
        onDispose {}
    }

    LaunchedEffect(url, reconnectKey) {
        withContext(Dispatchers.IO) {
            while (isActive) {
                try {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4000
                        useCaches = false
                        if (!camera.username.isNullOrBlank()) {
                            val auth = Base64.encodeToString(
                                "${camera.username}:${camera.password.orEmpty()}".toByteArray(),
                                Base64.NO_WRAP
                            )
                            setRequestProperty("Authorization", "Basic $auth")
                        }
                    }
                    val bytes = conn.inputStream.readBytes()
                    conn.disconnect()
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        bitmap = bmp
                        errorMsg = null
                        onStats(
                            LiveStreamStats(
                                status = "SNAP",
                                isPlaying = true,
                                resolution = "${bmp.width}×${bmp.height}",
                                videoCodec = "JPEG",
                                decoderName = "Snapshot"
                            )
                        )
                    }
                } catch (e: Exception) {
                    errorMsg = e.message ?: "Snapshot failed"
                    onStats(LiveStreamStats(status = "Offline", error = errorMsg))
                }
                delay(1000L)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = camera.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else if (errorMsg != null) {
            ErrorOverlay(errorMsg!!)
        } else {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun ErrorOverlay(message: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(20.dp)
    ) {
        Icon(Icons.Rounded.VideocamOff, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(30.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFE2E8F0),
            textAlign = TextAlign.Center
        )
    }
}
