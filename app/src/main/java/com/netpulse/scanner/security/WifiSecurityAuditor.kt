package com.netpulse.scanner.security

import com.netpulse.scanner.data.NearbyWifiAp
import com.netpulse.scanner.data.NetworkInfo
import kotlin.math.log2

enum class SecSeverity {
    GOOD,
    INFO,
    WARN,
    HIGH
}

data class SecurityFindingCard(
    val id: String,
    val title: String,
    val detail: String,
    val fixHint: String? = null,
    val severity: SecSeverity
)

data class WifiSecurityReport(
    val grade: String,
    val score: Int,
    val encryptionLabel: String,
    val wpsEnabled: Boolean,
    val pmfAdvertised: Boolean,
    val duplicateSsidCount: Int,
    val findings: List<SecurityFindingCard>
)

data class PasswordStrengthResult(
    val score: Int,       // 0..100
    val label: String,    // Very Weak / Weak / Fair / Strong / Very Strong
    val entropyBits: Int,
    val tips: List<String>
)

/**
 * Passive, non-root Wi-Fi security self-auditor (zero attacks, zero frame injection).
 * Checks official ScanResult capabilities, duplicate/Evil-Twin SSID anomalies, DNS sanity,
 * and provides an offline Wi-Fi passphrase strength checker.
 */
object WifiSecurityAuditor {

    private val commonWeakPasswords = setOf(
        "12345678", "123456789", "1234567890", "password", "password123", "qwerty123",
        "admin123", "11111111", "00000000", "87654321", "iloveyou", "welcome1", "abc12345"
    )

    private val knownTrustedDns = setOf(
        "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9", "149.112.112.112",
        "208.67.222.222", "208.67.220.220", "94.140.14.14", "94.140.15.15"
    )

    fun audit(
        networkInfo: NetworkInfo,
        nearbyAps: List<NearbyWifiAp>,
        savedBssid: String? = null
    ): WifiSecurityReport {
        val findings = mutableListOf<SecurityFindingCard>()
        var score = 100

        val currentAp = nearbyAps.firstOrNull { it.isCurrent }
            ?: networkInfo.bssid?.let { b -> nearbyAps.firstOrNull { it.bssid.equals(b, true) } }
            ?: networkInfo.ssid?.let { s -> nearbyAps.firstOrNull { it.ssid.equals(s, true) } }

        val caps = currentAp?.capabilities.orEmpty().uppercase()
        val encLabel = classifyEncryption(caps, hasApData = currentAp != null)

        when {
            encLabel == "Open (No Password)" -> {
                score -= 45
                findings.add(
                    SecurityFindingCard(
                        id = "enc_open",
                        title = "Open Wi-Fi — No Encryption",
                        detail = "Anyone nearby can connect and see unencrypted network traffic.",
                        fixHint = "Router admin → Wireless Security → Enable WPA2-AES or WPA3-SAE with a 12+ character password.",
                        severity = SecSeverity.HIGH
                    )
                )
            }
            encLabel == "WEP" -> {
                score -= 40
                findings.add(
                    SecurityFindingCard(
                        id = "enc_wep",
                        title = "Obsolete WEP Encryption",
                        detail = "WEP can be broken in minutes with old tools. Do not use it.",
                        fixHint = "Switch router wireless mode to WPA2-PSK (AES/CCMP) or WPA3-SAE.",
                        severity = SecSeverity.HIGH
                    )
                )
            }
            "TKIP" in caps -> {
                score -= 22
                findings.add(
                    SecurityFindingCard(
                        id = "enc_tkip",
                        title = "Legacy TKIP Cipher Enabled",
                        detail = "TKIP is deprecated and weaker than AES/CCMP.",
                        fixHint = "Set router encryption to AES (CCMP) only — turn off TKIP.",
                        severity = SecSeverity.WARN
                    )
                )
            }
            "WPA3" in caps || "SAE" in caps -> {
                findings.add(
                    SecurityFindingCard(
                        id = "enc_wpa3",
                        title = "Modern WPA3 Encryption Active",
                        detail = "Strong protection against offline password guessing attacks.",
                        severity = SecSeverity.GOOD
                    )
                )
            }
            "WPA2" in caps -> {
                findings.add(
                    SecurityFindingCard(
                        id = "enc_wpa2",
                        title = "WPA2 Encryption Active",
                        detail = "Good baseline security. Use a 12+ character random passphrase (or upgrade to WPA3 if supported).",
                        severity = SecSeverity.GOOD
                    )
                )
            }
            else -> {
                findings.add(
                    SecurityFindingCard(
                        id = "enc_unknown",
                        title = "Beacon Capabilities Unavailable",
                        detail = "Grant Location permission and refresh Wi-Fi Analyzer so Android exposes encryption, WPS & PMF flags.",
                        severity = SecSeverity.INFO
                    )
                )
            }
        }

        // WPS flag (passively read from beacon)
        val wpsEnabled = "[WPS]" in caps || "WPS" in caps
        if (currentAp != null) {
            if (wpsEnabled) {
                score -= 18
                findings.add(
                    SecurityFindingCard(
                        id = "wps_on",
                        title = "WPS is Enabled on This Router",
                        detail = "WPS PIN authentication is vulnerable to guessing on many home routers.",
                        fixHint = "Router admin → Wireless → WPS → Turn OFF / Disable WPS.",
                        severity = SecSeverity.WARN
                    )
                )
            } else {
                findings.add(
                    SecurityFindingCard(
                        id = "wps_off",
                        title = "WPS Appears Disabled",
                        detail = "Good — WPS flag is not advertised in this router's beacon.",
                        severity = SecSeverity.GOOD
                    )
                )
            }
        }

        // PMF (Protected Management Frames) — protects against spoofed deauth frames
        val pmfAdvertised = "PMF" in caps || "MFP" in caps || "WPA3" in caps || "SAE" in caps
        if (currentAp != null) {
            if (pmfAdvertised) {
                findings.add(
                    SecurityFindingCard(
                        id = "pmf_on",
                        title = "Management Frame Protection (PMF/WPA3)",
                        detail = "Helps defend against spoofed Wi-Fi disconnect/deauth frames.",
                        severity = SecSeverity.GOOD
                    )
                )
            } else {
                score -= 8
                findings.add(
                    SecurityFindingCard(
                        id = "pmf_off",
                        title = "PMF Not Advertised",
                        detail = "Without PMF/WPA3, older WPA2 networks are more exposed to spoofed disconnect frames.",
                        fixHint = "Enable 'PMF / 802.11w' or switch to WPA2/WPA3 Mixed mode if your router supports it.",
                        severity = SecSeverity.INFO
                    )
                )
            }
        }

        // Evil-Twin / Duplicate SSID anomaly check
        val ssid = networkInfo.ssid?.takeIf { it.isNotBlank() && !it.startsWith("Wi-Fi (") }
        val sameSsidAps = if (ssid != null) {
            nearbyAps.filter { it.ssid.equals(ssid, ignoreCase = false) }
        } else emptyList()

        val encMismatch = sameSsidAps.any { other ->
            currentAp != null &&
                !other.bssid.equals(currentAp.bssid, true) &&
                classifyEncryption(other.capabilities.uppercase(), true) != encLabel
        }
        val unexpectedBssid = savedBssid != null &&
            networkInfo.bssid != null &&
            !savedBssid.equals(networkInfo.bssid, true) &&
            sameSsidAps.size <= 1

        if (encMismatch) {
            score -= 25
            findings.add(
                SecurityFindingCard(
                    id = "evil_twin_enc",
                    title = "Duplicate SSID With Different Security!",
                    detail = "Another nearby access point uses '$ssid' with different encryption — possible misconfigured extender or Evil-Twin AP.",
                    fixHint = "Verify all mesh/extender BSSIDs match your own hardware and use the exact same WPA2/WPA3 setting.",
                    severity = SecSeverity.HIGH
                )
            )
        } else if (unexpectedBssid) {
            score -= 8
            findings.add(
                SecurityFindingCard(
                    id = "bssid_changed",
                    title = "Router BSSID Changed Since Last Save",
                    detail = "Connected MAC (${networkInfo.bssid}) differs from saved ($savedBssid). Normal for mesh nodes or replaced routers, otherwise verify.",
                    severity = SecSeverity.INFO
                )
            )
        } else if (sameSsidAps.size > 1) {
            findings.add(
                SecurityFindingCard(
                    id = "mesh_ok",
                    title = "Multiple APs Sharing '$ssid' (${sameSsidAps.size})",
                    detail = "Same encryption detected across APs — likely dual-band (2.4/5 GHz) or mesh Wi-Fi.",
                    severity = SecSeverity.GOOD
                )
            )
        }

        // DNS sanity check
        val dnsList = networkInfo.dnsServers
        val gw = networkInfo.gatewayIp
        val unusualDns = dnsList.filter { it != gw && it !in knownTrustedDns && !it.startsWith("192.168.") && !it.startsWith("10.") && !it.startsWith("172.") }
        if (dnsList.isNotEmpty()) {
            if (unusualDns.isNotEmpty()) {
                score -= 5
                findings.add(
                    SecurityFindingCard(
                        id = "dns_isp",
                        title = "Custom / ISP DNS Detected",
                        detail = "Using ${dnsList.joinToString(", ")}. Normal for ISP routers, or switch to trusted DNS (1.1.1.1 / 9.9.9.9) for privacy & filtering.",
                        fixHint = "Router DHCP settings → Primary DNS: 1.1.1.1 (Cloudflare) or 9.9.9.9 (Quad9).",
                        severity = SecSeverity.INFO
                    )
                )
            } else {
                findings.add(
                    SecurityFindingCard(
                        id = "dns_ok",
                        title = "DNS Resolver Looks Standard",
                        detail = "Configured DNS: ${dnsList.joinToString(", ")}.",
                        severity = SecSeverity.GOOD
                    )
                )
            }
        }

        // Hardening reminders (always helpful for beginners)
        findings.add(
            SecurityFindingCard(
                id = "harden_guest",
                title = "Use Guest Wi-Fi for Cameras & IoT",
                detail = "Keep smart bulbs, TVs, and IP cameras isolated from your personal phones/laptops.",
                fixHint = "Enable 'Guest Network / AP Isolation' in your router panel and put IoT devices there.",
                severity = SecSeverity.INFO
            )
        )

        val clamped = score.coerceIn(0, 100)
        return WifiSecurityReport(
            grade = scoreToGrade(clamped),
            score = clamped,
            encryptionLabel = encLabel,
            wpsEnabled = wpsEnabled,
            pmfAdvertised = pmfAdvertised,
            duplicateSsidCount = sameSsidAps.size,
            findings = findings
        )
    }

    fun classifyEncryption(capsUpper: String, hasApData: Boolean): String {
        if (!hasApData) return "Unknown"
        return when {
            "WEP" in capsUpper -> "WEP"
            "WPA3" in capsUpper || "SAE" in capsUpper -> "WPA3-SAE"
            "WPA2" in capsUpper || "RSN" in capsUpper -> "WPA2"
            "WPA" in capsUpper -> "WPA1"
            else -> "Open (No Password)"
        }
    }

    fun checkPasswordStrength(password: String): PasswordStrengthResult {
        if (password.isEmpty()) {
            return PasswordStrengthResult(0, "Empty", 0, listOf("Enter a Wi-Fi passphrase to test locally (never saved)."))
        }
        val tips = mutableListOf<String>()
        var pool = 0
        if (password.any { it.isLowerCase() }) pool += 26
        if (password.any { it.isUpperCase() }) pool += 26
        if (password.any { it.isDigit() }) pool += 10
        if (password.any { !it.isLetterOrDigit() }) pool += 32

        val rawEntropy = (password.length * log2(pool.coerceAtLeast(2).toDouble())).toInt()
        var score = rawEntropy.coerceIn(0, 100)

        if (password.lowercase() in commonWeakPasswords) {
            score = score.coerceAtMost(15)
            tips.add("This is a very common password — attackers test it in the first second.")
        }
        if (password.length < 12) {
            tips.add("Use at least 12–16 characters (longer passphrases resist offline guessing best).")
            if (password.length < 8) score = score.coerceAtMost(20)
        }
        if (!password.any { it.isUpperCase() } || !password.any { it.isLowerCase() }) {
            tips.add("Mix UPPERCASE and lowercase letters.")
        }
        if (!password.any { it.isDigit() }) {
            tips.add("Add numbers.")
        }
        if (!password.any { !it.isLetterOrDigit() }) {
            tips.add("Add symbols like ! @ # _ - for extra strength.")
        }
        if (Regex("(.)\\1{2,}").containsMatchIn(password)) {
            score = (score - 12).coerceAtLeast(5)
            tips.add("Avoid repeating the same character 3+ times.")
        }

        val label = when {
            score >= 80 -> "Very Strong"
            score >= 60 -> "Strong"
            score >= 40 -> "Fair"
            score >= 20 -> "Weak"
            else -> "Very Weak"
        }
        return PasswordStrengthResult(score, label, rawEntropy, tips)
    }

    fun scoreToGrade(score: Int): String = when {
        score >= 90 -> "A"
        score >= 80 -> "B"
        score >= 65 -> "C"
        score >= 50 -> "D"
        else -> "F"
    }
}
