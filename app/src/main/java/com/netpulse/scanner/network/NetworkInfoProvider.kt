package com.netpulse.scanner.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.netpulse.scanner.data.NearbyWifiAp
import com.netpulse.scanner.data.NetworkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL

class NetworkInfoProvider(private val context: Context) {

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @Suppress("DEPRECATION")
    fun getCurrentNetworkInfo(): NetworkInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val activeNetwork = cm.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val linkProps = activeNetwork?.let { cm.getLinkProperties(it) }
        val locationGranted = hasLocationPermission()

        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        if (caps == null) {
            return NetworkInfo(
                isConnected = false,
                connectionType = "Disconnected",
                locationGranted = locationGranted
            )
        }

        val connType = when {
            isWifi -> "Wi-Fi"
            isEthernet -> "Ethernet"
            isCellular -> "Mobile Data"
            else -> "Connected"
        }

        // Extract IPv4 address + prefix from LinkProperties first (works reliably on Android 10-16)
        var localIp = ""
        var prefixLen = 24
        val linkAddr = linkProps?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        if (linkAddr != null) {
            localIp = linkAddr.address.hostAddress.orEmpty()
            prefixLen = linkAddr.prefixLength.coerceIn(8, 30)
        }

        // Fallback via NetworkInterface
        if (localIp.isBlank()) {
            val ifaceIp = findLocalIpv4()
            if (ifaceIp != null) {
                localIp = ifaceIp
            }
        }

        // Gateway from LinkProperties routes
        var gatewayIp = linkProps?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress.orEmpty()

        // WifiManager fallback for gateway / ssid / bssid / signal
        var ssid: String? = null
        var bssid: String? = null
        var linkSpeed = 0
        var freq = 0
        var rssi = -100

        if (isWifi) {
            val info = wm.connectionInfo
            if (info != null) {
                val rawSsid = info.ssid
                if (!rawSsid.isNullOrBlank() && rawSsid != "<unknown ssid>") {
                    ssid = rawSsid.trim('"')
                }
                val rawBssid = info.bssid
                if (!rawBssid.isNullOrBlank() && rawBssid != "02:00:00:00:00:00") {
                    bssid = rawBssid.uppercase()
                }
                linkSpeed = info.linkSpeed
                freq = info.frequency
                rssi = info.rssi
            }
            if (gatewayIp.isBlank()) {
                val gwInt = wm.dhcpInfo?.gateway ?: 0
                if (gwInt != 0) gatewayIp = intToIp(gwInt)
            }
        }

        // Fallback: guess .1 on same /24 if gateway still blank
        if (gatewayIp.isBlank() && localIp.contains(".")) {
            gatewayIp = localIp.substringBeforeLast(".") + ".1"
        }

        val dnsServers = linkProps?.dnsServers
            ?.filterIsInstance<Inet4Address>()
            ?.mapNotNull { it.hostAddress }
            ?.distinct()
            .orEmpty()

        val subnetMask = prefixToMask(prefixLen)
        val scanCidr = if (localIp.isNotBlank()) {
            val base = localIp.substringBeforeLast(".") + ".0"
            "$base/24"
        } else ""

        return NetworkInfo(
            isConnected = true,
            connectionType = connType,
            ssid = ssid ?: if (isWifi && !locationGranted) "Wi-Fi (grant Location to show name)" else if (isEthernet) "Wired Ethernet" else connType,
            bssid = bssid,
            localIp = localIp,
            gatewayIp = gatewayIp,
            subnetMask = subnetMask,
            prefixLength = prefixLen,
            scanCidr = scanCidr,
            dnsServers = dnsServers,
            linkSpeedMbps = linkSpeed,
            frequencyMhz = freq,
            rssiDbm = rssi,
            locationGranted = locationGranted,
            interfaceName = linkProps?.interfaceName
        )
    }

    suspend fun fetchPublicIpInfo(): Pair<String?, String?> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("https://ipinfo.io/json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("User-Agent", "NetPulse/1.0")
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val ip = json.optString("ip").takeIf { it.isNotBlank() }
                val org = json.optString("org").takeIf { it.isNotBlank() }
                    ?.replace(Regex("^AS\\d+\\s+"), "")
                ip to org
            } else {
                null to null
            }
        } catch (_: Exception) {
            null to null
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun scanNearbyWifi(currentBssid: String?): List<NearbyWifiAp> {
        if (!hasLocationPermission()) return emptyList()
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            // Trigger fresh scan if Android allows (throttled to 4 scans/2min by OS)
            runCatching { wm.startScan() }
            val results = wm.scanResults.orEmpty()
            results
                .filter { !it.BSSID.isNullOrBlank() }
                .sortedByDescending { it.level }
                .distinctBy { it.BSSID.uppercase() }
                .map { sr ->
                    val ssidName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        sr.wifiSsid?.toString()?.trim('"').takeUnless { it.isNullOrBlank() } ?: sr.SSID
                    } else {
                        sr.SSID
                    }.takeUnless { it.isNullOrBlank() } ?: "Hidden Network"
                    val freq = sr.frequency
                    val channel = when {
                        freq == 2484 -> 14
                        freq in 2412..2472 -> (freq - 2407) / 5
                        freq in 5180..5885 -> (freq - 5000) / 5
                        else -> 0
                    }
                    NearbyWifiAp(
                        ssid = ssidName,
                        bssid = sr.BSSID.uppercase(),
                        rssiDbm = sr.level,
                        frequencyMhz = freq,
                        channel = channel,
                        capabilities = sr.capabilities.orEmpty(),
                        isCurrent = !currentBssid.isNullOrBlank() && sr.BSSID.equals(currentBssid, ignoreCase = true)
                    )
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun findLocalIpv4(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun intToIp(ip: Int): String {
        return "${ip and 0xFF}.${ip shr 8 and 0xFF}.${ip shr 16 and 0xFF}.${ip shr 24 and 0xFF}"
    }

    private fun prefixToMask(prefix: Int): String {
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        return "${mask shr 24 and 0xFF}.${mask shr 16 and 0xFF}.${mask shr 8 and 0xFF}.${mask and 0xFF}"
    }
}
