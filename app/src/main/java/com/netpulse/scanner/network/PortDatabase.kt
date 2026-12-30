package com.netpulse.scanner.network

import com.netpulse.scanner.data.OpenPort
import com.netpulse.scanner.data.PortRisk

object PortDatabase {
    data class PortSpec(
        val port: Int,
        val service: String,
        val description: String,
        val risk: PortRisk
    )

    val specs: Map<Int, PortSpec> = listOf(
        PortSpec(20, "FTP-Data", "File Transfer Data (unencrypted)", PortRisk.HIGH),
        PortSpec(21, "FTP", "File Transfer Protocol (plaintext credentials)", PortRisk.HIGH),
        PortSpec(22, "SSH", "Secure Shell remote terminal", PortRisk.MEDIUM),
        PortSpec(23, "Telnet", "Insecure remote shell (plaintext)", PortRisk.HIGH),
        PortSpec(25, "SMTP", "Mail relay service", PortRisk.MEDIUM),
        PortSpec(53, "DNS", "Domain Name System resolver", PortRisk.LOW),
        PortSpec(67, "DHCP", "Dynamic IP assignment server", PortRisk.LOW),
        PortSpec(69, "TFTP", "Trivial FTP (unauthenticated)", PortRisk.HIGH),
        PortSpec(80, "HTTP", "Web admin or HTTP server (unencrypted)", PortRisk.MEDIUM),
        PortSpec(110, "POP3", "Email retrieval service", PortRisk.MEDIUM),
        PortSpec(123, "NTP", "Network time synchronization", PortRisk.LOW),
        PortSpec(135, "MS-RPC", "Windows RPC endpoint mapper", PortRisk.MEDIUM),
        PortSpec(139, "NetBIOS", "Windows file/name sharing", PortRisk.HIGH),
        PortSpec(143, "IMAP", "Email access service", PortRisk.MEDIUM),
        PortSpec(161, "SNMP", "Network device management", PortRisk.HIGH),
        PortSpec(443, "HTTPS", "Encrypted web admin / HTTPS server", PortRisk.LOW),
        PortSpec(445, "SMB", "Windows/Samba file sharing", PortRisk.HIGH),
        PortSpec(515, "LPD", "Line printer daemon", PortRisk.LOW),
        PortSpec(548, "AFP", "Apple Filing Protocol", PortRisk.MEDIUM),
        PortSpec(554, "RTSP", "IP camera / CCTV video stream", PortRisk.HIGH),
        PortSpec(631, "IPP", "Internet Printing Protocol", PortRisk.LOW),
        PortSpec(993, "IMAPS", "Encrypted email access", PortRisk.LOW),
        PortSpec(1433, "MSSQL", "Microsoft SQL Server", PortRisk.HIGH),
        PortSpec(1723, "PPTP", "Legacy VPN protocol", PortRisk.HIGH),
        PortSpec(1883, "MQTT", "Smart home IoT broker", PortRisk.MEDIUM),
        PortSpec(1900, "SSDP", "UPnP device discovery", PortRisk.LOW),
        PortSpec(2049, "NFS", "Network file system", PortRisk.HIGH),
        PortSpec(2222, "SSH-Alt", "Alternate SSH service", PortRisk.MEDIUM),
        PortSpec(3000, "Web App", "Local dashboard / Node service", PortRisk.LOW),
        PortSpec(3306, "MySQL", "Database server", PortRisk.HIGH),
        PortSpec(3389, "RDP", "Windows Remote Desktop", PortRisk.HIGH),
        PortSpec(37777, "Dahua", "Dahua / CP Plus DVR management port", PortRisk.HIGH),
        PortSpec(5000, "UPnP/API", "Synology / Flask / AirPlay control", PortRisk.LOW),
        PortSpec(5001, "HTTPS-API", "Synology / Web management HTTPS", PortRisk.LOW),
        PortSpec(5353, "mDNS", "Zero-conf Bonjour discovery", PortRisk.LOW),
        PortSpec(5432, "PostgreSQL", "Database server", PortRisk.HIGH),
        PortSpec(5555, "ADB", "Android Debug Bridge over TCP", PortRisk.HIGH),
        PortSpec(5900, "VNC", "Remote desktop screen sharing", PortRisk.HIGH),
        PortSpec(6379, "Redis", "In-memory cache / database", PortRisk.HIGH),
        PortSpec(6668, "Tuya-IoT", "Smart bulb / plug local control", PortRisk.LOW),
        PortSpec(7000, "AirPlay", "Apple AirPlay streaming receiver", PortRisk.LOW),
        PortSpec(7547, "TR-069?", "Suspected CWMP / management port (verify)", PortRisk.MEDIUM),
        PortSpec(8000, "HTTP-Alt", "Web service / CCTV web port", PortRisk.MEDIUM),
        PortSpec(8008, "Cast-HTTP", "Chromecast / Android TV control", PortRisk.LOW),
        PortSpec(8009, "Cast-TLS", "Google Cast encrypted control", PortRisk.LOW),
        PortSpec(8080, "HTTP-Proxy", "Alternate web / router UI", PortRisk.MEDIUM),
        PortSpec(8081, "HTTP-Alt", "Alternate web interface", PortRisk.MEDIUM),
        PortSpec(8123, "HomeAssist", "Home Assistant web UI", PortRisk.LOW),
        PortSpec(8291, "WinBox", "MikroTik RouterOS management", PortRisk.MEDIUM),
        PortSpec(8443, "HTTPS-Alt", "Alternate encrypted web UI", PortRisk.LOW),
        PortSpec(8883, "MQTTS", "Encrypted IoT broker", PortRisk.LOW),
        PortSpec(8888, "HTTP-Dev", "Local web service", PortRisk.LOW),
        PortSpec(9000, "API/Admin", "Service or DVR management", PortRisk.MEDIUM),
        PortSpec(9090, "Web-Admin", "Monitoring / Prometheus / Admin UI", PortRisk.LOW),
        PortSpec(9100, "JetDirect", "Raw network printer port", PortRisk.LOW),
        PortSpec(32400, "Plex", "Plex Media Server", PortRisk.LOW),
        PortSpec(49152, "UPnP", "UPnP / router service", PortRisk.LOW),
        PortSpec(62078, "iPhone-Sync", "Apple iOS Lockdown service", PortRisk.LOW)
    ).associateBy { it.port }

    // High-signal ports probed during subnet sweep to detect sleepy/ICMP-blocking devices
    val sweepPorts = intArrayOf(
        80, 443, 53, 22, 445, 139, 554, 8008, 8009,
        8080, 8443, 9100, 62078, 5000, 7000, 6668, 5555, 32400, 23
    )

    // Quick discovery fingerprint ports for already-detected devices
    val deviceFingerprintPorts = listOf(
        21, 22, 23, 53, 80, 139, 443, 445, 548, 554, 631,
        1883, 3000, 3389, 5000, 5001, 5555, 5900, 6668, 7000,
        7547, 8000, 8008, 8009, 8080, 8123, 8291, 8443, 9100,
        32400, 37777, 62078
    )

    val commonPorts = listOf(
        21, 22, 23, 25, 53, 80, 110, 135, 139, 143, 443, 445,
        548, 554, 631, 993, 1433, 1723, 1883, 2049, 2222, 3000,
        3306, 3389, 5000, 5001, 5432, 5555, 5900, 6379, 6668,
        7000, 7547, 8000, 8008, 8009, 8080, 8081, 8123, 8291,
        8443, 8883, 8888, 9000, 9090, 9100, 32400, 37777, 62078
    )

    val cameraAndIotPorts = listOf(
        23, 80, 443, 554, 1883, 5000, 5555, 6668, 8000, 8080,
        8123, 8443, 8554, 8883, 9000, 34567, 37777
    )

    val webAdminPorts = listOf(
        21, 22, 23, 53, 80, 443, 7547, 8000, 8080, 8081, 8291, 8443, 8888, 9090
    )

    fun describe(port: Int, banner: String? = null): OpenPort {
        val spec = specs[port]
        return if (spec != null) {
            OpenPort(spec.port, spec.service, spec.description, spec.risk, banner)
        } else {
            OpenPort(port, "Port $port", "Custom TCP service", PortRisk.LOW, banner)
        }
    }
}
