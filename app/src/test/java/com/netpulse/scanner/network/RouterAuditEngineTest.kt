package com.netpulse.scanner.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterAuditEngineTest {

    @Test
    fun extractsTitleAndGuessesRouterVendors() {
        val html = "<html><head><title>  JioCentrum  Home Gateway </title></head><body></body></html>"
        val title = RouterAuditEngine.extractHtmlTitle(html)
        assertEquals("JioCentrum Home Gateway", title)
        assertEquals("JioFiber / JioCentrum", RouterAuditEngine.guessRouterVendor(title!!))
        assertEquals("TP-Link", RouterAuditEngine.guessRouterVendor("Archer C6 Wireless Router"))
        assertEquals("OpenWrt", RouterAuditEngine.guessRouterVendor("LuCI - OpenWrt Configuration"))
        assertEquals("Airtel Xstream", RouterAuditEngine.guessRouterVendor("Airtel Broadband ONT"))
    }

    @Test
    fun parsesUpnpIgdXmlDescription() {
        val xml = """
            <root>
              <device>
                <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
                <friendlyName>Home Wi-Fi Router</friendlyName>
                <manufacturer>TP-Link</manufacturer>
                <modelName>Archer AX23</modelName>
                <modelNumber>1.0</modelNumber>
              </device>
            </root>
        """.trimIndent()
        val info = RouterAuditEngine.parseUpnpXml(xml, "http://192.168.1.1:1900/igd.xml")
        assertTrue(info.isIgd)
        assertEquals("Home Wi-Fi Router", info.friendlyName)
        assertEquals("TP-Link", info.manufacturer)
        assertEquals("Archer AX23", info.modelName)
        assertEquals("1.0", info.modelNumber)
    }

    @Test
    fun classifiesSsdpServicesProperly() {
        assertEquals(
            "Router IGD",
            RouterAuditEngine.classifySsdpService("urn:schemas-upnp-org:device:InternetGatewayDevice:1", null)
        )
        assertEquals(
            "Smart TV / Cast",
            RouterAuditEngine.classifySsdpService("urn:dial-multiscreen-org:service:dial:1", "Linux/4.9")
        )
        assertEquals(
            "Media / DLNA",
            RouterAuditEngine.classifySsdpService("urn:schemas-upnp-org:device:MediaServer:1", "MiniDLNA")
        )
        assertEquals(
            "Camera / ONVIF",
            RouterAuditEngine.classifySsdpService("urn:schemas-onvif:camera", null)
        )
    }

    @Test
    fun evaluatesRouterSecurityFindings() {
        val risky = RouterAuditEngine.evaluateSecurityFindings(
            openPorts = setOf(23, 80, 7547),
            upnp = RouterUpnpInfo(isIgd = true),
            latency = RouterLatencyStats(minMs = 2, avgMs = 5, maxMs = 9, lossPercent = 40)
        )
        assertNotNull(risky.firstOrNull { it.id == "telnet" && it.severity == AuditSeverity.HIGH })
        assertNotNull(risky.firstOrNull { it.id == "tr069" && it.severity == AuditSeverity.WARN })
        assertNotNull(risky.firstOrNull { it.id == "http_only" && it.severity == AuditSeverity.WARN })
        assertNotNull(risky.firstOrNull { it.id == "upnp_igd" && it.severity == AuditSeverity.WARN })
        assertNotNull(risky.firstOrNull { it.id == "loss" && it.severity == AuditSeverity.WARN })

        val clean = RouterAuditEngine.evaluateSecurityFindings(
            openPorts = setOf(443),
            upnp = null,
            latency = RouterLatencyStats(minMs = 1, avgMs = 3, maxMs = 4, lossPercent = 0)
        )
        assertNotNull(clean.firstOrNull { it.id == "telnet_ok" && it.severity == AuditSeverity.GOOD })
        assertNotNull(clean.firstOrNull { it.id == "https_admin" && it.severity == AuditSeverity.GOOD })
        assertNotNull(clean.firstOrNull { it.id == "upnp_off" && it.severity == AuditSeverity.GOOD })
        assertNotNull(clean.firstOrNull { it.id == "lat_ok" && it.severity == AuditSeverity.GOOD })
    }
}
