package com.netpulse.scanner.monitor

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.netpulse.scanner.data.EventType
import com.netpulse.scanner.data.NetPulseRepository
import com.netpulse.scanner.data.NetworkEvent
import com.netpulse.scanner.data.ScanSpeed
import com.netpulse.scanner.network.DeviceDiscoveryEngine
import com.netpulse.scanner.network.DiagnosticsEngine
import com.netpulse.scanner.network.NetworkInfoProvider
import java.util.UUID
import java.util.concurrent.TimeUnit

class BackgroundMonitorWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = NetPulseRepository(applicationContext)
        val settings = repo.loadSettings()
        if (!settings.backgroundMonitorEnabled) return Result.success()

        val infoProvider = NetworkInfoProvider(applicationContext)
        val info = infoProvider.getCurrentNetworkInfo()
        if (!info.isConnected || info.connectionType != "Wi-Fi") return Result.success()

        val targetKey = info.networkKey

        if (settings.alertOnGatewayDown && info.gatewayIp.isNotBlank()) {
            val gwPing = DiagnosticsEngine.pingOnce(info.gatewayIp, 1500)
            if (gwPing == null) {
                val events = repo.loadEvents().toMutableList()
                events.add(
                    0,
                    NetworkEvent(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        networkKey = targetKey,
                        type = EventType.GATEWAY_ALERT,
                        title = "Router unreachable",
                        message = "Gateway ${info.gatewayIp} did not respond on ${info.displayNetworkName}.",
                        targetIp = info.gatewayIp
                    )
                )
                repo.saveEvents(events)
                AlertNotifier.notify(
                    applicationContext,
                    1002,
                    "Router unreachable",
                    "Gateway ${info.gatewayIp} did not respond on ${info.displayNetworkName}."
                )
            }
        }

        val allExisting = repo.loadDevices()
        val existingForNet = allExisting.filter { it.networkKey == targetKey }.associateBy { it.id }
        val engine = DeviceDiscoveryEngine(applicationContext)
        val (foundRaw, _) = engine.runFullScan(info, ScanSpeed.FAST, existingForNet) { _, _, _, _, _ -> }
        if (foundRaw.isEmpty()) return Result.success()

        val found = foundRaw.map { d ->
            val scopedId = if (d.id.startsWith("${targetKey}::")) d.id else "${targetKey}::${d.id}"
            d.copy(id = scopedId, networkKey = targetKey)
        }
        val newDevices = found.filter { it.isNewThisScan }
        val others = allExisting.filterNot { it.networkKey == targetKey }
        repo.saveDevices(others + found)

        if (settings.alertOnNewDevice && newDevices.isNotEmpty() && existingForNet.isNotEmpty()) {
            val events = repo.loadEvents().toMutableList()
            newDevices.forEach { d ->
                events.add(
                    0,
                    NetworkEvent(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        networkKey = targetKey,
                        type = EventType.NEW_DEVICE,
                        title = "New device on ${info.displayNetworkName}",
                        message = "${d.displayName} (${d.ip}) joined.",
                        targetIp = d.ip
                    )
                )
            }
            repo.saveEvents(events)
            val summary = if (newDevices.size == 1) {
                "${newDevices.first().displayName} (${newDevices.first().ip}) joined ${info.displayNetworkName}."
            } else {
                "${newDevices.size} new devices joined ${info.displayNetworkName}."
            }
            AlertNotifier.notify(applicationContext, 1001, "New device detected", summary)
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "netpulse_background_monitor"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val req = PeriodicWorkRequestBuilder<BackgroundMonitorWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .build()
                    )
                    .build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
