package com.netpulse.scanner.security

import com.netpulse.scanner.data.NearbyWifiAp
import com.netpulse.scanner.data.NetworkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SecurityAuditorsTest {

    @Test
    fun wifiAuditorFlagsWpsAndDuplicateSsidMismatch() {
        val info = NetworkInfo(
            isConnected = true,
            ssid = "HomeWiFi",
            bssid = "AA:BB:CC:11:22:33",
            gatewayIp = "192.168.1.1",
            dnsServers = listOf("1.1.1.1")
        )
        val aps = listOf(
            NearbyWifiAp("HomeWiFi", "AA:BB:CC:11:22:33", -52, 2437, 6, "[WPA2-PSK-CCMP][WPS][ESS]", true),
            NearbyWifiAp("HomeWiFi", "DE:AD:BE:EF:00:01", -68, 2412, 1, "[ESS]", false) // Open duplicate!
        )
        val report = WifiSecurityAuditor.audit(info, aps)
        assertTrue(report.wpsEnabled)
        assertNotNull(report.findings.firstOrNull { it.id == "wps_on" })
        assertNotNull(report.findings.firstOrNull { it.id == "evil_twin_enc" && it.severity == SecSeverity.HIGH })
        assertTrue(report.score < 70)
    }

    @Test
    fun wifiPasswordStrengthDetectsWeakAndStrong() {
        val weak = WifiSecurityAuditor.checkPasswordStrength("12345678")
        assertTrue(weak.score <= 20)
        assertTrue(weak.tips.isNotEmpty())

        val strong = WifiSecurityAuditor.checkPasswordStrength("Ghar#WiFi!2026_Secure")
        assertTrue(strong.score >= 80)
        assertEquals("Very Strong", strong.label)
    }

    @Test
    fun webAuditorGradesInsecureVsHardenedSites() {
        val (_, insecure) = WebSecurityAuditor.evaluateWebFindings(
            finalUrl = "http://test.local",
            headers = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Credentials" to "true",
                "X-Powered-By" to "PHP/7.4",
                "Set-Cookie" to "sid=abc123"
            ),
            tls = null,
            dnsRecords = emptyList(),
            error = null
        )
        assertNotNull(insecure.firstOrNull { it.id == "no_https" && it.severity == SecSeverity.HIGH })
        assertNotNull(insecure.firstOrNull { it.id == "cors_bad" && it.severity == SecSeverity.HIGH })
        assertNotNull(insecure.firstOrNull { it.id == "cookie_flags" })
        assertNotNull(insecure.firstOrNull { it.id == "x_powered_by" })

        val (goodScore, goodFindings) = WebSecurityAuditor.evaluateWebFindings(
            finalUrl = "https://secure.test",
            headers = mapOf(
                "Strict-Transport-Security" to "max-age=31536000",
                "Content-Security-Policy" to "default-src 'self'",
                "X-Frame-Options" to "DENY",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "no-referrer",
                "Set-Cookie" to "sid=xyz; Secure; HttpOnly; SameSite=Strict"
            ),
            tls = TlsCertInfo(protocol = "TLSv1.3", issuer = "CN=Test CA", daysUntilExpiry = 60),
            dnsRecords = listOf(
                DnsRecordSummary("TXT", listOf("v=spf1 include:mail.test ~all")),
                DnsRecordSummary("DMARC", listOf("v=DMARC1; p=reject"))
            ),
            error = null
        )
        assertTrue(goodScore >= 95)
        assertNotNull(goodFindings.firstOrNull { it.id == "email_ok" })
    }

    @Test
    fun devToolkitDecodesJwtAndRoundTripsCurl() {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val hdr = enc.encodeToString("""{"alg":"none","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val pay = enc.encodeToString("""{"sub":"user1","exp":100}""".toByteArray(Charsets.UTF_8))
        val jwt = DevToolkitUtils.decodeJwt("$hdr.$pay.", nowEpochSec = 500L)
        assertEquals(null, jwt.error)
        assertTrue(jwt.warnings.any { it.contains("alg='none'") })
        assertTrue(jwt.warnings.any { it.contains("EXPIRED") })

        val curl = DevToolkitUtils.toCurlCommand(
            method = "POST",
            url = "https://api.example.com/v1/login",
            headers = mapOf("Content-Type" to "application/json", "Authorization" to "Bearer abc"),
            body = """{"ok":true}"""
        )
        val parsed = DevToolkitUtils.parseCurlCommand(curl)
        assertNotNull(parsed)
        parsed!!
        assertEquals("POST", parsed.method)
        assertEquals("https://api.example.com/v1/login", parsed.url)
        assertEquals("""{"ok":true}""", parsed.body)
        assertTrue(parsed.headers.contains("Authorization: Bearer abc"))

        assertEquals("aGVsbG8=", DevToolkitUtils.base64Encode("hello"))
        assertEquals("hello", DevToolkitUtils.base64Decode("aGVsbG8=").getOrNull())
        assertEquals(64, DevToolkitUtils.hashHex("abc", "SHA-256").length)
    }
}
