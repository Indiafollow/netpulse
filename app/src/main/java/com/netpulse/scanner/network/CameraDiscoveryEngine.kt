package com.netpulse.scanner.network

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.netpulse.scanner.data.CameraPreset
import com.netpulse.scanner.data.CameraStreamProtocol
import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.IpCamera
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.NetworkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object CameraDiscoveryEngine {

    private val cameraProbePorts = intArrayOf(554, 8554, 8000, 37777, 34567, 8080, 8081, 4747, 81)

    // Most common RTSP stream paths across Indian & global CCTV/ONVIF cameras
    val commonRtspPaths: List<Pair<String, Boolean>> = listOf(
        "/Streaming/Channels/101" to false, // Hikvision main
        "/Streaming/Channels/102" to true,  // Hikvision sub (often H.264)
        "/cam/realmonitor?channel=1&subtype=0" to false, // Dahua / CP Plus main
        "/cam/realmonitor?channel=1&subtype=1" to true,  // Dahua / CP Plus sub
        "/stream1" to false,                // TP-Link Tapo / generic
        "/stream2" to true,
        "/onvif1" to false,                 // V380 / Xiongmai / generic ONVIF
        "/onvif2" to true,
        "/live/ch00_0" to false,            // V380 / Qsee / Imou
        "/live/ch00_1" to true,
        "/h264/ch1/main/av_stream" to false,
        "/h264/ch1/sub/av_stream" to true,
        "/h264_stream" to false,            // EZVIZ
        "/11" to false,                     // Yoosee / generic
        "/12" to true,
        "/ch0_0.264" to false,
        "/ch0_1.264" to true,
        "/live/0/MAIN" to false,
        "/live/0/SUB" to true,
        "/videoMain" to false,
        "/videoSub" to true,
        "/" to false
    )

    data class RtspProbeReport(
        val reachable: Boolean,
        val mainUrl: String? = null,
        val subUrl: String? = null,
        val authRequired: Boolean = false,
        val videoCodec: String? = null,
        val audioCodec: String? = null,
        val summary: String
    )

    suspend fun discoverLocalCameras(
        context: Context,
        networkInfo: NetworkInfo,
        knownDevices: List<NetworkDevice>,
        existingCameras: List<IpCamera>,
        onStatus: (String) -> Unit
    ): List<IpCamera> = withContext(Dispatchers.IO) {
        if (!networkInfo.isConnected || networkInfo.localIp.isBlank()) return@withContext emptyList()

        val found = ConcurrentHashMap<String, IpCamera>()
        val existingByIp = existingCameras.associateBy { it.ip }
        val deviceByIp = knownDevices.associateBy { it.ip }

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = runCatching {
            wm.createMulticastLock("netpulse_onvif").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            // 1. ONVIF WS-Discovery multicast + GetStreamUri SOAP probe!
            onStatus("Sending ONVIF WS-Discovery probe...")
            val onvifHits = discoverOnvifDevices()
            onvifHits.forEach { (ip, meta) ->
                val prev = existingByIp[ip]
                val d = deviceByIp[ip]
                val brand = meta.manufacturer ?: d?.vendor ?: VendorDatabase.inferVendorFromText(meta.name, meta.hardware, d?.httpTitle)
                if (prev != null) {
                    found[ip] = prev.copy(isOnline = true, lastSeenMs = System.currentTimeMillis())
                    return@forEach
                }

                // Try real ONVIF GetStreamUri first
                var exactMain: String? = null
                var exactSub: String? = null
                if (!meta.xAddr.isNullOrBlank()) {
                    onStatus("Querying ONVIF stream URL from $ip...")
                    val onvifUris = queryOnvifStreamUris(meta.xAddr, null, null)
                    exactMain = onvifUris.firstOrNull()
                    exactSub = onvifUris.getOrNull(1)
                }

                // Fallback: real RTSP DESCRIBE path probe
                if (exactMain == null) {
                    val probe = probeRtspPaths(ip, 554, null, null)
                    exactMain = probe.mainUrl
                    exactSub = probe.subUrl
                }

                val preset = guessPreset(brand, listOf(554), meta.name)
                val base = buildCameraFromPreset(
                    ip = ip,
                    name = meta.name?.takeIf { it.isNotBlank() } ?: "${brand ?: "ONVIF"} Camera",
                    preset = preset,
                    vendor = brand,
                    model = meta.hardware,
                    port = 554
                )
                found[ip] = base.copy(
                    streamUrl = exactMain ?: base.streamUrl,
                    subStreamUrl = exactSub ?: base.subStreamUrl
                )
            }

            // 2. Probe CCTV & IP Webcam ports on subnet hosts
            val prefix = networkInfo.localIp.substringBeforeLast(".")
            val targetIps = (knownDevices.filter { it.isOnline && !it.isThisDevice && !it.isGateway }.map { it.ip } +
                (1..254).map { "$prefix.$it" }.filter { it != networkInfo.localIp && it != networkInfo.gatewayIp })
                .distinct()

            onStatus("Probing RTSP, IP Webcam & CCTV ports...")
            val sem = Semaphore(64)
            coroutineScope {
                targetIps.map { ip ->
                    async {
                        sem.withPermit {
                            val open = mutableListOf<Int>()
                            for (p in cameraProbePorts) {
                                val openOk = runCatching {
                                    Socket().use { it.connect(InetSocketAddress(ip, p), 240) }
                                    true
                                }.getOrDefault(false)
                                if (openOk) open.add(p)
                            }
                            if (open.isEmpty()) return@withPermit

                            val prev = existingByIp[ip]
                            if (prev != null) {
                                found[ip] = prev.copy(isOnline = true, lastSeenMs = System.currentTimeMillis())
                                return@withPermit
                            }
                            if (found.containsKey(ip)) return@withPermit

                            val d = deviceByIp[ip]
                            if (8080 in open && isAndroidIpWebcam(ip, 8080)) {
                                found[ip] = IpCamera(
                                    id = "cam_$ip",
                                    name = d?.displayName?.takeIf { it != ip } ?: "IP Webcam ($ip)",
                                    group = "Webcams",
                                    ip = ip,
                                    port = 8080,
                                    streamUrl = "http://$ip:8080/video",
                                    audioUrl = "http://$ip:8080/audio.wav",
                                    snapshotUrl = "http://$ip:8080/shot.jpg",
                                    protocol = CameraStreamProtocol.MJPEG,
                                    preset = CameraPreset.IP_WEBCAM,
                                    vendor = "IP Webcam",
                                    isOnline = true,
                                    autoDiscovered = true,
                                    hasAudio = true
                                )
                                return@withPermit
                            }

                            if (4747 in open) {
                                found[ip] = IpCamera(
                                    id = "cam_$ip",
                                    name = "DroidCam ($ip)",
                                    group = "Webcams",
                                    ip = ip,
                                    port = 4747,
                                    streamUrl = "http://$ip:4747/video",
                                    protocol = CameraStreamProtocol.MJPEG,
                                    preset = CameraPreset.DROIDCAM,
                                    vendor = "DroidCam",
                                    isOnline = true,
                                    autoDiscovered = true,
                                    hasAudio = false
                                )
                                return@withPermit
                            }

                            if (81 in open && isMjpegEndpoint("http://$ip:81/stream")) {
                                found[ip] = IpCamera(
                                    id = "cam_$ip",
                                    name = "ESP32-CAM ($ip)",
                                    group = "IoT Cams",
                                    ip = ip,
                                    port = 81,
                                    streamUrl = "http://$ip:81/stream",
                                    protocol = CameraStreamProtocol.MJPEG,
                                    preset = CameraPreset.ESP32_CAM,
                                    vendor = "Espressif",
                                    isOnline = true,
                                    autoDiscovered = true,
                                    hasAudio = false
                                )
                                return@withPermit
                            }

                            if (8081 in open && isMjpegEndpoint("http://$ip:8081/")) {
                                found[ip] = IpCamera(
                                    id = "cam_$ip",
                                    name = "Web Camera ($ip)",
                                    group = "Webcams",
                                    ip = ip,
                                    port = 8081,
                                    streamUrl = "http://$ip:8081/",
                                    protocol = CameraStreamProtocol.MJPEG,
                                    preset = CameraPreset.CUSTOM,
                                    isOnline = true,
                                    autoDiscovered = true,
                                    hasAudio = false
                                )
                                return@withPermit
                            }

                            val isCctv = (554 in open) || (8554 in open) || (37777 in open) || (34567 in open) ||
                                (8000 in open && (d?.effectiveCategory == DeviceCategory.CAMERA || d?.vendor in setOf("Hikvision", "EZVIZ")))
                            if (isCctv) {
                                val rtspPort = if (554 in open) 554 else if (8554 in open) 8554 else 554
                                val brand = d?.vendor
                                    ?: if (37777 in open) "CP Plus / Dahua" else if (8000 in open) "Hikvision" else null
                                val preset = guessPreset(brand, open, d?.httpTitle)
                                val probe = probeRtspPaths(ip, rtspPort, null, null)
                                val label = when {
                                    !d?.customName.isNullOrBlank() -> d!!.customName!!
                                    !brand.isNullOrBlank() -> "$brand Camera"
                                    else -> "CCTV Camera (${ip.substringAfterLast('.')})"
                                }
                                val base = buildCameraFromPreset(
                                    ip = ip,
                                    name = label,
                                    preset = preset,
                                    vendor = brand,
                                    model = d?.ssdpModel,
                                    port = rtspPort
                                )
                                found[ip] = base.copy(
                                    streamUrl = probe.mainUrl ?: base.streamUrl,
                                    subStreamUrl = probe.subUrl ?: base.subStreamUrl
                                )
                            }
                        }
                    }
                }.awaitAll()
            }

            knownDevices.filter { it.effectiveCategory == DeviceCategory.CAMERA && it.isOnline }.forEach { d ->
                if (!found.containsKey(d.ip)) {
                    val prev = existingByIp[d.ip]
                    val preset = guessPreset(d.vendor, d.openPorts.map { it.port }, d.httpTitle)
                    found[d.ip] = prev ?: buildCameraFromPreset(
                        ip = d.ip,
                        name = d.displayName,
                        preset = preset,
                        vendor = d.vendor,
                        model = d.ssdpModel,
                        port = 554
                    )
                }
            }

            onStatus("Found ${found.size} camera${if (found.size == 1) "" else "s"} on Wi-Fi")
            found.values.sortedBy { it.name.lowercase() }
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    /**
     * Real RTSP DESCRIBE probe across common CCTV/ONVIF paths.
     * Detects exact working URL, HTTP/RTSP 401 auth requirement, and SDP video/audio codecs.
     */
    suspend fun probeRtspPaths(
        ip: String,
        port: Int = 554,
        username: String? = null,
        password: String? = null
    ): RtspProbeReport = withContext(Dispatchers.IO) {
        val portOk = runCatching {
            Socket().use { it.connect(InetSocketAddress(ip, port.coerceIn(1, 65535)), 1200) }
            true
        }.getOrDefault(false)
        if (!portOk) {
            return@withContext RtspProbeReport(false, summary = "RTSP port $port is closed on $ip")
        }

        var workingMain: String? = null
        var workingSub: String? = null
        var sawAuth = false
        var vCodec: String? = null
        var aCodec: String? = null

        for ((path, isSub) in commonRtspPaths) {
            val url = "rtsp://$ip:$port$path"
            val resp = sendRtspDescribe(ip, port, url, username, password)
            if (resp.statusCode == 200) {
                if (!isSub && workingMain == null) {
                    workingMain = url
                    vCodec = resp.videoCodec
                    aCodec = resp.audioCodec
                } else if (isSub && workingSub == null) {
                    workingSub = url
                } else if (workingMain == null) {
                    workingMain = url
                    vCodec = resp.videoCodec
                    aCodec = resp.audioCodec
                }
                if (workingMain != null && workingSub != null) break
            } else if (resp.statusCode == 401) {
                sawAuth = true
                // Still remember first path that responded 401 (means path likely exists, just needs credentials!)
                if (workingMain == null && path != "/") workingMain = url
                break
            }
        }

        val summary = when {
            sawAuth -> "Auth required (RTSP 401) on ${workingMain ?: "rtsp://$ip:$port/"} — enter camera username & password in Edit."
            workingMain != null -> "Found live path: $workingMain${vCodec?.let { " ($it)" } ?: ""}"
            else -> "RTSP port $port open, but no standard path answered 200 OK. Enter exact URL in Edit."
        }
        RtspProbeReport(
            reachable = true,
            mainUrl = workingMain,
            subUrl = workingSub,
            authRequired = sawAuth,
            videoCodec = vCodec,
            audioCodec = aCodec,
            summary = summary
        )
    }

    data class RtspDescribeResult(
        val statusCode: Int,
        val statusLine: String,
        val videoCodec: String? = null,
        val audioCodec: String? = null
    )

    suspend fun inspectSingleRtspUrl(camera: IpCamera, useSubStream: Boolean = false): RtspDescribeResult =
        withContext(Dispatchers.IO) {
            val cleanUrl = stripUrlCredentials(
                if (useSubStream && !camera.subStreamUrl.isNullOrBlank()) camera.subStreamUrl else camera.streamUrl
            )
            sendRtspDescribe(camera.ip, camera.port.coerceIn(1, 65535), cleanUrl, camera.username, camera.password)
        }

    fun stripUrlCredentials(url: String): String {
        val schemeIdx = url.indexOf("://")
        val atIdx = url.indexOf("@")
        return if (schemeIdx > 0 && atIdx > schemeIdx) {
            val slashAfterScheme = url.indexOf("/", schemeIdx + 3)
            if (slashAfterScheme == -1 || atIdx < slashAfterScheme) {
                url.substring(0, schemeIdx + 3) + url.substring(atIdx + 1)
            } else url
        } else url
    }

    private fun sendRtspDescribe(
        ip: String,
        port: Int,
        url: String,
        username: String?,
        password: String?
    ): RtspDescribeResult {
        return try {
            Socket().use { socket ->
                socket.soTimeout = 1600
                socket.connect(InetSocketAddress(ip, port), 1200)
                val authHeader = if (!username.isNullOrBlank()) {
                    val token = Base64.encodeToString("$username:${password.orEmpty()}".toByteArray(), Base64.NO_WRAP)
                    "Authorization: Basic $token\r\n"
                } else ""
                val req = "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nAccept: application/sdp\r\n${authHeader}User-Agent: NetPulse/4.0\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray())
                val buf = ByteArray(4096)
                val read = socket.getInputStream().read(buf)
                if (read <= 0) return RtspDescribeResult(0, "No response")
                val text = String(buf, 0, read)
                val firstLine = text.lineSequence().firstOrNull().orEmpty()
                val code = Regex("RTSP/1\\.\\d\\s+(\\d{3})").find(firstLine)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val vCodec = Regex("a=rtpmap:\\d+\\s+(H265|H264|HEVC|JPEG|MP4V-ES)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.uppercase()
                val aCodec = Regex("a=rtpmap:\\d+\\s+(PCMA|PCMU|MPEG4-GENERIC|AAC|opus)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.uppercase()
                RtspDescribeResult(code, firstLine, vCodec, aCodec)
            }
        } catch (e: Exception) {
            RtspDescribeResult(-1, e.message ?: "Connection failed")
        }
    }

    private fun queryOnvifStreamUris(xAddr: String, user: String?, pass: String?): List<String> {
        val uris = mutableListOf<String>()
        runCatching {
            val profilesBody = """
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
                  <s:Body><GetProfiles xmlns="http://www.onvif.org/ver10/media/wsdl"/></s:Body>
                </s:Envelope>
            """.trimIndent()
            val profResp = postSoap(xAddr, profilesBody) ?: return emptyList()
            val tokens = Regex("token=\"([^\"]+)\"").findAll(profResp)
                .map { it.groupValues[1] }
                .distinct()
                .take(2)
                .toList()
            for (token in tokens) {
                val uriBody = """
                    <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
                      <s:Body>
                        <GetStreamUri xmlns="http://www.onvif.org/ver10/media/wsdl">
                          <StreamSetup><Stream xmlns="http://www.onvif.org/ver10/schema">RTP-Unicast</Stream><Transport xmlns="http://www.onvif.org/ver10/schema"><Protocol>RTSP</Protocol></Transport></StreamSetup>
                          <ProfileToken>$token</ProfileToken>
                        </GetStreamUri>
                      </s:Body>
                    </s:Envelope>
                """.trimIndent()
                val uriResp = postSoap(xAddr, uriBody) ?: continue
                val uri = Regex("<[^>]*Uri[^>]*>(rtsp://[^<]+)</[^>]*Uri>", RegexOption.IGNORE_CASE)
                    .find(uriResp)?.groupValues?.getOrNull(1)
                    ?.replace("&amp;", "&")
                    ?.trim()
                if (!uri.isNullOrBlank()) uris.add(uri)
            }
        }
        return uris.distinct()
    }

    private fun postSoap(urlStr: String, body: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1500
                readTimeout = 1800
                setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = if (code in 200..299) conn.inputStream.bufferedReader().readText() else null
            conn.disconnect()
            text
        }.getOrNull()
    }

    private data class OnvifMeta(
        val name: String? = null,
        val manufacturer: String? = null,
        val hardware: String? = null,
        val xAddr: String? = null
    )

    private fun discoverOnvifDevices(): Map<String, OnvifMeta> {
        val result = mutableMapOf<String, OnvifMeta>()
        val probeId = UUID.randomUUID().toString()
        val soap = """
            <?xml version="1.0" encoding="UTF-8"?>
            <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
              xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
              xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
              xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
              <e:Header>
                <w:MessageID>uuid:$probeId</w:MessageID>
                <w:To>urn:schemas-xmlsoap-org:ws:2005:04/discovery</w:To>
                <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
              </e:Header>
              <e:Body>
                <d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe>
              </e:Body>
            </e:Envelope>
        """.trimIndent().toByteArray()

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 700
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { socket.send(DatagramPacket(soap, soap.size, group, 3702)) }
                val deadline = System.currentTimeMillis() + 2600L
                val buf = ByteArray(8192)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val ip = packet.address.hostAddress ?: continue
                        val xml = String(packet.data, 0, packet.length)
                        val scopes = Regex("<[^>]*Scopes[^>]*>(.*?)</[^>]*Scopes>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            .find(xml)?.groupValues?.getOrNull(1).orEmpty()
                        val xAddr = Regex("<[^>]*XAddrs[^>]*>([^<\\s]+)", RegexOption.IGNORE_CASE)
                            .find(xml)?.groupValues?.getOrNull(1)?.trim()
                        val name = Regex("onvif://www\\.onvif\\.org/name/([^\\s<]+)", RegexOption.IGNORE_CASE)
                            .find(scopes)?.groupValues?.getOrNull(1)?.replace("%20", " ")
                        val hardware = Regex("onvif://www\\.onvif\\.org/hardware/([^\\s<]+)", RegexOption.IGNORE_CASE)
                            .find(scopes)?.groupValues?.getOrNull(1)?.replace("%20", " ")
                        val mfg = VendorDatabase.inferVendorFromText(name, hardware, scopes)
                        result[ip] = OnvifMeta(name, mfg, hardware, xAddr)
                    } catch (_: java.net.SocketTimeoutException) {
                    }
                }
            }
        }
        return result
    }

    private fun isAndroidIpWebcam(ip: String, port: Int): Boolean {
        return runCatching {
            val conn = (URL("http://$ip:$port/status.json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
            }
            val code = conn.responseCode
            val text = if (code in 200..299) conn.inputStream.bufferedReader().readText().take(800) else ""
            conn.disconnect()
            code == 200 && (text.contains("video_connections") || text.contains("curvals") || text.contains("video_status"))
        }.getOrDefault(false)
    }

    private fun isMjpegEndpoint(urlStr: String): Boolean {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
            }
            val ct = conn.contentType?.lowercase().orEmpty()
            conn.disconnect()
            ct.contains("multipart") || ct.contains("x-mixed-replace") || ct.contains("image/jpeg")
        }.getOrDefault(false)
    }

    private fun guessPreset(brand: String?, openPorts: List<Int>, httpTitle: String?): CameraPreset {
        val text = "${brand.orEmpty()} ${httpTitle.orEmpty()}".lowercase()
        return when {
            text.contains("hikvision") || 8000 in openPorts -> CameraPreset.HIKVISION
            text.contains("cp plus") || text.contains("dahua") || 37777 in openPorts -> CameraPreset.DAHUA_CPPLUS
            text.contains("tapo") -> CameraPreset.TPLINK_TAPO
            text.contains("ezviz") -> CameraPreset.EZVIZ
            text.contains("esp32") -> CameraPreset.ESP32_CAM
            text.contains("droidcam") -> CameraPreset.DROIDCAM
            else -> CameraPreset.GENERIC_RTSP
        }
    }

    fun buildCameraFromPreset(
        ip: String,
        name: String,
        preset: CameraPreset,
        vendor: String? = null,
        model: String? = null,
        port: Int = preset.defaultPort,
        group: String = "Home",
        username: String? = null,
        password: String? = null
    ): IpCamera {
        val scheme = if (preset.protocol == CameraStreamProtocol.RTSP) "rtsp" else "http"
        val streamUrl = "$scheme://$ip:$port${preset.pathTemplate}"
        val subUrl = preset.subPathTemplate?.let { "$scheme://$ip:$port$it" }
        val audioUrl = preset.audioPathTemplate?.let { "http://$ip:$port$it" }
        val snapUrl = if (preset == CameraPreset.IP_WEBCAM) "http://$ip:$port/shot.jpg" else null
        return IpCamera(
            id = "cam_${ip}_$port",
            name = name,
            group = group,
            ip = ip,
            port = port,
            streamUrl = streamUrl,
            subStreamUrl = subUrl,
            audioUrl = audioUrl,
            snapshotUrl = snapUrl,
            username = username?.takeIf { it.isNotBlank() },
            password = password?.takeIf { it.isNotBlank() },
            protocol = preset.protocol,
            preset = preset,
            vendor = vendor,
            model = model,
            isOnline = true,
            autoDiscovered = true,
            hasAudio = preset.protocol == CameraStreamProtocol.RTSP || audioUrl != null
        )
    }

    suspend fun testStreamReachability(camera: IpCamera): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val url = stripUrlCredentials(camera.streamUrl)
            if (url.startsWith("rtsp://", true)) {
                val desc = sendRtspDescribe(camera.ip, camera.port.coerceIn(1, 65535), url, camera.username, camera.password)
                return@withContext when (desc.statusCode) {
                    200 -> true to "RTSP 200 OK${desc.videoCodec?.let { " · Video: $it" } ?: ""}${desc.audioCodec?.let { " · Audio: $it" } ?: ""}"
                    401 -> false to "RTSP 401 — Password required or wrong login"
                    404 -> false to "RTSP 404 — Wrong stream path! Tap Auto-Find Path"
                    0, -1 -> false to desc.statusLine
                    else -> false to "RTSP ${desc.statusCode} (${desc.statusLine})"
                }
            } else {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 2000
                    if (!camera.username.isNullOrBlank()) {
                        val token = Base64.encodeToString("${camera.username}:${camera.password.orEmpty()}".toByteArray(), Base64.NO_WRAP)
                        setRequestProperty("Authorization", "Basic $token")
                    }
                }
                val code = conn.responseCode
                val ct = conn.contentType.orEmpty()
                conn.disconnect()
                when {
                    code in 200..299 -> true to "HTTP $code OK ($ct)"
                    code == 401 -> false to "Auth required (check username & password)"
                    else -> false to "HTTP $code"
                }
            }
        } catch (e: Exception) {
            false to (e.message ?: "Connection failed")
        }
    }

    suspend fun saveSnapshotToGallery(context: Context, bitmap: Bitmap, cameraName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = cameraName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val fileName = "NetPulse_${safeName}_$stamp.jpg"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NetPulse")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create MediaStore entry")
                    resolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    } ?: error("Could not open output stream")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Saved to Pictures/NetPulse/$fileName"
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "NetPulse"
                    ).apply { mkdirs() }
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    "Saved to ${file.absolutePath}"
                }
            }
        }
}
