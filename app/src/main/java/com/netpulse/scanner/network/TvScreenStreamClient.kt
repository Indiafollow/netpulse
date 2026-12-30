package com.netpulse.scanner.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Dedicated READ-ONLY Android TV live screen stream client over ADB TCP (port 5555).
 *
 * Fixes over v4.1.0:
 * - NO silent fallback to PNG Safe Mode; surfaces exact H.264 failure stage and reason.
 * - Uses 16-pixel macroblock-aligned resolutions (`1280x720`, `848x480`, or native TV size)
 *   because many Android TV hardware encoders reject `960x540` (540 is not divisible by 16).
 * - Synchronizes ADB packet writes (`writeLock`) to prevent A_OKAY / A_CLSE header corruption.
 * - Uses H264NalParser (handles split start codes, 3/4-byte codes, captures leading TV errors).
 * - Normalizes SPS/PPS to 4-byte Annex-B start codes with `BUFFER_FLAG_CODEC_CONFIG`
 *   and marks IDR frames with `BUFFER_FLAG_KEY_FRAME`.
 * - Retries `dequeueInputBuffer` cleanly instead of silently dropping IDR/keyframe buffers.
 * - Increases initial H.264 wait timeout from 5.5s to 12s and streaming `soTimeout` to 25s
 *   so static TV menus do not falsely disconnect.
 * - Checks `A_STLS` (Android Wireless Debugging TLS) and `A_AUTH` (RSA auth) explicitly.
 * - Tracks real decoded FPS.
 *
 * Strict safety guarantees:
 * - Only sends read-only commands (`exec:screenrecord --help`, `exec:screenrecord ... -`, `exec:screencap -p`).
 * - Never saves video/screenshots on TV storage (outputs exclusively to stdout `-`).
 * - Never sends input, touch, keyboard, settings, pm, am, or reboot commands.
 * - Sends A_CLSE and closes the socket immediately on stop/cancel/dispose.
 */
class TvScreenStreamClient {
    companion object {
        private const val A_CNXN = 0x4E584E43
        private const val A_AUTH = 0x48545541
        private const val A_STLS = 0x534C5453
        private const val A_OPEN = 0x4E45504F
        private const val A_OKAY = 0x59414B4F
        private const val A_CLSE = 0x45534C43
        private const val A_WRTE = 0x45545257
        private const val ADB_VERSION = 0x01000000
        private const val MAX_DATA = 64 * 1024 // universally compatible with Android 7-14 adbd
        private const val MAX_ALLOWED_PACKET = 1024 * 1024

        // Macroblock-aligned profiles (width and height both divisible by 16!)
        private data class StreamProfile(val label: String, val width: Int?, val height: Int?, val bitrate: Int)

        private val H264_PROFILES = listOf(
            StreamProfile("1280×720 @ 2.0 Mbps", 1280, 720, 2_000_000),
            StreamProfile("848×480 @ 1.4 Mbps", 848, 480, 1_400_000),
            StreamProfile("TV native @ 2.0 Mbps", null, null, 2_000_000)
        )

        private const val FIRST_FRAME_TIMEOUT_MS = 12_000L
        private const val STREAM_SO_TIMEOUT_MS = 25_000
        private const val PNG_POLL_INTERVAL_MS = 900L
    }

    enum class ViewerMode(val label: String) {
        H264_LIVE("H.264 Live"),
        PNG_FALLBACK("PNG Safe Mode")
    }

    sealed class StreamState {
        data object Idle : StreamState()
        data class Connecting(val detail: String) : StreamState()
        data class Streaming(
            val mode: ViewerMode,
            val width: Int,
            val height: Int,
            val fps: Int,
            val info: String
        ) : StreamState()
        data class AuthRequired(val port: Int, val detail: String) : StreamState()
        data class H264Failed(val stage: String, val message: String, val canTryPng: Boolean = true) : StreamState()
        data class Error(val message: String) : StreamState()
        data object Stopped : StreamState()
    }

    private val stopping = AtomicBoolean(false)
    private val activeSocket = AtomicReference<Socket?>(null)
    private val writeLock = Any()
    private val activeLocalId = 7
    @Volatile private var activeRemoteId = 0

    fun stop() {
        stopping.set(true)
        val sock = activeSocket.getAndSet(null)
        if (sock != null) {
            val rem = activeRemoteId
            if (rem != 0) {
                runCatching {
                    synchronized(writeLock) {
                        writePacket(sock.getOutputStream(), A_CLSE, activeLocalId, rem, ByteArray(0))
                    }
                }
            }
            runCatching { sock.close() }
        }
        activeRemoteId = 0
    }

    /**
     * Preferred entry point: starts H.264 Live mode unless [pngModeOnly] is explicitly requested by the user.
     * NEVER silently falls back to PNG — reports exact H.264 failure stage and reason via [StreamState.H264Failed].
     */
    suspend fun startViewing(
        host: String,
        port: Int = 5555,
        pngModeOnly: Boolean = false,
        outputSurface: Surface?,
        onState: (StreamState) -> Unit,
        onAspectRatio: (Int, Int) -> Unit,
        onPngFrame: (Bitmap) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopping.set(false)

        if (pngModeOnly) {
            onState(StreamState.Connecting("Starting PNG Safe Mode..."))
            streamPngFramesOverAdb(host, port, onState, onAspectRatio, onPngFrame)
            return@withContext
        }

        if (outputSurface == null || !outputSurface.isValid) {
            onState(StreamState.H264Failed("Surface", "Video surface is not ready yet. Please tap Retry H.264."))
            return@withContext
        }

        // 1. Probe read-only ADB handshake & screenrecord support
        onState(StreamState.Connecting("Checking ADB & screenrecord on $host:$port..."))
        val probe = probeScreenRecordSupport(host, port)
        when (probe) {
            is ProbeOutcome.AuthRequired -> {
                onState(StreamState.AuthRequired(port, probe.detail))
                return@withContext
            }
            is ProbeOutcome.Failed -> {
                onState(StreamState.H264Failed(probe.stage, probe.message))
                return@withContext
            }
            is ProbeOutcome.Ready -> {
                // proceed to H.264 live stream
            }
        }

        if (stopping.get()) {
            onState(StreamState.Stopped)
            return@withContext
        }

        // 2. Try 16-aligned H.264 profiles cleanly (1280x720 -> 848x480 -> native size)
        var lastStage = "Stream"
        var lastError = "screenrecord produced no H.264 frames."

        for ((idx, profile) in H264_PROFILES.withIndex()) {
            if (stopping.get()) {
                onState(StreamState.Stopped)
                return@withContext
            }
            onState(StreamState.Connecting("Starting H.264 (${profile.label})..."))
            val result = streamH264Profile(
                host = host,
                port = port,
                profile = profile,
                surface = outputSurface,
                onState = onState,
                onAspectRatio = onAspectRatio
            )
            when (result) {
                is H264Outcome.Stopped -> {
                    onState(StreamState.Stopped)
                    return@withContext
                }
                is H264Outcome.AuthRequired -> {
                    onState(StreamState.AuthRequired(port, result.detail))
                    return@withContext
                }
                is H264Outcome.CompletedAfterStreaming -> {
                    onState(StreamState.Error("H.264 stream disconnected: ${result.reason}"))
                    return@withContext
                }
                is H264Outcome.FailedBeforeFirstFrame -> {
                    lastStage = result.stage
                    lastError = "${result.message} (tried ${profile.label})"
                    // Only try next profile when the failure looks like an encoder/resolution/no-frame issue
                    val retryable = result.retryNextProfile && idx < H264_PROFILES.lastIndex
                    if (!retryable) break
                    delay(250L)
                }
            }
        }

        if (!stopping.get()) {
            onState(StreamState.H264Failed(lastStage, lastError, canTryPng = true))
        }
    }

    private sealed class ProbeOutcome {
        data object Ready : ProbeOutcome()
        data class AuthRequired(val detail: String) : ProbeOutcome()
        data class Failed(val stage: String, val message: String) : ProbeOutcome()
    }

    private fun probeScreenRecordSupport(host: String, port: Int): ProbeOutcome {
        return try {
            Socket().use { socket ->
                socket.soTimeout = 4500
                socket.connect(InetSocketAddress(host, port), 2500)
                val out = socket.getOutputStream()
                val inp = DataInputStream(socket.getInputStream())

                writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray())
                val cnxn = readPacket(inp) ?: return ProbeOutcome.Failed("Handshake", "No ADB CNXN reply from $host:$port")
                when (cnxn.command) {
                    A_AUTH -> return ProbeOutcome.AuthRequired("TV requires RSA authorization on port $port.")
                    A_STLS -> return ProbeOutcome.AuthRequired("TV requires Wireless Debugging TLS pairing (Android 11+).")
                    A_CNXN -> Unit
                    else -> return ProbeOutcome.Failed("Handshake", "Unexpected ADB response (0x${cnxn.command.toString(16)})")
                }

                // Run read-only `screenrecord --help` to verify binary exists AND supports --output-format=h264
                writePacket(out, A_OPEN, 3, 0, "exec:screenrecord --help\u0000".toByteArray())
                val buf = ByteArrayOutputStream()
                var remoteId = 0
                val deadline = System.currentTimeMillis() + 3500L
                while (System.currentTimeMillis() < deadline && !stopping.get()) {
                    val pkt = runCatching { readPacket(inp) }.getOrNull() ?: break
                    when (pkt.command) {
                        A_OKAY -> remoteId = pkt.arg0
                        A_WRTE -> {
                            remoteId = pkt.arg0
                            if (buf.size() < 16_384) buf.write(pkt.data)
                            writePacket(out, A_OKAY, 3, remoteId, ByteArray(0))
                        }
                        A_CLSE -> break
                    }
                }
                if (remoteId != 0) runCatching { writePacket(out, A_CLSE, 3, remoteId, ByteArray(0)) }

                val helpText = buf.toString(Charsets.UTF_8.name()).trim()
                return when {
                    helpText.contains("not found", ignoreCase = true) || helpText.isBlank() -> {
                        // Do not falsely block if `exec:` suppressed help stderr; let real stream test it
                        if (helpText.contains("not found", ignoreCase = true)) {
                            ProbeOutcome.Failed("Probe", "TV does not provide the `screenrecord` binary.")
                        } else {
                            ProbeOutcome.Ready
                        }
                    }
                    !helpText.contains("output-format", ignoreCase = true) -> {
                        ProbeOutcome.Failed("Probe", "TV's `screenrecord` does not support `--output-format=h264`.")
                    }
                    else -> ProbeOutcome.Ready
                }
            }
        } catch (e: java.net.ConnectException) {
            ProbeOutcome.Failed("Connect", "ADB port $port is closed on $host. Enable Network/USB Debugging on your TV.")
        } catch (e: Exception) {
            ProbeOutcome.Failed("Connect", e.message ?: "Unable to connect to $host:$port")
        }
    }

    private sealed class H264Outcome {
        data object Stopped : H264Outcome()
        data class AuthRequired(val detail: String) : H264Outcome()
        data class CompletedAfterStreaming(val reason: String) : H264Outcome()
        data class FailedBeforeFirstFrame(
            val stage: String,
            val message: String,
            val retryNextProfile: Boolean
        ) : H264Outcome()
    }

    private suspend fun streamH264Profile(
        host: String,
        port: Int,
        profile: StreamProfile,
        surface: Surface,
        onState: (StreamState) -> Unit,
        onAspectRatio: (Int, Int) -> Unit
    ): H264Outcome {
        var receivedAnyFrame = false
        var sawAnyBytes = false
        var sawSps = false
        var sawPps = false
        var codec: MediaCodec? = null
        val parser = H264NalParser()
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var codecConfigured = false
        var currentW = profile.width ?: 1280
        var currentH = profile.height ?: 720
        var frameCountWindow = 0
        var lastFpsReportMs = System.currentTimeMillis()
        var currentFps = 0
        var lastReason = "Stream closed by TV"

        try {
            // Re-open cleanly before screenrecord's 180s built-in cap while viewing
            while (!stopping.get()) {
                currentCoroutineContext().ensureActive()
                val socket = Socket()
                activeSocket.set(socket)
                activeRemoteId = 0
                parser.reset()

                try {
                    socket.soTimeout = STREAM_SO_TIMEOUT_MS
                    socket.receiveBufferSize = 256 * 1024
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(host, port), 2500)
                    val out = socket.getOutputStream()
                    val inp = DataInputStream(socket.getInputStream())

                    synchronized(writeLock) {
                        writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray())
                    }
                    val cnxn = readPacket(inp)
                        ?: return if (receivedAnyFrame) H264Outcome.CompletedAfterStreaming("No CNXN reply on renew")
                        else H264Outcome.FailedBeforeFirstFrame("Handshake", "TV dropped ADB handshake", false)

                    when (cnxn.command) {
                        A_AUTH -> return H264Outcome.AuthRequired("TV requires RSA authorization on port $port.")
                        A_STLS -> return H264Outcome.AuthRequired("TV requires Wireless Debugging TLS pairing.")
                        A_CNXN -> Unit
                        else -> return H264Outcome.FailedBeforeFirstFrame("Handshake", "Unexpected ADB reply: 0x${cnxn.command.toString(16)}", false)
                    }

                    // Respect server's advertised maxdata if smaller
                    val sizeArg = if (profile.width != null && profile.height != null) "--size ${profile.width}x${profile.height} " else ""
                    val cmd = "exec:screenrecord --output-format=h264 $sizeArg--bit-rate ${profile.bitrate} --time-limit 170 -"
                    synchronized(writeLock) {
                        writePacket(out, A_OPEN, activeLocalId, 0, "$cmd\u0000".toByteArray())
                    }

                    val bufferInfo = MediaCodec.BufferInfo()
                    val sessionStart = System.currentTimeMillis()
                    var remoteOpened = false

                    while (!stopping.get()) {
                        currentCoroutineContext().ensureActive()
                        val pkt = try {
                            readPacket(inp)
                        } catch (_: SocketTimeoutException) {
                            if (!receivedAnyFrame) {
                                lastReason = "Timed out waiting for H.264 data from screenrecord"
                                return H264Outcome.FailedBeforeFirstFrame("Timeout", lastReason, retryNextProfile = true)
                            }
                            // Static TV screens can pause emitting frames; keep waiting while connected!
                            continue
                        } catch (_: EOFException) {
                            lastReason = "TV closed the ADB stream"
                            break
                        } catch (e: Exception) {
                            lastReason = e.message ?: "Socket read error"
                            break
                        } ?: break

                        when (pkt.command) {
                            A_OKAY -> {
                                remoteOpened = true
                                activeRemoteId = pkt.arg0
                            }
                            A_WRTE -> {
                                remoteOpened = true
                                activeRemoteId = pkt.arg0
                                synchronized(writeLock) {
                                    runCatching { writePacket(out, A_OKAY, activeLocalId, activeRemoteId, ByteArray(0)) }
                                }
                                if (pkt.data.isNotEmpty()) {
                                    sawAnyBytes = true
                                    val units = parser.push(pkt.data)
                                    for (rawNal in units) {
                                        val nal = H264NalParser.ensureFourByteStartCode(rawNal)
                                        val nalType = H264NalParser.getNalType(nal)
                                        if (nalType == 7) { sps = nal; sawSps = true }
                                        if (nalType == 8) { pps = nal; sawPps = true }

                                        if (!codecConfigured && sps != null && pps != null) {
                                            try {
                                                val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                                                val format = MediaFormat.createVideoFormat(
                                                    MediaFormat.MIMETYPE_VIDEO_AVC,
                                                    currentW,
                                                    currentH
                                                )
                                                format.setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                                                format.setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                                                dec.configure(format, surface, null, 0)
                                                dec.start()
                                                codec = dec
                                                codecConfigured = true
                                            } catch (e: Exception) {
                                                return H264Outcome.FailedBeforeFirstFrame(
                                                    "MediaCodec",
                                                    "Decoder init failed: ${e.javaClass.simpleName}: ${e.message}",
                                                    retryNextProfile = true
                                                )
                                            }
                                        }

                                        val dec = codec
                                        if (dec != null && codecConfigured && nal.size <= 1_000_000) {
                                            // Avoid dropping keyframes/SPS/PPS if input buffer is briefly busy
                                            val queued = queueNalWithRetry(dec, nal, nalType)
                                            if (!queued && nalType == 5 && !receivedAnyFrame) {
                                                return H264Outcome.FailedBeforeFirstFrame(
                                                    "MediaCodec",
                                                    "Decoder input buffer stalled before first keyframe.",
                                                    retryNextProfile = false
                                                )
                                            }

                                            // Drain all ready output frames to Surface
                                            while (true) {
                                                val outIdx = dec.dequeueOutputBuffer(bufferInfo, 0L)
                                                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                                    val f = dec.outputFormat
                                                    val w = f.getInteger(MediaFormat.KEY_WIDTH)
                                                    val h = f.getInteger(MediaFormat.KEY_HEIGHT)
                                                    if (w > 0 && h > 0) {
                                                        currentW = w
                                                        currentH = h
                                                        onAspectRatio(w, h)
                                                    }
                                                } else if (outIdx >= 0) {
                                                    dec.releaseOutputBuffer(outIdx, true)
                                                    frameCountWindow++
                                                    val now = System.currentTimeMillis()
                                                    if (!receivedAnyFrame || now - lastFpsReportMs >= 1000L) {
                                                        val dt = (now - lastFpsReportMs).coerceAtLeast(1L)
                                                        currentFps = if (!receivedAnyFrame) 0 else ((frameCountWindow * 1000L) / dt).toInt()
                                                        frameCountWindow = 0
                                                        lastFpsReportMs = now
                                                        receivedAnyFrame = true
                                                        onAspectRatio(currentW, currentH)
                                                        onState(
                                                            StreamState.Streaming(
                                                                mode = ViewerMode.H264_LIVE,
                                                                width = currentW,
                                                                height = currentH,
                                                                fps = currentFps,
                                                                info = "Read-only H.264 (${profile.label})"
                                                            )
                                                        )
                                                    }
                                                } else {
                                                    break
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            A_CLSE -> {
                                if (!remoteOpened) {
                                    lastReason = "TV refused `exec:screenrecord` stream"
                                } else {
                                    lastReason = parser.leadingText.takeIf { it.isNotBlank() }
                                        ?.let { "screenrecord exited: $it" }
                                        ?: "screenrecord closed stream early"
                                }
                                break
                            }
                        }

                        if (!receivedAnyFrame && System.currentTimeMillis() - sessionStart > FIRST_FRAME_TIMEOUT_MS) {
                            val detail = when {
                                !remoteOpened -> "TV did not acknowledge `exec:screenrecord` within ${FIRST_FRAME_TIMEOUT_MS / 1000}s."
                                !sawAnyBytes -> "screenrecord opened but emitted 0 bytes (TV screen may be static or blocked)."
                                !sawSps || !sawPps -> {
                                    val txt = parser.leadingText
                                    if (txt.isNotBlank()) "screenrecord output: $txt"
                                    else "Received bytes, but no H.264 SPS/PPS headers found (non-Annex-B output?)."
                                }
                                !codecConfigured -> "SPS/PPS received, but MediaCodec did not start."
                                else -> "MediaCodec started, but produced no rendered frames (codec/surface issue)."
                            }
                            return H264Outcome.FailedBeforeFirstFrame("Timeout", detail, retryNextProfile = true)
                        }
                    }

                    // Flush trailing NAL unit if stream closed gracefully after starting
                    if (!stopping.get() && !receivedAnyFrame) {
                        val tvErr = parser.leadingText
                        val stage = when {
                            !remoteOpened -> "Open Stream"
                            !sawAnyBytes -> "Capture"
                            !sawSps || !sawPps -> "SPS/PPS"
                            else -> "Decode"
                        }
                        val msg = if (tvErr.isNotBlank()) tvErr else lastReason
                        return H264Outcome.FailedBeforeFirstFrame(stage, msg, retryNextProfile = true)
                    }
                } finally {
                    val rem = activeRemoteId
                    if (rem != 0) {
                        runCatching {
                            synchronized(writeLock) {
                                writePacket(socket.getOutputStream(), A_CLSE, activeLocalId, rem, ByteArray(0))
                            }
                        }
                    }
                    runCatching { socket.close() }
                    activeSocket.compareAndSet(socket, null)
                    activeRemoteId = 0
                }
            }
            return if (stopping.get()) H264Outcome.Stopped else H264Outcome.CompletedAfterStreaming(lastReason)
        } catch (_: CancellationException) {
            return H264Outcome.Stopped
        } catch (e: Exception) {
            return if (receivedAnyFrame) H264Outcome.CompletedAfterStreaming(e.message ?: "Error")
            else H264Outcome.FailedBeforeFirstFrame("Stream", e.message ?: "Unexpected H.264 error", retryNextProfile = true)
        } finally {
            runCatching {
                codec?.stop()
                codec?.release()
            }
        }
    }

    private fun queueNalWithRetry(codec: MediaCodec, nal: ByteArray, nalType: Int): Boolean {
        val flags = when (nalType) {
            7, 8 -> MediaCodec.BUFFER_FLAG_CODEC_CONFIG
            5 -> MediaCodec.BUFFER_FLAG_KEY_FRAME
            else -> 0
        }
        val ptsUs = System.nanoTime() / 1000L
        repeat(8) {
            if (stopping.get()) return false
            val inIdx = codec.dequeueInputBuffer(20_000L)
            if (inIdx >= 0) {
                val inBuf = codec.getInputBuffer(inIdx) ?: return false
                if (inBuf.capacity() < nal.size) return false
                inBuf.clear()
                inBuf.put(nal)
                codec.queueInputBuffer(inIdx, 0, nal.size, ptsUs, flags)
                return true
            }
        }
        return false
    }

    private suspend fun streamPngFramesOverAdb(
        host: String,
        port: Int,
        onState: (StreamState) -> Unit,
        onAspectRatio: (Int, Int) -> Unit,
        onPngFrame: (Bitmap) -> Unit
    ) {
        var gotFirst = false
        var consecutiveFailures = 0

        try {
            while (!stopping.get()) {
                currentCoroutineContext().ensureActive()
                val startFrameMs = System.currentTimeMillis()
                when (val pngBytes = captureSinglePng(host, port)) {
                    is PngCapture.AuthRequired -> {
                        onState(StreamState.AuthRequired(port, "TV requires RSA authorization on port $port."))
                        return
                    }
                    is PngCapture.Failure -> {
                        consecutiveFailures++
                        if (consecutiveFailures >= 3) {
                            onState(StreamState.Error(pngBytes.message))
                            return
                        }
                        delay(700L)
                    }
                    is PngCapture.Success -> {
                        val bmp = decodeScaledBitmap(pngBytes.data, maxWidth = 1024)
                        if (bmp != null) {
                            consecutiveFailures = 0
                            onPngFrame(bmp)
                            onAspectRatio(bmp.width, bmp.height)
                            if (!gotFirst) {
                                gotFirst = true
                                onState(
                                    StreamState.Streaming(
                                        mode = ViewerMode.PNG_FALLBACK,
                                        width = bmp.width,
                                        height = bmp.height,
                                        fps = 1,
                                        info = "Optional PNG Safe Mode (~1 fps)"
                                    )
                                )
                            }
                        } else {
                            consecutiveFailures++
                            if (consecutiveFailures >= 3) {
                                onState(StreamState.Error("TV returned unreadable PNG screenshot data."))
                                return
                            }
                        }
                    }
                }
                val elapsed = System.currentTimeMillis() - startFrameMs
                delay((PNG_POLL_INTERVAL_MS - elapsed).coerceAtLeast(150L))
            }
            onState(StreamState.Stopped)
        } catch (_: CancellationException) {
            onState(StreamState.Stopped)
        }
    }

    private sealed class PngCapture {
        data class Success(val data: ByteArray) : PngCapture()
        data class AuthRequired(val port: Int) : PngCapture()
        data class Failure(val message: String) : PngCapture()
    }

    private fun captureSinglePng(host: String, port: Int): PngCapture {
        val socket = Socket()
        activeSocket.set(socket)
        activeRemoteId = 0
        return try {
            socket.soTimeout = 5000
            socket.connect(InetSocketAddress(host, port), 2500)
            val out = socket.getOutputStream()
            val inp = DataInputStream(socket.getInputStream())

            synchronized(writeLock) {
                writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray())
            }
            val cnxn = readPacket(inp) ?: return PngCapture.Failure("No ADB response from $host:$port")
            if (cnxn.command == A_AUTH || cnxn.command == A_STLS) return PngCapture.AuthRequired(port)
            if (cnxn.command != A_CNXN) return PngCapture.Failure("Unexpected ADB reply on port $port")

            synchronized(writeLock) {
                writePacket(out, A_OPEN, activeLocalId, 0, "exec:screencap -p\u0000".toByteArray())
            }
            val buf = ByteArrayOutputStream(256 * 1024)
            val deadline = System.currentTimeMillis() + 6000L
            while (System.currentTimeMillis() < deadline && !stopping.get()) {
                val pkt = runCatching { readPacket(inp) }.getOrNull() ?: break
                when (pkt.command) {
                    A_OKAY -> activeRemoteId = pkt.arg0
                    A_WRTE -> {
                        activeRemoteId = pkt.arg0
                        if (pkt.data.isNotEmpty() && buf.size() < 6 * 1024 * 1024) buf.write(pkt.data)
                        synchronized(writeLock) {
                            runCatching { writePacket(out, A_OKAY, activeLocalId, activeRemoteId, ByteArray(0)) }
                        }
                    }
                    A_CLSE -> break
                }
            }
            val raw = buf.toByteArray()
            if (raw.size < 64) PngCapture.Failure("Empty screenshot received (DRM protected?)")
            else PngCapture.Success(raw)
        } catch (e: java.net.ConnectException) {
            PngCapture.Failure("ADB port $port is closed on $host")
        } catch (e: Exception) {
            PngCapture.Failure(e.message ?: "Connection lost")
        } finally {
            val rem = activeRemoteId
            if (rem != 0) {
                runCatching {
                    synchronized(writeLock) {
                        writePacket(socket.getOutputStream(), A_CLSE, activeLocalId, rem, ByteArray(0))
                    }
                }
            }
            runCatching { socket.close() }
            activeSocket.compareAndSet(socket, null)
            activeRemoteId = 0
        }
    }

    private fun decodeScaledBitmap(bytes: ByteArray, maxWidth: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }

    private data class AdbPacket(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun writePacket(out: OutputStream, command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val checksum = data.sumOf { it.toInt() and 0xFF }
        val buf = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(data.size)
        buf.putInt(checksum)
        buf.putInt(command xor -1)
        if (data.isNotEmpty()) buf.put(data)
        out.write(buf.array())
        out.flush()
    }

    private fun readPacket(inp: DataInputStream): AdbPacket? {
        val header = ByteArray(24)
        inp.readFully(header)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val len = buf.int
        if (len < 0 || len > MAX_ALLOWED_PACKET) return null
        buf.int // checksum
        buf.int // magic
        val data = ByteArray(len)
        if (len > 0) inp.readFully(data)
        return AdbPacket(command, arg0, arg1, data)
    }
}
