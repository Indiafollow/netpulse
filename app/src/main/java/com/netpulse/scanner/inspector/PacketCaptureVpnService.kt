package com.netpulse.scanner.inspector

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.netpulse.scanner.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Authorized, opt-in local packet capture using Android's official VpnService API.
 * Captures ONLY this device's own IPv4 traffic (excludes NetPulse itself via
 * addDisallowedApplication) — no root required, no ARP/DNS spoofing, no interception
 * of other Wi-Fi devices. Writes standard PCAP (linktype 101 = Raw IPv4) files.
 */
class PacketCaptureVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var tunOut: FileOutputStream? = null
    private var pcapOut: BufferedOutputStream? = null

    private val runningFlag = AtomicBoolean(false)
    private val tunWriteLock = Any()
    private val pcapLock = Any()
    private val bufferLock = Any()
    private val packetIdSeq = AtomicLong(1L)

    private val executor = Executors.newCachedThreadPool()
    private val udpFlows = ConcurrentHashMap<String, UdpFlow>()
    private val tcpFlows = ConcurrentHashMap<String, TcpFlow>()

    private data class UdpFlow(
        val key: String,
        val clientIp: String,
        val clientPort: Int,
        val remoteIp: String,
        val remotePort: Int,
        val socket: DatagramSocket,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
    )

    private class TcpFlow(
        val key: String,
        val clientIp: String,
        val clientPort: Int,
        val remoteIp: String,
        val remotePort: Int,
        val initialClientSeq: Long
    ) {
        val lock = Any()
        @Volatile var socket: Socket? = null
        @Volatile var clientNextSeq: Long = (initialClientSeq + 1L) and 0xFFFFFFFFL
        @Volatile var serverSeq: Long = (abs(System.nanoTime()) and 0x7FFFFFFFL)
        @Volatile var established: Boolean = false
        @Volatile var closed: Boolean = false
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCaptureInternal()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!runningFlag.get()) {
            startForegroundCompat()
            startCaptureInternal()
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopCaptureInternal()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopCaptureInternal()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Packet Capture",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active local IPv4 packet capture session"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, PacketCaptureVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("NetPulse Packet Capture Active")
            .setContentText("Recording this phone's IPv4 traffic to local PCAP")
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .build()
    }

    private fun startCaptureInternal() {
        try {
            val builder = Builder()
                .setSession("NetPulse Packet Capture")
                .addAddress(VPN_CLIENT_IP, 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .setMtu(VPN_MTU)

            runCatching { builder.addDisallowedApplication(packageName) }

            val pfd = builder.establish()
            if (pfd == null) {
                _statusMessage.value = "Could not establish VPN interface (revoked or denied)."
                stopSelf()
                return
            }

            vpnInterface = pfd
            tunOut = FileOutputStream(pfd.fileDescriptor)
            openNewPcapFile()

            runningFlag.set(true)
            _running.value = true
            _statusMessage.value = "Capturing local IPv4 packets (loopback TUN)"

            executor.execute { readTunLoop(pfd) }
        } catch (e: Exception) {
            _statusMessage.value = "Capture start failed: ${e.message ?: e.javaClass.simpleName}"
            stopCaptureInternal()
            stopSelf()
        }
    }

    private fun openNewPcapFile() {
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        // Clean up very old capture files so cache stays tidy
        dir.listFiles { f -> f.name.startsWith("netpulse_capture_") && f.name.endsWith(".pcap") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(5)
            ?.forEach { runCatching { it.delete() } }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "netpulse_capture_$stamp.pcap")
        val bos = BufferedOutputStream(FileOutputStream(file), 16 * 1024)
        bos.write(PacketProtocolParser.pcapGlobalHeader())
        bos.flush()
        synchronized(pcapLock) {
            pcapOut = bos
            activePcapFile = file
        }
    }

    private fun readTunLoop(pfd: ParcelFileDescriptor) {
        val tunIn = FileInputStream(pfd.fileDescriptor)
        val buffer = ByteArray(32_767)
        try {
            while (runningFlag.get()) {
                val len = tunIn.read(buffer)
                if (len < 0) break
                if (len == 0) continue

                val pktBytes = buffer.copyOf(len)
                val parsed = PacketProtocolParser.parseIpv4Packet(pktBytes, len) ?: continue
                recordPacket(pktBytes, parsed, PacketDirection.OUT)

                when (parsed.protocolNum) {
                    17 -> handleOutboundUdp(pktBytes, parsed)
                    6 -> handleOutboundTcp(pktBytes, parsed)
                }
            }
        } catch (_: Exception) {
            // Expected when TUN descriptor is closed on stop
        } finally {
            stopCaptureInternal()
        }
    }

    private fun handleOutboundUdp(raw: ByteArray, parsed: PacketProtocolParser.ParsedIpv4) {
        val key = "${parsed.srcIp}:${parsed.srcPort}->${parsed.dstIp}:${parsed.dstPort}"
        val now = System.currentTimeMillis()
        var flow = udpFlows[key]

        if (flow == null || flow.socket.isClosed) {
            pruneUdpFlowsIfNeeded()
            val sock = try {
                DatagramSocket().apply {
                    protect(this)
                    soTimeout = 10_000
                }
            } catch (_: Exception) {
                return
            }
            flow = UdpFlow(
                key = key,
                clientIp = parsed.srcIp,
                clientPort = parsed.srcPort,
                remoteIp = parsed.dstIp,
                remotePort = parsed.dstPort,
                socket = sock,
                lastActiveMs = now
            )
            udpFlows[key] = flow
            executor.execute { readUdpReplyLoop(flow) }
        }

        flow.lastActiveMs = now
        if (parsed.payloadLength <= 0) return
        val payload = raw.copyOfRange(parsed.payloadOffset, parsed.payloadOffset + parsed.payloadLength)
        executor.execute {
            runCatching {
                val dstAddr = InetAddress.getByName(flow.remoteIp)
                val dg = DatagramPacket(payload, payload.size, dstAddr, flow.remotePort)
                flow.socket.send(dg)
            }
        }
    }

    private fun readUdpReplyLoop(flow: UdpFlow) {
        val buf = ByteArray(4096)
        try {
            while (runningFlag.get() && !flow.socket.isClosed) {
                val dp = DatagramPacket(buf, buf.size)
                flow.socket.receive(dp)
                flow.lastActiveMs = System.currentTimeMillis()
                val replyPayload = dp.data.copyOfRange(dp.offset, dp.offset + dp.length)
                val replyPkt = PacketProtocolParser.buildIpv4UdpPacket(
                    srcIp = flow.remoteIp,
                    srcPort = flow.remotePort,
                    dstIp = flow.clientIp,
                    dstPort = flow.clientPort,
                    payload = replyPayload
                )
                writeToTunAndRecord(replyPkt)
            }
        } catch (_: Exception) {
            // Timeout or socket closed
        } finally {
            udpFlows.remove(flow.key)
            runCatching { flow.socket.close() }
        }
    }

    private fun handleOutboundTcp(raw: ByteArray, parsed: PacketProtocolParser.ParsedIpv4) {
        val flags = parsed.tcpFlagsByte
        val isSyn = (flags and FLAG_SYN) != 0
        val isAck = (flags and FLAG_ACK) != 0
        val isFin = (flags and FLAG_FIN) != 0
        val isRst = (flags and FLAG_RST) != 0
        val key = "${parsed.srcIp}:${parsed.srcPort}->${parsed.dstIp}:${parsed.dstPort}"

        if (isRst) {
            closeTcpFlow(key)
            return
        }

        if (isSyn && !isAck) {
            // New TCP connection handshake
            closeTcpFlow(key)
            pruneTcpFlowsIfNeeded()
            val flow = TcpFlow(
                key = key,
                clientIp = parsed.srcIp,
                clientPort = parsed.srcPort,
                remoteIp = parsed.dstIp,
                remotePort = parsed.dstPort,
                initialClientSeq = parsed.tcpSeq
            )
            tcpFlows[key] = flow
            executor.execute { connectAndRelayTcp(flow) }
            return
        }

        val flow = tcpFlows[key] ?: return
        flow.lastActiveMs = System.currentTimeMillis()

        if (parsed.payloadLength > 0) {
            val payload = raw.copyOfRange(parsed.payloadOffset, parsed.payloadOffset + parsed.payloadLength)
            val pktEndSeq = (parsed.tcpSeq + parsed.payloadLength.toLong()) and 0xFFFFFFFFL
            val ackToSend: Long?
            var socketOut: java.io.OutputStream? = null

            synchronized(flow.lock) {
                if (flow.closed || !flow.established) return
                val diff = seqDiff(pktEndSeq, flow.clientNextSeq)
                if (diff > 0) {
                    flow.clientNextSeq = pktEndSeq
                }
                ackToSend = flow.clientNextSeq
                socketOut = runCatching { flow.socket?.getOutputStream() }.getOrNull()
            }

            val sockOut = socketOut
            if (sockOut != null && ackToSend != null) {
                val ok = runCatching {
                    sockOut.write(payload)
                    sockOut.flush()
                    true
                }.getOrDefault(false)
                if (ok) {
                    sendTcpPacket(flow, FLAG_ACK, ByteArray(0), ackToSend)
                } else {
                    sendTcpPacket(flow, FLAG_RST or FLAG_ACK, ByteArray(0), ackToSend)
                    closeTcpFlow(key)
                }
            }
        }

        if (isFin) {
            val ackVal: Long
            synchronized(flow.lock) {
                val finEndSeq = (parsed.tcpSeq + parsed.payloadLength.toLong() + 1L) and 0xFFFFFFFFL
                if (seqDiff(finEndSeq, flow.clientNextSeq) > 0) {
                    flow.clientNextSeq = finEndSeq
                }
                ackVal = flow.clientNextSeq
            }
            sendTcpPacket(flow, FLAG_FIN or FLAG_ACK, ByteArray(0), ackVal)
            closeTcpFlow(key)
        }
    }

    private fun connectAndRelayTcp(flow: TcpFlow) {
        val sock = Socket()
        try {
            if (!protect(sock)) {
                sendTcpPacket(flow, FLAG_RST or FLAG_ACK, ByteArray(0), flow.clientNextSeq)
                closeTcpFlow(flow.key)
                return
            }
            sock.tcpNoDelay = true
            sock.soTimeout = 30_000
            sock.connect(InetSocketAddress(flow.remoteIp, flow.remotePort), 5_000)

            synchronized(flow.lock) {
                if (flow.closed || !runningFlag.get()) {
                    runCatching { sock.close() }
                    return
                }
                flow.socket = sock
                flow.established = true
                val synAckPkt = PacketProtocolParser.buildIpv4TcpPacket(
                    srcIp = flow.remoteIp,
                    srcPort = flow.remotePort,
                    dstIp = flow.clientIp,
                    dstPort = flow.clientPort,
                    seq = flow.serverSeq,
                    ack = flow.clientNextSeq,
                    flags = FLAG_SYN or FLAG_ACK
                )
                flow.serverSeq = (flow.serverSeq + 1L) and 0xFFFFFFFFL
                writeToTunAndRecord(synAckPkt)
            }

            // Read downstream bytes from remote server and forward back to TUN
            val inp = sock.getInputStream()
            val buf = ByteArray(TCP_CHUNK_SIZE)
            while (runningFlag.get() && !flow.closed) {
                val n = inp.read(buf)
                if (n < 0) {
                    // Remote closed cleanly — send FIN|ACK
                    sendTcpPacket(flow, FLAG_FIN or FLAG_ACK, ByteArray(0), flow.clientNextSeq)
                    synchronized(flow.lock) {
                        flow.serverSeq = (flow.serverSeq + 1L) and 0xFFFFFFFFL
                    }
                    break
                }
                if (n == 0) continue
                flow.lastActiveMs = System.currentTimeMillis()
                val chunk = buf.copyOf(n)
                synchronized(flow.lock) {
                    if (flow.closed) return
                    val pkt = PacketProtocolParser.buildIpv4TcpPacket(
                        srcIp = flow.remoteIp,
                        srcPort = flow.remotePort,
                        dstIp = flow.clientIp,
                        dstPort = flow.clientPort,
                        seq = flow.serverSeq,
                        ack = flow.clientNextSeq,
                        flags = FLAG_PSH or FLAG_ACK,
                        payload = chunk
                    )
                    flow.serverSeq = (flow.serverSeq + chunk.size.toLong()) and 0xFFFFFFFFL
                    writeToTunAndRecord(pkt)
                }
            }
        } catch (_: Exception) {
            if (!flow.closed) {
                sendTcpPacket(flow, FLAG_RST or FLAG_ACK, ByteArray(0), flow.clientNextSeq)
            }
        } finally {
            closeTcpFlow(flow.key)
            runCatching { sock.close() }
        }
    }

    private fun sendTcpPacket(flow: TcpFlow, flags: Int, payload: ByteArray, ack: Long) {
        val seq = synchronized(flow.lock) { flow.serverSeq }
        val pkt = PacketProtocolParser.buildIpv4TcpPacket(
            srcIp = flow.remoteIp,
            srcPort = flow.remotePort,
            dstIp = flow.clientIp,
            dstPort = flow.clientPort,
            seq = seq,
            ack = ack,
            flags = flags,
            payload = payload
        )
        writeToTunAndRecord(pkt)
    }

    private fun writeToTunAndRecord(ipv4Pkt: ByteArray) {
        val out = tunOut ?: return
        val ok = synchronized(tunWriteLock) {
            if (!runningFlag.get()) return@synchronized false
            runCatching {
                out.write(ipv4Pkt)
                out.flush()
                true
            }.getOrDefault(false)
        }
        if (ok) {
            PacketProtocolParser.parseIpv4Packet(ipv4Pkt, ipv4Pkt.size)?.let { parsed ->
                recordPacket(ipv4Pkt, parsed, PacketDirection.IN)
            }
        }
    }

    private fun recordPacket(
        rawBytes: ByteArray,
        parsed: PacketProtocolParser.ParsedIpv4,
        direction: PacketDirection
    ) {
        val now = System.currentTimeMillis()
        // Write raw IPv4 packet to PCAP file
        synchronized(pcapLock) {
            runCatching {
                val bos = pcapOut ?: return@runCatching
                bos.write(PacketProtocolParser.pcapPacketRecord(now, rawBytes))
                if ((packetIdSeq.get() % 8L) == 0L) bos.flush()
            }
        }

        val cappedBytes = if (rawBytes.size > VPN_MTU) rawBytes.copyOf(VPN_MTU) else rawBytes
        val cap = CapturedPacket(
            id = packetIdSeq.getAndIncrement(),
            timestampMs = now,
            direction = direction,
            protocol = parsed.protocol,
            srcIp = parsed.srcIp,
            srcPort = parsed.srcPort,
            dstIp = parsed.dstIp,
            dstPort = parsed.dstPort,
            length = parsed.totalLength,
            tcpFlags = parsed.tcpFlagsLabel,
            summary = parsed.summary,
            dnsQuery = parsed.dnsQuery,
            dnsAnswers = parsed.dnsAnswers,
            tlsSni = parsed.tlsSni,
            httpPreview = parsed.httpPreview,
            rawBytes = cappedBytes
        )

        synchronized(bufferLock) {
            _totalPacketCount.value = _totalPacketCount.value + 1L
            _totalBytes.value = _totalBytes.value + parsed.totalLength.toLong()
            _packets.value = (listOf(cap) + _packets.value).take(MAX_PACKETS)
            if (parsed.protocol == PacketProtocol.DNS && !parsed.dnsQuery.isNullOrBlank()) {
                val entry = DnsLogEntry(
                    timestampMs = now,
                    domain = parsed.dnsQuery,
                    resolvedIps = parsed.dnsAnswers,
                    direction = direction
                )
                _dnsLogs.value = (listOf(entry) + _dnsLogs.value).take(MAX_DNS_LOGS)
            }
        }
    }

    private fun closeTcpFlow(key: String) {
        val flow = tcpFlows.remove(key) ?: return
        synchronized(flow.lock) {
            flow.closed = true
            runCatching { flow.socket?.close() }
            flow.socket = null
        }
    }

    private fun pruneUdpFlowsIfNeeded() {
        if (udpFlows.size < MAX_UDP_FLOWS) return
        val oldest = udpFlows.values.minByOrNull { it.lastActiveMs } ?: return
        udpFlows.remove(oldest.key)
        runCatching { oldest.socket.close() }
    }

    private fun pruneTcpFlowsIfNeeded() {
        if (tcpFlows.size < MAX_TCP_FLOWS) return
        val oldest = tcpFlows.values.minByOrNull { it.lastActiveMs } ?: return
        closeTcpFlow(oldest.key)
    }

    private fun seqDiff(a: Long, b: Long): Int = ((a - b) and 0xFFFFFFFFL).toInt()

    private fun stopCaptureInternal() {
        if (!runningFlag.getAndSet(false) && vpnInterface == null) return
        _running.value = false
        _statusMessage.value = "Capture stopped — direct routing restored"

        udpFlows.values.forEach { runCatching { it.socket.close() } }
        udpFlows.clear()

        tcpFlows.values.forEach { flow ->
            synchronized(flow.lock) {
                flow.closed = true
                runCatching { flow.socket?.close() }
                flow.socket = null
            }
        }
        tcpFlows.clear()

        synchronized(tunWriteLock) {
            runCatching { tunOut?.close() }
            tunOut = null
        }
        runCatching { vpnInterface?.close() }
        vpnInterface = null

        synchronized(pcapLock) {
            runCatching {
                pcapOut?.flush()
                pcapOut?.close()
            }
            pcapOut = null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { stopForeground(true) }
        }
    }

    companion object {
        const val ACTION_START = "com.netpulse.scanner.inspector.ACTION_START_CAPTURE"
        const val ACTION_STOP = "com.netpulse.scanner.inspector.ACTION_STOP_CAPTURE"

        private const val CHANNEL_ID = "netpulse_packet_capture"
        private const val NOTIFICATION_ID = 5001
        private const val VPN_CLIENT_IP = "10.0.0.2"
        private const val VPN_MTU = 1500
        private const val TCP_CHUNK_SIZE = 1360
        private const val MAX_UDP_FLOWS = 80
        private const val MAX_TCP_FLOWS = 80
        private const val MAX_PACKETS = 400
        private const val MAX_DNS_LOGS = 200

        private const val FLAG_FIN = 0x01
        private const val FLAG_SYN = 0x02
        private const val FLAG_RST = 0x04
        private const val FLAG_PSH = 0x08
        private const val FLAG_ACK = 0x10

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _statusMessage = MutableStateFlow("Ready — tap Start Capture to inspect this phone's packets")
        val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

        private val _packets = MutableStateFlow<List<CapturedPacket>>(emptyList())
        val packets: StateFlow<List<CapturedPacket>> = _packets.asStateFlow()

        private val _dnsLogs = MutableStateFlow<List<DnsLogEntry>>(emptyList())
        val dnsLogs: StateFlow<List<DnsLogEntry>> = _dnsLogs.asStateFlow()

        private val _totalPacketCount = MutableStateFlow(0L)
        val totalPacketCount: StateFlow<Long> = _totalPacketCount.asStateFlow()

        private val _totalBytes = MutableStateFlow(0L)
        val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

        @Volatile
        var activePcapFile: File? = null
            private set

        fun clearBuffers() {
            _packets.value = emptyList()
            _dnsLogs.value = emptyList()
            _totalPacketCount.value = 0L
            _totalBytes.value = 0L
        }

        fun startCapture(context: Context) {
            val intent = Intent(context, PacketCaptureVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopCapture(context: Context) {
            val intent = Intent(context, PacketCaptureVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
