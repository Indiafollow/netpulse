package com.netpulse.scanner.network

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TrafficSnapshot(
    val downBytesPerSec: Long = 0L,
    val upBytesPerSec: Long = 0L,
    val sessionRxBytes: Long = 0L,
    val sessionTxBytes: Long = 0L,
    val totalWifiRxBytes: Long = 0L,
    val totalWifiTxBytes: Long = 0L,
    val rxPackets: Long = 0L,
    val txPackets: Long = 0L
)

data class AppTrafficUsage(
    val packageName: String,
    val appName: String,
    val rxBytes: Long,
    val txBytes: Long
) {
    val totalBytes: Long get() = rxBytes + txBytes
}

object TrafficMonitorEngine {

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun readCounters(): TrafficCounters {
        val totalRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val totalTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        val mobRx = TrafficStats.getMobileRxBytes().coerceAtLeast(0L)
        val mobTx = TrafficStats.getMobileTxBytes().coerceAtLeast(0L)
        val wifiRx = (totalRx - mobRx).coerceAtLeast(0L)
        val wifiTx = (totalTx - mobTx).coerceAtLeast(0L)
        return TrafficCounters(
            totalRx = totalRx,
            totalTx = totalTx,
            wifiRx = wifiRx,
            wifiTx = wifiTx,
            rxPackets = TrafficStats.getTotalRxPackets().coerceAtLeast(0L),
            txPackets = TrafficStats.getTotalTxPackets().coerceAtLeast(0L)
        )
    }

    data class TrafficCounters(
        val totalRx: Long,
        val totalTx: Long,
        val wifiRx: Long,
        val wifiTx: Long,
        val rxPackets: Long,
        val txPackets: Long
    )

    @Suppress("DEPRECATION")
    suspend fun queryTopWifiAppsLast24h(context: Context): List<AppTrafficUsage> = withContext(Dispatchers.IO) {
        if (!hasUsageStatsPermission(context)) return@withContext emptyList()
        return@withContext runCatching {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val pm = context.packageManager
            val endMs = System.currentTimeMillis()
            val startMs = endMs - 24L * 60L * 60L * 1000L
            val bucket = NetworkStats.Bucket()
            val usageByUid = mutableMapOf<Int, Pair<Long, Long>>()

            val stats = nsm.querySummary(ConnectivityManager.TYPE_WIFI, null, startMs, endMs)
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val uid = bucket.uid
                if (uid < 1000) continue
                val prev = usageByUid[uid] ?: (0L to 0L)
                usageByUid[uid] = (prev.first + bucket.rxBytes) to (prev.second + bucket.txBytes)
            }
            stats.close()

            usageByUid.entries
                .filter { it.value.first + it.value.second > 50_000L }
                .sortedByDescending { it.value.first + it.value.second }
                .take(15)
                .mapNotNull { (uid, pair) ->
                    val pkgs = pm.getPackagesForUid(uid) ?: return@mapNotNull null
                    val pkg = pkgs.firstOrNull() ?: return@mapNotNull null
                    val label = runCatching {
                        val ai = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                        pm.getApplicationLabel(ai).toString()
                    }.getOrElse {
                        runCatching {
                            @Suppress("DEPRECATION")
                            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                        }.getOrDefault(pkg.substringAfterLast('.'))
                    }
                    AppTrafficUsage(
                        packageName = pkg,
                        appName = label,
                        rxBytes = pair.first,
                        txBytes = pair.second
                    )
                }
        }.getOrDefault(emptyList())
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1_073_741_824 -> "%.2f GB".format(b / 1_073_741_824)
            b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576)
            b >= 1024 -> "%.0f KB".format(b / 1024)
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }

    fun formatRate(bytesPerSec: Long): String {
        val bps = bytesPerSec.coerceAtLeast(0L).toDouble() * 8.0
        return when {
            bps >= 1_000_000 -> "%.2f Mbps".format(bps / 1_000_000)
            bps >= 1_000 -> "%.0f Kbps".format(bps / 1_000)
            else -> "${bytesPerSec.coerceAtLeast(0L)} B/s"
        }
    }
}
