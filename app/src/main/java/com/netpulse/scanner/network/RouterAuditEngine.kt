package com.netpulse.scanner.network

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.system.measureTimeMillis

enum class AuditSeverity {
    GOOD,
    INFO,
    WARN,
    HIGH
}

data class RouterSecurityFinding(
    val id: String,
    val title: String,
    val detail: String,
    val severity: AuditSeverity
)

data class RouterUpnpInfo(
    val friendlyName: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val locationUrl: String? = null,
    val isIgd: Boolean = false
)

data class RouterPortResult(
    val port: Int,
    val service: String,
    val open: Boolean
)

data class RouterLatencyStats(
    val minMs: Int? = null,
    val avgMs: Int? = null,
    val maxMs: Int? = null,
    val lossPercent: Int = 100,
    val samples: List<Int?> = emptyList()
)

data class RouterAuditReport(
    val gatewayIp: String = "",
    val vendorHint: String? = null,
    val adminTitle: String? = null,
    val serverHeader: String? = null,
    val authRealm: String? = null,
    val preferredAdminUrl: String? = null,
    val upnp: RouterUpnpInfo? = null,
    val openPorts: List<RouterPortResult> = emptyList(),
    val latency: RouterLatencyStats = RouterLatencyStats(),
    val findings: List<RouterSecurityFinding> = emptyList(),
    val auditedAtMs: Long = 0L
)

data class LanBroadcastEntry(
    val key: String,
    val ip: String,
    val category: String,
    val serviceType: String,
    val serverBanner: String?,
    val locationUrl: String?
)

/**
 * 100% authorized, non-root home router diagnostics & security audit engine.
 * Checks only the connected gateway IP and standard LAN SSDP/UPnP broadcasts.
 */
object RouterAuditEngine {

    private val routerPorts = listOf(
        22 to "SSH",
        23 to "Telnet",
        53 to "DNS",
        80 to "HTTP Admin",
        443 to "HTTPS Admin",
        1900 to "UPnP / SSDP",
        5000 to "UPnP / Synology",
        7547 to "TR-069 (ISP Mgmt)",
        8080 to "HTTP Alt",
        8291 to "Winbox (MikroTik)",
        8443 to "HTTPS Alt"
    )

    suspend fun runRouterAudit(context: Context, gatewayIp: String): RouterAuditReport =
        withContext(Dispatchers.IO) {
            val gw = gatewayIp.trim()
            if (gw.isBlank()) return@withContext RouterAuditReport()

            val portResults: List<RouterPortResult>
            val latency: RouterLatencyStats
            val upnp: RouterUpnpInfo?

            coroutineScope {
                val portsDef = async {
                    routerPorts.map { (port, label) ->
                        async {
                            val open = isTcpOpen(gw, port, 550)
                            RouterPortResult(port, label, open)
                        }
                    }.awaitAll()
                }
                val latDef = async { measureGatewayLatency(gw) }
                val upnpDef = async { probeGatewayUpnpIgd(context, gw) }

                portResults = portsDef.await()
                latency = latDef.await()
                upnp = upnpDef.await()
            }

            val openSet = portResults.filter { it.open }.map { it.port }.toSet()
            val adminProbe = probeAdminHeaders(gw, openSet)
            val preferredUrl = when {
                443 in openSet -> "https://$gw"
                8443 in openSet -> "https://$gw:8443"
                80 in openSet -> "http://$gw"
                8080 in openSet -> "http://$gw:8080"
                else -> "http://$gw"
            }

            val vendorHint = guessRouterVendor(
                listOfNotNull(
                    adminProbe.title,
                    adminProbe.server,
                    adminProbe.authRealm,
                    upnp?.manufacturer,
                    upnp?.friendlyName,
                    upnp?.modelName
                ).joinToString(" ")
            )

            val findings = evaluateSecurityFindings(
                openPorts = openSet,
                upnp = upnp,
                latency = latency
            )

            RouterAuditReport(
                gatewayIp = gw,
                vendorHint = vendorHint,
                adminTitle = adminProbe.title,
                serverHeader = adminProbe.server,
                authRealm = adminProbe.authRealm,
                preferredAdminUrl = preferredUrl,
                upnp = upnp,
                openPorts = portResults,
                latency = latency,
                findings = findings,
                auditedAtMs = System.currentTimeMillis()
            )
        }

    suspend fun scanLanBroadcasts(context: Context): List<LanBroadcastEntry> =
        withContext(Dispatchers.IO) {
            val entries = linkedMapOf<String, LanBroadcastEntry>()
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = runCatching {
                wm?.createMulticastLock("netpulse_lan_broadcast")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            try {
                val socket = MulticastSocket().apply { soTimeout = 1800 }
                val group = InetAddress.getByName("239.255.255.250")
                val msearch = (
                    "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: ssdp:all\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)

                repeat(2) {
                    runCatching {
                        socket.send(DatagramPacket(msearch, msearch.size, group, 1900))
                    }
                }

                val buf = ByteArray(2048)
                val deadline = System.currentTimeMillis() + 2600L
                while (System.currentTimeMillis() < deadline && entries.size < 60) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                    } catch (_: Exception) {
                        break
                    }
                    val ip = pkt.address?.hostAddress?.removePrefix("::ffff:").orEmpty()
                    if (ip.isBlank()) continue
                    val raw = String(pkt.data, pkt.offset, pkt.length, Charsets.ISO_8859_1)
                    val headers = parseSsdpHeaders(raw)
                    val st = headers["st"] ?: headers["nt"] ?: "upnp:rootdevice"
                    val server = headers["server"]?.take(80)
                    val location = headers["location"]?.take(180)
                    val cat = classifySsdpService(st, server)
                    val key = "$ip|$cat|${location.orEmpty().substringBefore("?")}"
                    if (!entries.containsKey(key)) {
                        entries[key] = LanBroadcastEntry(
                            key = key,
                            ip = ip,
                            category = cat,
                            serviceType = st.take(70),
                            serverBanner = server,
                            locationUrl = location
                        )
                    }
                }
                runCatching { socket.close() }
            } catch (_: Exception) {
            } finally {
                runCatching { lock?.release() }
            }

            entries.values.sortedWith(compareBy({ it.category }, { ipSortKey(it.ip) }))
        }

    internal fun evaluateSecurityFindings(
        openPorts: Set<Int>,
        upnp: RouterUpnpInfo?,
        latency: RouterLatencyStats
    ): List<RouterSecurityFinding> {
        val list = mutableListOf<RouterSecurityFinding>()

        if (23 in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "telnet",
                    title = "Telnet (Port 23) is Open",
                    detail = "Telnet sends router logins in plain text. Disable Telnet inside your router settings immediately.",
                    severity = AuditSeverity.HIGH
                )
            )
        } else {
            list.add(
                RouterSecurityFinding(
                    id = "telnet_ok",
                    title = "Telnet (Port 23) Closed",
                    detail = "Good — insecure plain-text Telnet administration is not exposed.",
                    severity = AuditSeverity.GOOD
                )
            )
        }

        if (7547 in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "tr069",
                    title = "TR-069 (Port 7547) Reachable",
                    detail = "ISP remote management port is responding on LAN. Common on JioFiber/Airtel routers — keep firmware updated.",
                    severity = AuditSeverity.WARN
                )
            )
        }

        if (80 in openPorts && 443 !in openPorts && 8443 !in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "http_only",
                    title = "HTTP-Only Admin Panel",
                    detail = "Port 80 is open without HTTPS (443). Admin password is sent unencrypted over local Wi-Fi.",
                    severity = AuditSeverity.WARN
                )
            )
        } else if (443 in openPorts || 8443 in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "https_admin",
                    title = "HTTPS Admin Available",
                    detail = "Encrypted router management port is available — prefer opening https:// instead of http://.",
                    severity = AuditSeverity.GOOD
                )
            )
        }

        if (upnp?.isIgd == true) {
            list.add(
                RouterSecurityFinding(
                    id = "upnp_igd",
                    title = "UPnP IGD Enabled on Router",
                    detail = "Devices/apps on your Wi-Fi can request automatic port forwards. Disable UPnP if you don't need it for gaming/consoles.",
                    severity = AuditSeverity.WARN
                )
            )
        } else {
            list.add(
                RouterSecurityFinding(
                    id = "upnp_off",
                    title = "No UPnP IGD Response",
                    detail = "Router did not advertise UPnP Internet Gateway Device (or UPnP is disabled — good for security).",
                    severity = AuditSeverity.GOOD
                )
            )
        }

        if (22 in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "ssh",
                    title = "SSH (Port 22) Open",
                    detail = "Use a strong password or SSH key authentication; disable WAN SSH access.",
                    severity = AuditSeverity.INFO
                )
            )
        }

        if (8291 in openPorts) {
            list.add(
                RouterSecurityFinding(
                    id = "winbox",
                    title = "MikroTik Winbox (Port 8291) Open",
                    detail = "Keep RouterOS updated and restrict Winbox to trusted LAN IPs.",
                    severity = AuditSeverity.INFO
                )
            )
        }

        if (latency.lossPercent >= 20) {
            list.add(
                RouterSecurityFinding(
                    id = "loss",
                    title = "High Router Packet Loss (${latency.lossPercent}%)",
                    detail = "Unstable Wi-Fi link to your router. Try moving closer or switching to 5 GHz.",
                    severity = AuditSeverity.WARN
                )
            )
        } else if (latency.avgMs != null) {
            list.add(
                RouterSecurityFinding(
                    id = "lat_ok",
                    title = "Router Link Healthy (${latency.avgMs} ms avg)",
                    detail = "Low latency and ${latency.lossPercent}% packet loss between this phone and your gateway.",
                    severity = AuditSeverity.GOOD
                )
            )
        }

        return list
    }

    internal fun parseUpnpXml(xml: String, locationUrl: String? = null): RouterUpnpInfo {
        fun tag(name: String): String? =
            Regex("<$name[^>]*>(.*?)</$name>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(xml)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }

        val isIgd = xml.contains("InternetGatewayDevice", ignoreCase = true) ||
            xml.contains("WANIPConnection", ignoreCase = true)
        return RouterUpnpInfo(
            friendlyName = tag("friendlyName"),
            manufacturer = tag("manufacturer"),
            modelName = tag("modelName"),
            modelNumber = tag("modelNumber"),
            locationUrl = locationUrl,
            isIgd = isIgd
        )
    }

    internal fun extractHtmlTitle(html: String): String? =
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
            ?.groupValues?.getOrNull(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(80)
            ?.takeIf { it.isNotBlank() }

    internal fun guessRouterVendor(text: String): String? {
        val t = text.lowercase()
        return when {
            "jio" in t -> "JioFiber / JioCentrum"
            "airtel" in t -> "Airtel Xstream"
            "tp-link" in t || "tplink" in t || "archer" in t -> "TP-Link"
            "openwrt" in t || "luci" in t -> "OpenWrt"
            "mikrotik" in t || "routeros" in t -> "MikroTik"
            "asus" in t || "asuswrt" in t -> "ASUS"
            "d-link" in t || "dlink" in t -> "D-Link"
            "netgear" in t -> "NETGEAR"
            "tenda" in t -> "Tenda"
            "ubiquiti" in t || "unifi" in t -> "Ubiquiti UniFi"
            "huawei" in t -> "Huawei"
            "zte" in t -> "ZTE"
            "nokia" in t -> "Nokia ONT"
            "syrotech" in t -> "Syrotech"
            "mercusys" in t -> "Mercusys"
            "linksys" in t -> "Linksys"
            else -> null
        }
    }

    internal fun classifySsdpService(st: String, server: String?): String {
        val combo = "$st ${server.orEmpty()}".lowercase()
        return when {
            "internetgatewaydevice" in combo || "wanipconnection" in combo || "wandevice" in combo -> "Router IGD"
            "onvif" in combo || "camera" in combo || "nvr" in combo -> "Camera / ONVIF"
            "dial" in combo || "cast" in combo || "roku" in combo || "samsung" in combo || "tv" in combo -> "Smart TV / Cast"
            "mediaserver" in combo || "mediarenderer" in combo || "dlna" in combo -> "Media / DLNA"
            "printer" in combo || "ipp" in combo -> "Printer"
            else -> "UPnP Device"
        }
    }

    private data class AdminProbeResult(
        val title: String? = null,
        val server: String? = null,
        val authRealm: String? = null
    )

    private fun probeAdminHeaders(gw: String, openPorts: Set<Int>): AdminProbeResult {
        val candidates = listOf(80 to false, 443 to true, 8080 to false, 8443 to true)
            .filter { it.first in openPorts }
            .ifEmpty { listOf(80 to false) }

        for ((port, isHttps) in candidates) {
            val scheme = if (isHttps) "https" else "http"
            val urlStr = if (port == 80 || port == 443) "$scheme://$gw/" else "$scheme://$gw:$port/"
            val res = runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 2000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "NetPulse/5.2")
                    if (this is HttpsURLConnection) {
                        trustAllForLocalProbe(this)
                    }
                }
                try {
                    val server = conn.getHeaderField("Server")?.take(60)
                    val auth = conn.getHeaderField("WWW-Authenticate")?.take(60)
                    val stream = runCatching {
                        if (conn.responseCode in 200..399) conn.inputStream else conn.errorStream
                    }.getOrNull()
                    val body = stream?.use { readLimited(it, 8192) }.orEmpty()
                    val title = extractHtmlTitle(body)
                    AdminProbeResult(title = title, server = server, authRealm = auth)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (res != null && (res.title != null || res.server != null || res.authRealm != null)) {
                return res
            }
        }
        return AdminProbeResult()
    }

    private fun probeGatewayUpnpIgd(context: Context, gatewayIp: String): RouterUpnpInfo? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wm?.createMulticastLock("netpulse_router_igd")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        return try {
            val socket = MulticastSocket().apply { soTimeout = 1500 }
            val group = InetAddress.getByName("239.255.255.250")
            val msearch = (
                "M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\n" +
                    "MX: 1\r\n" +
                    "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)
            runCatching { socket.send(DatagramPacket(msearch, msearch.size, group, 1900)) }

            val buf = ByteArray(2048)
            val deadline = System.currentTimeMillis() + 1800L
            var foundLocation: String? = null
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(pkt)
                } catch (_: Exception) {
                    break
                }
                val ip = pkt.address?.hostAddress?.removePrefix("::ffff:").orEmpty()
                if (ip == gatewayIp || foundLocation == null) {
                    val raw = String(pkt.data, pkt.offset, pkt.length, Charsets.ISO_8859_1)
                    val hdrs = parseSsdpHeaders(raw)
                    val loc = hdrs["location"]
                    if (!loc.isNullOrBlank()) {
                        foundLocation = loc
                        if (ip == gatewayIp) break
                    }
                }
            }
            runCatching { socket.close() }

            if (foundLocation == null) return null
            val xml = fetchText(foundLocation, 16_384) ?: return RouterUpnpInfo(locationUrl = foundLocation, isIgd = true)
            parseUpnpXml(xml, foundLocation)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { lock?.release() }
        }
    }

    private suspend fun measureGatewayLatency(gw: String): RouterLatencyStats {
        val samples = mutableListOf<Int?>()
        repeat(5) {
            val rtt = runCatching {
                val ms = DiagnosticsEngine.pingOnce(gw, 1200)
                if (ms != null) ms else {
                    var t = -1L
                    val ok = runCatching {
                        t = measureTimeMillis {
                            Socket().use { s -> s.connect(InetSocketAddress(gw, 80), 800) }
                        }
                        true
                    }.getOrDefault(false)
                    if (ok && t >= 0) t.toInt() else null
                }
            }.getOrNull()
            samples.add(rtt)
        }
        val valid = samples.filterNotNull()
        val loss = ((samples.count { it == null } * 100) / samples.size.coerceAtLeast(1))
        return RouterLatencyStats(
            minMs = valid.minOrNull(),
            avgMs = if (valid.isNotEmpty()) valid.average().toInt() else null,
            maxMs = valid.maxOrNull(),
            lossPercent = loss,
            samples = samples
        )
    }

    private fun isTcpOpen(host: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    private fun fetchText(urlStr: String, maxBytes: Int): String? =
        runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { readLimited(it, maxBytes) }
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

    private fun readLimited(inp: java.io.InputStream, maxBytes: Int): String {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (bos.size() < maxBytes) {
            val n = inp.read(buf, 0, minOf(buf.size, maxBytes - bos.size()))
            if (n <= 0) break
            bos.write(buf, 0, n)
        }
        return bos.toString(Charsets.UTF_8.name())
    }

    private fun parseSsdpHeaders(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        return map
    }

    private fun trustAllForLocalProbe(conn: HttpsURLConnection) {
        val tm = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS").apply { init(null, tm, SecureRandom()) }
        conn.sslSocketFactory = ctx.socketFactory
        conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
    }

    private fun ipSortKey(ip: String): Long {
        val parts = ip.split(".")
        if (parts.size != 4) return Long.MAX_VALUE
        return parts.fold(0L) { acc, p -> (acc shl 8) + (p.toLongOrNull() ?: 0L) }
    }
}
