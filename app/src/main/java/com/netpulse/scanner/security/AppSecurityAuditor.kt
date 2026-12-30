package com.netpulse.scanner.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class AppAuditEntry(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val targetSdk: Int,
    val installer: String?,
    val isSideloaded: Boolean,
    val isDebuggable: Boolean,
    val allowBackup: Boolean,
    val usesCleartext: Boolean,
    val riskyPermissions: List<String>,
    val certSha256: String,
    val riskScore: Int, // 0..100 (higher = riskier)
    val riskLevel: String, // LOW / MEDIUM / HIGH
    val warnings: List<String>
)

/**
 * Official, non-root Android App Security & Privacy Auditor using PackageManager.
 * Helps developers check their own apps (debuggable, allowBackup, cleartext, targetSdk)
 * and everyday users spot sideloaded or over-privileged apps.
 */
object AppSecurityAuditor {

    private val riskyPermLabels = mapOf(
        "android.permission.SYSTEM_ALERT_WINDOW" to "Overlay",
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "Accessibility",
        "android.permission.READ_SMS" to "Read SMS",
        "android.permission.RECEIVE_SMS" to "Receive SMS",
        "android.permission.RECORD_AUDIO" to "Microphone",
        "android.permission.CAMERA" to "Camera",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "Bg Location",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Install APKs",
        "android.permission.READ_CONTACTS" to "Contacts",
        "android.permission.READ_CALL_LOG" to "Call Log"
    )

    @Suppress("DEPRECATION")
    suspend fun scanInstalledUserApps(context: Context): List<AppAuditEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES

        val packages = runCatching { pm.getInstalledPackages(flags) }.getOrDefault(emptyList())
        val out = mutableListOf<AppAuditEntry>()

        for (pkg in packages) {
            val ai = pkg.applicationInfo ?: continue
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem) continue // focus on user-installed apps

            val appName = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg.packageName)
            val isDebuggable = (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val allowBackup = (ai.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
            val usesCleartext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                (ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0
            } else true

            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pm.getInstallSourceInfo(pkg.packageName).installingPackageName
                } else {
                    pm.getInstallerPackageName(pkg.packageName)
                }
            }.getOrNull()

            val isSideloaded = installer == null || installer !in setOf(
                "com.android.vending",
                "com.sec.android.app.samsungapps",
                "com.amazon.venezia"
            )

            val perms = pkg.requestedPermissions?.mapNotNull { riskyPermLabels[it] }?.distinct().orEmpty()
            val certBytes = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkg.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                } else {
                    pkg.signatures?.firstOrNull()?.toByteArray()
                }
            }.getOrNull()
            val sha256 = certBytes?.let { sha256Hex(it).take(23) + "…" } ?: "Unavailable"

            var risk = 0
            val warnings = mutableListOf<String>()
            if (isDebuggable) {
                risk += 35
                warnings.add("debuggable=true — never ship a release APK with debugging enabled.")
            }
            if (isSideloaded) {
                risk += 18
                warnings.add("Installed outside Play Store / Samsung Store (source: ${installer ?: "unknown"}). Verify origin.")
            }
            if (usesCleartext) {
                risk += 12
                warnings.add("usesCleartextTraffic=true — allows unencrypted http:// requests.")
            }
            if (allowBackup) {
                risk += 8
                warnings.add("allowBackup=true — app data can be included in backups.")
            }
            if (ai.targetSdkVersion < 31) {
                risk += 14
                warnings.add("Outdated targetSdk (${ai.targetSdkVersion}) — misses newer Android privacy restrictions.")
            }
            if ("Overlay" in perms && ("Read SMS" in perms || "Accessibility" in perms)) {
                risk += 25
                warnings.add("High-risk permission combo (${perms.joinToString(", ")}).")
            } else if (perms.size >= 4) {
                risk += 12
                warnings.add("Broad sensitive permissions (${perms.size}): ${perms.joinToString(", ")}.")
            }

            val finalRisk = risk.coerceIn(0, 100)
            val level = when {
                finalRisk >= 45 -> "HIGH"
                finalRisk >= 22 -> "MEDIUM"
                else -> "LOW"
            }

            out.add(
                AppAuditEntry(
                    appName = appName,
                    packageName = pkg.packageName,
                    versionName = pkg.versionName ?: "—",
                    targetSdk = ai.targetSdkVersion,
                    installer = installer,
                    isSideloaded = isSideloaded,
                    isDebuggable = isDebuggable,
                    allowBackup = allowBackup,
                    usesCleartext = usesCleartext,
                    riskyPermissions = perms,
                    certSha256 = sha256,
                    riskScore = finalRisk,
                    riskLevel = level,
                    warnings = warnings
                )
            )
        }

        out.sortedWith(compareByDescending<AppAuditEntry> { it.riskScore }.thenBy { it.appName.lowercase() })
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }
}
