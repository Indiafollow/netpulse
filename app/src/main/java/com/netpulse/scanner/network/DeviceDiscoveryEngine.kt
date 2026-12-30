package com.netpulse.scanner.network

import android.content.Context
import android.net.wifi.WifiManager
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.NetworkInfo
import com.netpulse.scanner.data.OpenPort
import com.netpulse.scanner.data.ScanSpeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.system.measureTimeMillis

class DeviceDiscoveryEngine(private val context: Context) {

    data class DiscoveryHit(
        val ip: String,
        var latencyMs: Int? = null,
        val openPorts: MutableSet<Int> = ConcurrentHashMap.newKeySet(),
        val sources: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        val services: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        var mdnsName: String? = null,
        var ssdpLocation: String? = null,
        var ssdpFriendlyName: String? = null,
        var ssdpManufacturer: String? = null,
        var ssdpModel: String? = null,
        var netbiosName: String? = null,
        var httpTitle: String? = null,
        var httpServer: String? = null,
        var hostname: String? = null,
        var mac: String? = null
    )

    suspend fun runFullScan(
        networkInfo: NetworkInfo,
        scanSpeed: ScanSpeed,
        existingDevices: Map<String, NetworkDevice>,
        onProgress: (phase: String, progress: Float, scanned: Int, total: Int, found: Int) -> Unit
    ): Pair<List<NetworkDevice>, Long> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!networkInfo.isConnected || networkInfo.localIp.isBlank()) {
            return@withContext emptyList<NetworkDevice>() to 0L
        }

        val hits = ConcurrentHashMap<String, DiscoveryHit>()
        val subnetPrefix = networkInfo.localIp.substringBeforeLast(".")
        val allIps = (1..254).map { "$subnetPrefix.$it" }

        // Ensure local phone & gateway are seeded
        hits.getOrPut(networkInfo.localIp) { DiscoveryHit(networkInfo.localIp) }.apply {
            latencyMs = 0
            sources.add("Self")
        }
        if (networkInfo.gatewayIp.isNotBlank()) {
            hits.getOrPut(networkInfo.gatewayIp) { DiscoveryHit(networkInfo.gatewayIp) }.apply {
                sources.add("Gateway")
            }
        }

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val multicastLock = runCatching {
            wm.createMulticastLock("netpulse_discovery").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            // Phase 1: Parallel multicast discovery (SSDP/UPnP + mDNS) kicks off while sweeping
            onProgress("Listening for mDNS & UPnP broadcasts...", 0.05f, 0, allIps.size, hits.size)
            coroutineScope {
                val ssdpDeferred = async { discoverSsdp(hits) }
                val mdnsDeferred = async { discoverMdns(hits) }

                // Phase 2: Fast parallel ICMP + multi-port TCP sweep
                val scannedCounter = AtomicInteger(0)
                val semaphore = Semaphore(scanSpeed.concurrency)
                val sweepJobs = allIps.map { ip ->
                    async {
                        semaphore.withPermit {
                            val isSelf = ip == networkInfo.localIp
                            val isGw = ip == networkInfo.gatewayIp
                            if (!isSelf) {
                                probeHost(ip, scanSpeed.timeoutMs, isGw, hits)
                            }
                            val done = scannedCounter.incrementAndGet()
                            if (done % 6 == 0 || done == allIps.size) {
                                val pct = 0.08f + 0.52f * (done.toFloat() / allIps.size)
                                onProgress(
                                    "Scanning subnet $subnetPrefix.0/24...",
                                    pct,
                                    done,
                                    allIps.size,
                                    hits.size
                                )
                            }
                        }
                    }
                }
                sweepJobs.awaitAll()
                ssdpDeferred.await()
                mdnsDeferred.await()
            }

            // Phase 3: Best-effort ARP / Neighbor cache read (works on Android 8-10 or rooted)
            onProgress("Reading ARP & neighbor records...", 0.64f, allIps.size, allIps.size, hits.size)
            val arpTable = readArpAndNeighbors()
            arpTable.forEach { (ip, mac) ->
                if (ip.startsWith("$subnetPrefix.") && mac != "00:00:00:00:00:00") {
                    hits.getOrPut(ip) { DiscoveryHit(ip) }.apply {
                        this.mac = mac
                        sources.add("ARP")
                    }
                }
            }

            // Phase 4: Deep fingerprinting on every discovered host (ports, HTTP title, UPnP XML, NetBIOS, rDNS)
            val discoveredList = hits.values.toList()
            val fpCounter = AtomicInteger(0)
            val fpSem = Semaphore(16)
            onProgress(
                "Fingerprinting ${discoveredList.size} devices...",
                0.70f,
                allIps.size,
                allIps.size,
                discoveredList.size
            )
            coroutineScope {
                discoveredList.map { hit ->
                    async {
                        fpSem.withPermit {
                            fingerprintHost(hit, networkInfo, scanSpeed)
                            val done = fpCounter.incrementAndGet()
                            val pct = 0.70f + 0.25f * (done.toFloat() / discoveredList.size.coerceAtLeast(1))
                            onProgress(
                                "Identifying services (${done}/${discoveredList.size})...",
                                pct,
                                allIps.size,
                                allIps.size,
                                discoveredList.size
                            )
                        }
                    }
                }.awaitAll()
            }

            // Phase 5: Classification, vendor inference & merging with historical device records
            onProgress("Analyzing device risk & history...", 0.96f, allIps.size, allIps.size, discoveredList.size)
            val now = System.currentTimeMillis()
            val results = hits.values.map { hit ->
                val isGw = hit.ip == networkInfo.gatewayIp
                val isSelf = hit.ip == networkInfo.localIp
                val mac = hit.mac ?: if (isGw) networkInfo.bssid else null
                val vendor = VendorDatabase.lookupVendor(mac)
                    ?: VendorDatabase.inferVendorFromText(
                        hit.ssdpManufacturer,
                        hit.ssdpModel,
                        hit.ssdpFriendlyName,
                        hit.httpTitle,
                        hit.httpServer,
                        hit.mdnsName,
                        hit.netbiosName,
                        hit.hostname
                    )

                val openPorts = hit.openPorts
                    .sorted()
                    .map { PortDatabase.describe(it) }

                val category = VendorDatabase.classifyDevice(
                    isGateway = isGw,
                    vendor = vendor,
                    hostname = hit.hostname,
                    mdnsName = hit.mdnsName,
                    ssdpName = hit.ssdpFriendlyName,
                    ssdpModel = hit.ssdpModel,
                    netbiosName = hit.netbiosName,
                    httpTitle = hit.httpTitle,
                    httpServer = hit.httpServer,
                    openPorts = openPorts,
                    services = hit.services.toList()
                )

                val id = mac?.uppercase() ?: hit.ip
                val prev = existingDevices[id] ?: existingDevices.values.firstOrNull { it.ip == hit.ip }
                val isNew = prev == null && !isSelf && !isGw

                NetworkDevice(
                    id = prev?.id ?: id,
                    ip = hit.ip,
                    mac = mac?.uppercase() ?: prev?.mac,
                    userCustomMac = prev?.userCustomMac,
                    hostname = hit.hostname ?: prev?.hostname,
                    mdnsName = hit.mdnsName ?: prev?.mdnsName,
                    ssdpFriendlyName = hit.ssdpFriendlyName ?: prev?.ssdpFriendlyName,
                    ssdpManufacturer = hit.ssdpManufacturer ?: prev?.ssdpManufacturer,
                    ssdpModel = hit.ssdpModel ?: prev?.ssdpModel,
                    netbiosName = hit.netbiosName ?: prev?.netbiosName,
                    httpTitle = hit.httpTitle ?: prev?.httpTitle,
                    httpServer = hit.httpServer ?: prev?.httpServer,
                    vendor = vendor ?: prev?.vendor,
                    customName = prev?.customName,
                    notes = prev?.notes,
                    category = if (category != com.netpulse.scanner.data.DeviceCategory.UNKNOWN) category else (prev?.category ?: category),
                    customCategory = prev?.customCategory,
                    trustStatus = when {
                        prev != null -> prev.trustStatus
                        isGw || isSelf -> com.netpulse.scanner.data.TrustStatus.TRUSTED
                        else -> com.netpulse.scanner.data.TrustStatus.UNKNOWN
                    },
                    isOnline = true,
                    isGateway = isGw,
                    isThisDevice = isSelf,
                    latencyMs = hit.latencyMs,
                    openPorts = openPorts,
                    discoveredServices = hit.services.sorted(),
                    discoverySources = hit.sources.sorted(),
                    firstSeenMs = prev?.firstSeenMs ?: now,
                    lastSeenMs = now,
                    seenCount = (prev?.seenCount ?: 0) + 1,
                    isNewThisScan = isNew
                )
            }.sortedWith(
                compareByDescending<NetworkDevice> { it.isGateway }
                    .thenByDescending { it.isThisDevice }
                    .thenBy { ipToComparable(it.ip) }
            )

            val duration = System.currentTimeMillis() - startMs
            onProgress("Scan complete", 1f, allIps.size, allIps.size, results.size)
            results to duration
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }

    private fun probeHost(
        ip: String,
        timeoutMs: Int,
        isGateway: Boolean,
        hits: ConcurrentHashMap<String, DiscoveryHit>
    ) {
        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return
        var alive = false
        var bestRtt: Int? = null
        val foundPorts = mutableListOf<Int>()

        // 1. ICMP / Java isReachable check
        val reachTime = measureTimeMillis {
            alive = runCatching { addr.isReachable(timeoutMs) }.getOrDefault(false)
        }
        if (alive) {
            bestRtt = reachTime.toInt().coerceAtLeast(1)
        }

        // 2. TCP connect probe on high-signal ports (even if alive, grab open ports)
        val probePorts = if (isGateway) {
            intArrayOf(80, 443, 53, 22, 23, 8080, 8443, 7547, 8291)
        } else if (alive) {
            intArrayOf(80, 443, 22, 445, 554, 8008, 8009, 62078, 9100, 6668, 5555)
        } else {
            // Fast subset to catch phones/PCs/TVs dropping ICMP
            intArrayOf(80, 443, 62078, 8008, 8009, 445, 139, 554, 8080, 9100, 6668, 22, 5555, 7000)
        }

        val tcpTimeout = if (isGateway) timeoutMs + 250 else (timeoutMs * 0.72f).toInt().coerceAtLeast(150)
        for (port in probePorts) {
            val t = tcpConnectRtt(ip, port, tcpTimeout)
            if (t != null) {
                alive = true
                foundPorts.add(port)
                if (bestRtt == null || t < bestRtt) bestRtt = t
                // If host was previously unknown and we found a port, keep checking key ones quickly
            } else if (!alive && isConnectionRefusedFast(ip, port, 120)) {
                // RST received quickly means the host IS alive on LAN even with closed ports!
                alive = true
                if (bestRtt == null) bestRtt = 8
                break
            }
        }

        if (alive) {
            hits.getOrPut(ip) { DiscoveryHit(ip) }.apply {
                if (latencyMs == null || (bestRtt != null && bestRtt < latencyMs!!)) {
                    latencyMs = bestRtt
                }
                openPorts.addAll(foundPorts)
                sources.add(if (foundPorts.isNotEmpty()) "TCP" else "ICMP")
            }
        }
    }

    private fun tcpConnectRtt(ip: String, port: Int, timeoutMs: Int): Int? {
        return try {
            val start = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        }
    }

    private fun isConnectionRefusedFast(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (e: java.net.ConnectException) {
            e.message?.contains("refused", ignoreCase = true) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun discoverSsdp(hits: ConcurrentHashMap<String, DiscoveryHit>) {
        val mSearch = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: 239.255.255.250:1900\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: ssdp:all\r\n")
            append("\r\n")
        }.toByteArray()

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 700
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) {
                    socket.send(DatagramPacket(mSearch, mSearch.size, group, 1900))
                }
                val deadline = System.currentTimeMillis() + 3000L
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val senderIp = packet.address.hostAddress ?: continue
                        val payload = String(packet.data, 0, packet.length)
                        val hit = hits.getOrPut(senderIp) { DiscoveryHit(senderIp) }
                        hit.sources.add("SSDP")
                        val locLine = payload.lineSequence()
                            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
                        if (locLine != null && hit.ssdpLocation == null) {
                            hit.ssdpLocation = locLine.substringAfter(":").trim()
                        }
                        val serverLine = payload.lineSequence()
                            .firstOrNull { it.startsWith("SERVER:", ignoreCase = true) }
                        if (serverLine != null && hit.httpServer == null) {
                            hit.httpServer = serverLine.substringAfter(":").trim().take(60)
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            }
        }
    }

    private fun discoverMdns(hits: ConcurrentHashMap<String, DiscoveryHit>) {
        val queries = listOf(
            "_googlecast._tcp.local",
            "_airplay._tcp.local",
            "_raop._tcp.local",
            "_http._tcp.local",
            "_ipp._tcp.local",
            "_smb._tcp.local",
            "_ssh._tcp.local",
            "_hap._tcp.local",
            "_androidtvremote2._tcp.local",
            "_spotify-connect._tcp.local",
            "_device-info._tcp.local"
        )
        runCatching {
            MulticastSocket(0).use { socket ->
                socket.soTimeout = 600
                socket.timeToLive = 255
                val group = InetAddress.getByName("224.0.0.251")
                for (service in queries) {
                    val queryBytes = buildDnsPtrQuery(service)
                    socket.send(DatagramPacket(queryBytes, queryBytes.size, group, 5353))
                }
                val deadline = System.currentTimeMillis() + 3000L
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val senderIp = packet.address.hostAddress ?: continue
                        val hit = hits.getOrPut(senderIp) { DiscoveryHit(senderIp) }
                        hit.sources.add("mDNS")
                        val rawStrings = extractPrintableMdnsNames(packet.data, packet.length)
                        for (s in rawStrings) {
                            if (s.contains("._tcp") || s.contains("._udp")) {
                                val cleanSvc = s.substringBefore("._").take(28)
                                if (cleanSvc.isNotBlank() && !cleanSvc.startsWith("_")) {
                                    hit.services.add(cleanSvc)
                                }
                            } else if (s.endsWith(".local", ignoreCase = true) && s.length > 6 && hit.mdnsName == null) {
                                hit.mdnsName = s.removeSuffix(".local").replace("-", " ").take(40)
                            }
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            }
        }
    }

    private fun buildDnsPtrQuery(domain: String): ByteArray {
        val parts = domain.split(".")
        val buf = ByteBuffer.allocate(256)
        buf.putShort(0) // ID
        buf.putShort(0) // Flags
        buf.putShort(1) // QDCOUNT
        buf.putShort(0) // ANCOUNT
        buf.putShort(0) // NSCOUNT
        buf.putShort(0) // ARCOUNT
        for (p in parts) {
            val bytes = p.toByteArray()
            buf.put(bytes.size.toByte())
            buf.put(bytes)
        }
        buf.put(0) // end of name
        buf.putShort(12) // QTYPE = PTR
        buf.putShort(1) // QCLASS = IN
        val out = ByteArray(buf.position())
        buf.flip()
        buf.get(out)
        return out
    }

    private fun extractPrintableMdnsNames(data: ByteArray, length: Int): List<String> {
        val text = buildString {
            for (i in 0 until length) {
                val c = data[i].toInt() and 0xFF
                if (c in 32..126) append(c.toChar()) else append('\n')
            }
        }
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.length >= 4 && (it.contains(".local") || it.contains("._tcp") || it.contains("._udp")) }
            .distinct()
            .take(8)
            .toList()
    }

    private fun fingerprintHost(
        hit: DiscoveryHit,
        networkInfo: NetworkInfo,
        scanSpeed: ScanSpeed
    ) {
        val isSelf = hit.ip == networkInfo.localIp
        if (isSelf) {
            hit.hostname = android.os.Build.MODEL
            return
        }

        // 1. Reverse DNS hostname
        runCatching {
            val host = InetAddress.getByName(hit.ip).canonicalHostName
            if (!host.isNullOrBlank() && host != hit.ip) {
                hit.hostname = host
            }
        }

        // 2. Scan fingerprint ports
        val fpTimeout = (scanSpeed.timeoutMs * 0.65f).toInt().coerceAtLeast(160)
        for (port in PortDatabase.deviceFingerprintPorts) {
            if (port !in hit.openPorts && tcpConnectRtt(hit.ip, port, fpTimeout) != null) {
                hit.openPorts.add(port)
            }
        }

        // 3. UPnP XML description if SSDP gave us a LOCATION
        hit.ssdpLocation?.let { loc ->
            fetchUpnpInfo(loc)?.let { (friendly, manufacturer, model) ->
                if (!friendly.isNullOrBlank()) hit.ssdpFriendlyName = friendly
                if (!manufacturer.isNullOrBlank()) hit.ssdpManufacturer = manufacturer
                if (!model.isNullOrBlank()) hit.ssdpModel = model
            }
        }

        // 4. NetBIOS name query (UDP 137) — awesome for Windows PCs, NAS & routers
        queryNetBiosName(hit.ip)?.let { name ->
            hit.netbiosName = name
            hit.sources.add("NetBIOS")
        }

        // 5. HTTP/HTTPS title & Server header for routers, cameras, printers, web UIs
        val webPort = listOf(80, 8080, 443, 8443, 8000).firstOrNull { it in hit.openPorts }
        if (webPort != null) {
            val useHttps = webPort == 443 || webPort == 8443
            fetchHttpFingerprint(hit.ip, webPort, useHttps)?.let { (title, server) ->
                if (!title.isNullOrBlank()) hit.httpTitle = title
                if (!server.isNullOrBlank()) hit.httpServer = server
            }
        }
    }

    private fun fetchUpnpInfo(locationUrl: String): Triple<String?, String?, String?>? {
        return try {
            val conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) return null
            val xml = conn.inputStream.bufferedReader().use { it.readText() }.take(12_000)
            val friendly = extractXmlTag(xml, "friendlyName")
            val manufacturer = extractXmlTag(xml, "manufacturer")
            val model = extractXmlTag(xml, "modelName")
            Triple(friendly, manufacturer, model)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.take(60)
    }

    private fun fetchHttpFingerprint(ip: String, port: Int, https: Boolean): Pair<String?, String?>? {
        return try {
            val url = URL("${if (https) "https" else "http"}://$ip:$port/")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1400
                readTimeout = 1400
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 NetPulse")
                if (this is HttpsURLConnection) {
                    val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                        override fun checkClientTrusted(c: Array<X509Certificate>, t: String) {}
                        override fun checkServerTrusted(c: Array<X509Certificate>, t: String) {}
                        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                    })
                    val ssl = SSLContext.getInstance("TLS")
                    ssl.init(null, trustAll, SecureRandom())
                    sslSocketFactory = ssl.socketFactory
                    hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
                }
            }
            val server = conn.getHeaderField("Server")?.trim()?.take(60)
            val body = runCatching {
                val stream = if (conn.responseCode in 200..399) conn.inputStream else conn.errorStream
                stream?.bufferedReader()?.use { reader ->
                    val buf = CharArray(4096)
                    val read = reader.read(buf)
                    if (read > 0) String(buf, 0, read) else ""
                }.orEmpty()
            }.getOrDefault("")
            val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(body)?.groupValues?.getOrNull(1)
                ?.replace(Regex("\\s+"), " ")
                ?.replace("&amp;", "&")
                ?.replace("&nbsp;", " ")
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("index", true) && !it.equals("login", true) }
                ?.take(56)
            title to server
        } catch (_: Exception) {
            null
        }
    }

    private fun queryNetBiosName(ip: String): String? {
        // RFC 1002 NBSTAT request packet
        val query = byteArrayOf(
            0x80.toByte(), 0x94.toByte(), 0x00, 0x00, 0x00, 0x01, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x20, 0x43, 0x4B, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x00, 0x00, 0x21,
            0x00, 0x01
        )
        return try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                val addr = InetAddress.getByName(ip)
                socket.send(DatagramPacket(query, query.size, addr, 137))
                val resp = ByteArray(1024)
                val packet = DatagramPacket(resp, resp.size)
                socket.receive(packet)
                if (packet.length > 57) {
                    val count = resp[56].toInt() and 0xFF
                    var offset = 57
                    for (i in 0 until count) {
                        if (offset + 18 > packet.length) break
                        val name = String(resp, offset, 15).trim()
                        val type = resp[offset + 15].toInt() and 0xFF
                        val flags = ((resp[offset + 16].toInt() and 0xFF) shl 8) or (resp[offset + 17].toInt() and 0xFF)
                        val isGroup = (flags and 0x8000) != 0
                        if (!isGroup && (type == 0x00 || type == 0x20) && name.isNotBlank()) {
                            return name
                        }
                        offset += 18
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readArpAndNeighbors(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val macRegex = Regex("([0-9A-Fa-f]{2}[:\\-]){5}[0-9A-Fa-f]{2}")
        val ipRegex = Regex("\\b(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})\\b")

        // Try /proc/net/arp (works on Android 8-10 or rooted)
        runCatching {
            val arp = File("/proc/net/arp")
            if (arp.exists() && arp.canRead()) {
                arp.readLines().drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4) {
                        val ip = cols[0]
                        val mac = cols[3].uppercase()
                        if (macRegex.matches(mac) && mac != "00:00:00:00:00:00") {
                            map[ip] = mac
                        }
                    }
                }
            }
        }

        // Try `ip neigh` fallback
        if (map.isEmpty()) {
            runCatching {
                val proc = Runtime.getRuntime().exec(arrayOf("ip", "neigh"))
                BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                    lines.forEach { line ->
                        val ip = ipRegex.find(line)?.value
                        val mac = macRegex.find(line)?.value?.uppercase()
                        if (ip != null && mac != null && mac != "00:00:00:00:00:00") {
                            map[ip] = mac
                        }
                    }
                }
                proc.waitFor()
            }
        }
        return map
    }

    private fun ipToComparable(ip: String): Long {
        val parts = ip.split(".")
        if (parts.size != 4) return Long.MAX_VALUE
        return parts.fold(0L) { acc, p -> (acc shl 8) + (p.toLongOrNull() ?: 0L) }
    }
}
