package com.netpulse.scanner.network

import com.netpulse.scanner.data.DnsCompareResult
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.OpenPort
import com.netpulse.scanner.data.PortRisk
import com.netpulse.scanner.data.SecurityIssue
import com.netpulse.scanner.data.SecuritySummary
import com.netpulse.scanner.data.SpeedTestResult
import com.netpulse.scanner.data.TracerouteHop
import com.netpulse.scanner.data.TrustStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.abs

object DiagnosticsEngine {

    suspend fun pingOnce(host: String, timeoutMs: Int = 1500): Int? = withContext(Dispatchers.IO) {
        // Prefer system ping for accurate ICMP RTT
        runCatching {
            val sec = (timeoutMs / 1000).coerceAtLeast(1)
            val proc = Runtime.getRuntime().exec(arrayOf("ping", "-c", "1", "-W", "$sec", host))
            val output = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            val exit = proc.waitFor()
            if (exit == 0) {
                val rtt = Regex("time=([0-9.]+)\\s*ms").find(output)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                if (rtt != null) return@withContext rtt.toInt().coerceAtLeast(1)
            }
        }
        // Fallback: Java reachability + TCP connect to 443/80/53
        val start = System.nanoTime()
        val ok = runCatching { InetAddress.getByName(host).isReachable(timeoutMs) }.getOrDefault(false)
        if (ok) return@withContext ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)

        for (port in intArrayOf(443, 80, 53, 22, 62078)) {
            val t = System.nanoTime()
            val tcpOk = runCatching {
                Socket().use { s -> s.connect(InetSocketAddress(host, port), (timeoutMs * 0.7f).toInt().coerceAtLeast(300)) }
                true
            }.getOrDefault(false)
            if (tcpOk) return@withContext ((System.nanoTime() - t) / 1_000_000L).toInt().coerceAtLeast(1)
        }
        null
    }

    suspend fun scanPorts(
        host: String,
        ports: List<Int>,
        timeoutMs: Int = 450,
        onProgress: (Float, Int) -> Unit = { _, _ -> }
    ): List<OpenPort> = withContext(Dispatchers.IO) {
        val total = ports.size.coerceAtLeast(1)
        val sem = Semaphore(48)
        val results = mutableListOf<OpenPort>()
        var done = 0
        val lock = Any()

        coroutineScope {
            ports.map { port ->
                async {
                    sem.withPermit {
                        val open = runCatching {
                            Socket().use { s ->
                                s.connect(InetSocketAddress(host, port), timeoutMs)
                            }
                            true
                        }.getOrDefault(false)
                        if (open) {
                            val banner = grabQuickBanner(host, port)
                            val spec = PortDatabase.describe(port, banner)
                            synchronized(lock) { results.add(spec) }
                        }
                        synchronized(lock) {
                            done++
                            if (done % 4 == 0 || done == total) {
                                onProgress(done.toFloat() / total, results.size)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        results.sortedBy { it.port }
    }

    private fun grabQuickBanner(host: String, port: Int): String? {
        if (port !in setOf(21, 22, 25, 110, 143, 554)) return null
        return runCatching {
            Socket().use { s ->
                s.soTimeout = 500
                s.connect(InetSocketAddress(host, port), 500)
                val buf = ByteArray(160)
                val read = s.getInputStream().read(buf)
                if (read > 0) String(buf, 0, read).lineSequence().firstOrNull()?.trim()?.take(60) else null
            }
        }.getOrNull()
    }

    suspend fun runTraceroute(
        target: String,
        maxHops: Int = 18,
        onHop: (TracerouteHop) -> Unit
    ): List<TracerouteHop> = withContext(Dispatchers.IO) {
        val targetIp = runCatching { InetAddress.getByName(target).hostAddress }.getOrNull()
        val hops = mutableListOf<TracerouteHop>()
        for (ttl in 1..maxHops) {
            val output = runCatching {
                val proc = Runtime.getRuntime().exec(arrayOf("ping", "-c", "1", "-t", "$ttl", "-W", "2", target))
                val stdout = proc.inputStream.bufferedReader().readText()
                val stderr = proc.errorStream.bufferedReader().readText()
                proc.waitFor()
                "$stdout\n$stderr"
            }.getOrDefault("")

            val hopIp = Regex("From\\s+(\\d{1,3}(?:\\.\\d{1,3}){3})", RegexOption.IGNORE_CASE)
                .find(output)?.groupValues?.getOrNull(1)
                ?: Regex("from\\s+(\\d{1,3}(?:\\.\\d{1,3}){3})", RegexOption.IGNORE_CASE)
                    .find(output)?.groupValues?.getOrNull(1)
            val rtt = Regex("time=([0-9.]+)\\s*ms").find(output)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val hostname = hopIp?.let { ip ->
                runCatching {
                    val h = InetAddress.getByName(ip).canonicalHostName
                    if (h != ip) h else null
                }.getOrNull()
            }
            val reached = hopIp != null && targetIp != null && hopIp == targetIp && rtt != null
            val hop = TracerouteHop(
                hop = ttl,
                ip = hopIp,
                hostname = hostname,
                rttMs = rtt,
                reachedTarget = reached
            )
            hops.add(hop)
            onHop(hop)
            if (reached || (targetIp != null && output.contains("64 bytes from $targetIp"))) {
                break
            }
        }
        hops
    }

    suspend fun runDnsComparison(domain: String): List<DnsCompareResult> = withContext(Dispatchers.IO) {
        val clean = domain.trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
        val results = mutableListOf<DnsCompareResult>()

        // 1. System resolver
        val sysStart = System.nanoTime()
        val sysResult = runCatching {
            val ips = InetAddress.getAllByName(clean).mapNotNull { it.hostAddress }.distinct()
            val ms = (System.nanoTime() - sysStart) / 1_000_000L
            DnsCompareResult("System DNS", "Default", ips, ms)
        }.getOrElse {
            DnsCompareResult("System DNS", "Default", emptyList(), null, it.message ?: "Lookup failed")
        }
        results.add(sysResult)

        // 2. Direct UDP DNS queries to Cloudflare, Google & Quad9
        val servers = listOf(
            "Cloudflare" to "1.1.1.1",
            "Google DNS" to "8.8.8.8",
            "Quad9" to "9.9.9.9"
        )
        for ((label, ip) in servers) {
            results.add(queryUdpDns(label, ip, clean))
        }
        results
    }

    private fun queryUdpDns(label: String, serverIp: String, domain: String): DnsCompareResult {
        return try {
            val query = buildDnsAQuery(domain)
            val start = System.nanoTime()
            val resp = ByteArray(512)
            DatagramSocket().use { socket ->
                socket.soTimeout = 2000
                socket.send(DatagramPacket(query, query.size, InetAddress.getByName(serverIp), 53))
                val packet = DatagramPacket(resp, resp.size)
                socket.receive(packet)
                val ms = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1)
                val ips = parseDnsAResponse(packet.data, packet.length)
                DnsCompareResult(label, serverIp, ips, ms)
            }
        } catch (e: Exception) {
            DnsCompareResult(label, serverIp, emptyList(), null, "Timeout")
        }
    }

    private fun buildDnsAQuery(domain: String): ByteArray {
        val buf = ByteBuffer.allocate(256)
        buf.putShort((Math.random() * 65535).toInt().toShort()) // TX ID
        buf.putShort(0x0100.toShort()) // RD=1 standard query
        buf.putShort(1) // QDCOUNT
        buf.putShort(0) // ANCOUNT
        buf.putShort(0) // NSCOUNT
        buf.putShort(0) // ARCOUNT
        domain.split(".").filter { it.isNotBlank() }.forEach { part ->
            val b = part.toByteArray()
            buf.put(b.size.toByte())
            buf.put(b)
        }
        buf.put(0)
        buf.putShort(1) // A record
        buf.putShort(1) // IN
        val out = ByteArray(buf.position())
        buf.flip()
        buf.get(out)
        return out
    }

    private fun parseDnsAResponse(data: ByteArray, length: Int): List<String> {
        if (length < 12) return emptyList()
        val anCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        var pos = 12
        // Skip question name
        while (pos < length && data[pos].toInt() != 0) {
            val len = data[pos].toInt() and 0xFF
            pos += if ((len and 0xC0) == 0xC0) 2 else (len + 1)
        }
        pos += 5 // null byte + qtype(2) + qclass(2)
        val ips = mutableListOf<String>()
        for (i in 0 until anCount) {
            if (pos + 12 > length) break
            // Skip name
            if ((data[pos].toInt() and 0xC0) == 0xC0) {
                pos += 2
            } else {
                while (pos < length && data[pos].toInt() != 0) pos += (data[pos].toInt() and 0xFF) + 1
                pos += 1
            }
            if (pos + 10 > length) break
            val type = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            val rdLen = ((data[pos + 8].toInt() and 0xFF) shl 8) or (data[pos + 9].toInt() and 0xFF)
            pos += 10
            if (type == 1 && rdLen == 4 && pos + 4 <= length) {
                val ip = "${data[pos].toInt() and 0xFF}.${data[pos + 1].toInt() and 0xFF}.${data[pos + 2].toInt() and 0xFF}.${data[pos + 3].toInt() and 0xFF}"
                ips.add(ip)
            }
            pos += rdLen
        }
        return ips.distinct()
    }

    suspend fun sendWakeOnLan(macAddress: String, broadcastIp: String = "255.255.255.255"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = macAddress.uppercase().replace(":", "").replace("-", "").replace(".", "")
                require(clean.length == 12 && clean.all { it in "0123456789ABCDEF" }) {
                    "Invalid MAC address format (use AA:BB:CC:DD:EE:FF)"
                }
                val macBytes = ByteArray(6) { i ->
                    clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                val packetBytes = ByteArray(6 + 16 * 6)
                for (i in 0 until 6) packetBytes[i] = 0xFF.toByte()
                for (i in 0 until 16) System.arraycopy(macBytes, 0, packetBytes, 6 + i * 6, 6)

                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    val bcastAddr = InetAddress.getByName(broadcastIp)
                    socket.send(DatagramPacket(packetBytes, packetBytes.size, bcastAddr, 9))
                    socket.send(DatagramPacket(packetBytes, packetBytes.size, bcastAddr, 7))
                }
            }
        }

    suspend fun runSpeedTest(
        onStage: (stage: String, liveMbps: Double, progress: Float) -> Unit
    ): Result<SpeedTestResult> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Ping & jitter to Cloudflare edge
            onStage("Measuring latency & jitter...", 0.0, 0.08f)
            val pings = mutableListOf<Double>()
            repeat(6) {
                val t0 = System.nanoTime()
                val conn = (URL("https://speed.cloudflare.com/__down?bytes=0").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                    setRequestProperty("Cache-Control", "no-store")
                }
                val code = conn.responseCode
                conn.inputStream.use { it.readBytes() }
                conn.disconnect()
                if (code in 200..299) {
                    pings.add((System.nanoTime() - t0) / 1_000_000.0)
                }
            }
            val avgPing = if (pings.isNotEmpty()) pings.average() else 25.0
            val jitter = if (pings.size >= 2) {
                pings.zipWithNext { a, b -> abs(a - b) }.average()
            } else 0.0

            // 2. Download test (15 MB stream, time-bounded at 6 seconds for snappy UX)
            onStage("Testing download speed...", 0.0, 0.22f)
            val downBytesGoal = 15_000_000
            val dlConn = (URL("https://speed.cloudflare.com/__down?bytes=$downBytesGoal").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("Cache-Control", "no-store")
            }
            var totalRead = 0L
            val dlStart = System.nanoTime()
            val maxDlNs = 6_500_000_000L
            val buf = ByteArray(32 * 1024)
            var lastUi = 0L
            var liveDlMbps = 0.0
            dlConn.inputStream.use { stream ->
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    totalRead += read
                    val elapsedNs = System.nanoTime() - dlStart
                    if (elapsedNs > 150_000_000L) {
                        liveDlMbps = (totalRead * 8.0) / (elapsedNs / 1_000_000_000.0) / 1_000_000.0
                    }
                    if (elapsedNs - lastUi > 120_000_000L) {
                        lastUi = elapsedNs
                        val p = 0.22f + 0.42f * (elapsedNs.toFloat() / maxDlNs).coerceIn(0f, 1f)
                        onStage("Testing download speed...", liveDlMbps, p)
                    }
                    if (elapsedNs >= maxDlNs) break
                }
            }
            dlConn.disconnect()
            val dlSec = ((System.nanoTime() - dlStart) / 1_000_000_000.0).coerceAtLeast(0.2)
            val downloadMbps = (totalRead * 8.0) / dlSec / 1_000_000.0

            // 3. Upload test (4 MB POST payload)
            onStage("Testing upload speed...", downloadMbps, 0.68f)
            val payloadSize = 4_000_000
            val payloadChunk = ByteArray(32 * 1024) { 0x5A }
            val ulConn = (URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(payloadSize)
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            val ulStart = System.nanoTime()
            var uploaded = 0L
            var lastUlUi = 0L
            var liveUlMbps = 0.0
            ulConn.outputStream.use { out ->
                while (uploaded < payloadSize) {
                    val toWrite = minOf(payloadChunk.size.toLong(), payloadSize - uploaded).toInt()
                    out.write(payloadChunk, 0, toWrite)
                    uploaded += toWrite
                    val elapsedNs = System.nanoTime() - ulStart
                    if (elapsedNs > 150_000_000L) {
                        liveUlMbps = (uploaded * 8.0) / (elapsedNs / 1_000_000_000.0) / 1_000_000.0
                    }
                    if (elapsedNs - lastUlUi > 120_000_000L) {
                        lastUlUi = elapsedNs
                        val p = 0.68f + 0.28f * (uploaded.toFloat() / payloadSize).coerceIn(0f, 1f)
                        onStage("Testing upload speed...", liveUlMbps, p)
                    }
                }
                out.flush()
            }
            runCatching { ulConn.responseCode; ulConn.inputStream.use { it.readBytes() } }
            ulConn.disconnect()
            val ulSec = ((System.nanoTime() - ulStart) / 1_000_000_000.0).coerceAtLeast(0.2)
            val uploadMbps = (uploaded * 8.0) / ulSec / 1_000_000.0

            onStage("Complete", downloadMbps, 1f)
            SpeedTestResult(
                timestampMs = System.currentTimeMillis(),
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                pingMs = avgPing,
                jitterMs = jitter
            )
        }
    }

    fun analyzeSecurity(devices: List<NetworkDevice>, gatewayLatencyMs: Int?): SecuritySummary {
        var score = 100
        val issues = mutableListOf<SecurityIssue>()

        val online = devices.filter { it.isOnline }
        val unknownCount = online.count { it.trustStatus == TrustStatus.UNKNOWN && !it.isGateway && !it.isThisDevice }
        if (unknownCount > 0) {
            score -= (unknownCount * 4).coerceAtMost(20)
            issues.add(
                SecurityIssue(
                    "$unknownCount untagged device${if (unknownCount > 1) "s" else ""}",
                    "Review and label unknown devices as Trusted, Family, or Guest.",
                    if (unknownCount >= 3) PortRisk.MEDIUM else PortRisk.LOW
                )
            )
        }

        val suspicious = online.filter { it.trustStatus == TrustStatus.SUSPICIOUS }
        if (suspicious.isNotEmpty()) {
            score -= 22
            issues.add(
                SecurityIssue(
                    "${suspicious.size} suspicious device${if (suspicious.size > 1) "s" else ""} online",
                    "Check router admin panel and block unauthorized MAC addresses.",
                    PortRisk.HIGH
                )
            )
        }

        online.forEach { d ->
            val highPorts = d.openPorts.filter { it.risk == PortRisk.HIGH }
            if (highPorts.any { it.port == 23 }) {
                score -= 12
                issues.add(
                    SecurityIssue(
                        "Telnet open on ${d.displayName}",
                        "Port 23 transmits logins in plaintext. Disable Telnet in router/device settings.",
                        PortRisk.HIGH
                    )
                )
            }
            if (d.openPorts.any { it.port == 7547 }) {
                score -= 3
                issues.add(
                    SecurityIssue(
                        "Port 7547 reachable on ${d.displayName}",
                        "Often used by TR-069/CWMP on ONTs or set-top boxes. Inspect inside NetPulse to verify before assuming risk.",
                        PortRisk.MEDIUM
                    )
                )
            }
            if (highPorts.any { it.port == 5555 }) {
                score -= 15
                issues.add(
                    SecurityIssue(
                        "ADB over Wi-Fi open on ${d.displayName}",
                        "Port 5555 allows remote Android shell access. Turn off wireless debugging when unused.",
                        PortRisk.HIGH
                    )
                )
            }
            if (highPorts.any { it.port == 21 }) {
                score -= 8
                issues.add(
                    SecurityIssue(
                        "Unencrypted FTP on ${d.displayName}",
                        "Port 21 exposes credentials in plaintext.",
                        PortRisk.MEDIUM
                    )
                )
            }
        }

        if (gatewayLatencyMs != null && gatewayLatencyMs > 50) {
            score -= 6
            issues.add(
                SecurityIssue(
                    "High router latency (${gatewayLatencyMs} ms)",
                    "Wi-Fi signal interference or router congestion may be affecting speeds.",
                    PortRisk.LOW
                )
            )
        }

        val finalScore = score.coerceIn(12, 100)
        val grade = when {
            finalScore >= 90 -> "A"
            finalScore >= 80 -> "B"
            finalScore >= 65 -> "C"
            finalScore >= 50 -> "D"
            else -> "F"
        }
        return SecuritySummary(finalScore, grade, issues.distinctBy { it.title })
    }
}
