package com.netpulse.scanner.tr069

import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.NetworkDevice
import com.netpulse.scanner.data.OpenPort
import com.netpulse.scanner.data.PortRisk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class Tr069InspectorEngineTest {

    @Test
    fun classifyService_rejectsGenericNginxAndHtmlAsFalsePositives() {
        val nginx = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 200,
            statusLine = "HTTP/1.1 200 OK",
            serverHeader = "nginx/1.24.0",
            contentType = "text/html",
            bodySnippet = "<!doctype html><html><title>Router Login</title><body>Welcome</body></html>"
        )
        val resNginx = Tr069InspectorEngine.classifyService(TcpPortState.OPEN, nginx, null)
        assertEquals(Tr069Confidence.NOT_TR069, resNginx.confidence)
        assertTrue(resNginx.serviceLabel.contains("Nginx"))

        val htmlPage = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 200,
            statusLine = "HTTP/1.1 200 OK",
            contentType = "text/html",
            bodySnippet = "<!doctype html><html><head><title>Media Portal</title></head></html>"
        )
        val resHtml = Tr069InspectorEngine.classifyService(TcpPortState.OPEN, htmlPage, null)
        assertEquals(Tr069Confidence.NOT_TR069, resHtml.confidence)
        assertTrue(resHtml.serviceLabel.contains("Media Portal"))

        val jsonApi = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 200,
            statusLine = "HTTP/1.1 200 OK",
            contentType = "application/json",
            bodySnippet = "{\"status\":\"ok\"}"
        )
        val resJson = Tr069InspectorEngine.classifyService(TcpPortState.OPEN, jsonApi, null)
        assertEquals(Tr069Confidence.NOT_TR069, resJson.confidence)
    }

    @Test
    fun classifyService_neverConfirmsFromOpenPortOrGeneric401Alone() {
        val silent = Tr069InspectorEngine.classifyService(TcpPortState.OPEN, null, null)
        assertEquals(Tr069Confidence.SUSPECTED, silent.confidence)

        val generic401 = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 401,
            statusLine = "HTTP/1.1 401 Unauthorized",
            wwwAuthenticate = "Basic realm=\"Admin\""
        )
        val res401 = Tr069InspectorEngine.classifyService(TcpPortState.OPEN, generic401, null)
        assertEquals(Tr069Confidence.SUSPECTED, res401.confidence)
    }

    @Test
    fun classifyService_confirmsRealCwmpMarkersAndFlagsLikelyGsoap() {
        val cwmp = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 401,
            statusLine = "HTTP/1.1 401 Unauthorized",
            serverHeader = "easycwmp",
            contentType = "text/xml",
            bodySnippet = "<soap:Envelope xmlns:cwmp=\"urn:dslforum-org:cwmp-1-0\"/>"
        )
        assertEquals(
            Tr069Confidence.CONFIRMED,
            Tr069InspectorEngine.classifyService(TcpPortState.OPEN, cwmp, null).confidence
        )

        val realmCwmp = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 401,
            statusLine = "HTTP/1.1 401 Unauthorized",
            wwwAuthenticate = "Digest realm=\"CWMP ACS\""
        )
        assertEquals(
            Tr069Confidence.CONFIRMED,
            Tr069InspectorEngine.classifyService(TcpPortState.OPEN, realmCwmp, null).confidence
        )

        val gsoapOnly = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 200,
            statusLine = "HTTP/1.1 200 OK",
            serverHeader = "gSOAP/2.8"
        )
        assertEquals(
            Tr069Confidence.LIKELY,
            Tr069InspectorEngine.classifyService(TcpPortState.OPEN, gsoapOnly, null).confidence
        )

        assertEquals(
            Tr069Confidence.UNREACHABLE,
            Tr069InspectorEngine.classifyService(TcpPortState.CLOSED, null, null).confidence
        )
        assertEquals(
            Tr069Confidence.UNREACHABLE,
            Tr069InspectorEngine.classifyService(TcpPortState.TIMEOUT, null, null).confidence
        )
        assertEquals(
            Tr069Confidence.ERROR,
            Tr069InspectorEngine.classifyService(TcpPortState.ERROR, null, null, "No route").confidence
        )
    }

    @Test
    fun buildCapabilities_keepsAllFiveNotVerifiedEvenWhenConfirmed() {
        val caps = Tr069InspectorEngine.buildCapabilities(Tr069Confidence.CONFIRMED)
        assertEquals(5, caps.asList().size)
        assertTrue(caps.asList().all { it.status == CapabilityVerification.NOT_VERIFIED })
    }

    @Test
    fun analyzeSecurity_isBalancedAndDetectsHttpDeviceContextAndCompanionPorts() {
        // Closed port is GOOD and never marked vulnerable
        val (closedLabel, closedFindings) = Tr069InspectorEngine.analyzeSecurity(
            port = 7547,
            tcpState = TcpPortState.CLOSED,
            confidence = Tr069Confidence.UNREACHABLE,
            http = null,
            https = null,
            knownDevice = null
        )
        assertTrue(closedLabel.contains("Not Exposed"))
        assertTrue(closedFindings.any { it.id == "port_closed" && it.severity == Tr069SecuritySeverity.GOOD })

        // Plain HTTP on a non-router STB with Telnet companion port
        val stb = NetworkDevice(
            id = "stb-1",
            ip = "192.168.31.5",
            hostname = "SetTopBox-5125.lan",
            category = DeviceCategory.SMART_TV,
            openPorts = listOf(
                OpenPort(7547, "TR-069?", "Suspected CWMP", PortRisk.MEDIUM),
                OpenPort(23, "Telnet", "Legacy shell", PortRisk.HIGH)
            )
        )
        val plainHttp = Tr069HttpInspection(
            scheme = "http",
            url = "http://192.168.31.5:7547/",
            statusCode = 405,
            isEncrypted = false
        )
        val (stbLabel, stbFindings) = Tr069InspectorEngine.analyzeSecurity(
            port = 7547,
            tcpState = TcpPortState.OPEN,
            confidence = Tr069Confidence.CONFIRMED,
            http = plainHttp,
            https = null,
            knownDevice = stb
        )
        assertTrue(stbFindings.any { it.id == "unexpected_device_mgmt" && it.severity == Tr069SecuritySeverity.WARN })
        assertTrue(stbFindings.any { it.id == "unencrypted_http" && it.severity == Tr069SecuritySeverity.WARN })
        assertTrue(stbFindings.any { it.id == "companion_ports" && it.severity == Tr069SecuritySeverity.HIGH })
        assertTrue(stbLabel.contains("Companion Ports"))

        // Router responding over HTTPS without risky companion ports is NOT flagged vulnerable
        val router = NetworkDevice(
            id = "gw-1",
            ip = "192.168.31.1",
            isGateway = true,
            category = DeviceCategory.ROUTER,
            openPorts = listOf(OpenPort(7547, "TR-069?", "Suspected CWMP", PortRisk.MEDIUM))
        )
        val httpsResp = Tr069HttpInspection(
            scheme = "https",
            url = "https://192.168.31.1:7547/",
            statusCode = 401,
            isEncrypted = true
        )
        val (gwLabel, gwFindings) = Tr069InspectorEngine.analyzeSecurity(
            port = 7547,
            tcpState = TcpPortState.OPEN,
            confidence = Tr069Confidence.CONFIRMED,
            http = null,
            https = httpsResp,
            knownDevice = router
        )
        assertFalse(gwFindings.any { it.id == "unencrypted_http" })
        assertTrue(gwFindings.any { it.id == "tls_present" && it.severity == Tr069SecuritySeverity.GOOD })
        assertTrue(gwLabel.contains("Not Confirmed Vulnerable"))
    }

    @Test
    fun inspect_loopbackNginx_sendsOnlyReadOnlyGetAndClassifiesNotTr069() = runBlocking {
        val capturedRequests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(isDaemon = true) {
            runCatching {
                server.use { ss ->
                    while (!ss.isClosed) {
                        val sock = ss.accept()
                        sock.use {
                            val reader = BufferedReader(InputStreamReader(it.getInputStream()))
                            val reqLine = reader.readLine() ?: return@use // initial TCP connect probe
                            capturedRequests.add(reqLine)
                            var line = reader.readLine()
                            while (!line.isNullOrEmpty()) {
                                line = reader.readLine()
                            }
                            val body = "<!doctype html><html><title>Nginx Test</title><body>Hello</body></html>"
                            val resp = buildString {
                                append("HTTP/1.1 200 OK\r\n")
                                append("Server: nginx/1.25.0\r\n")
                                append("Content-Type: text/html\r\n")
                                append("Content-Length: ${body.toByteArray().size}\r\n")
                                append("Connection: close\r\n\r\n")
                                append(body)
                            }
                            it.getOutputStream().write(resp.toByteArray())
                            it.getOutputStream().flush()
                        }
                    }
                }
            }
        }

        val report = Tr069InspectorEngine.inspect("127.0.0.1", port)
        runCatching { server.close() }
        worker.join(1000)

        assertTrue("Expected at least one HTTP request", capturedRequests.isNotEmpty())
        assertTrue(
            "Expected only read-only GET requests, got: $capturedRequests",
            capturedRequests.all { it.startsWith("GET ") }
        )
        assertEquals(TcpPortState.OPEN, report.tcpState)
        assertEquals(Tr069Confidence.NOT_TR069, report.confidence)
        assertTrue(report.capabilities.asList().all { it.status == CapabilityVerification.NOT_VERIFIED })
    }

    @Test
    fun inspect_loopbackCwmp_confirmsCwmpWhileKeepingCapabilitiesNotVerified() = runBlocking {
        val capturedRequests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(isDaemon = true) {
            runCatching {
                server.use { ss ->
                    while (!ss.isClosed) {
                        val sock = ss.accept()
                        sock.use {
                            val reader = BufferedReader(InputStreamReader(it.getInputStream()))
                            val reqLine = reader.readLine() ?: return@use // initial TCP connect probe
                            capturedRequests.add(reqLine)
                            var line = reader.readLine()
                            while (!line.isNullOrEmpty()) {
                                line = reader.readLine()
                            }
                            val body = "<soap:Envelope xmlns:cwmp=\"urn:dslforum-org:cwmp-1-0\"></soap:Envelope>"
                            val resp = buildString {
                                append("HTTP/1.1 401 Unauthorized\r\n")
                                append("Server: easycwmp\r\n")
                                append("Content-Type: text/xml\r\n")
                                append("WWW-Authenticate: Digest realm=\"CWMP\"\r\n")
                                append("Content-Length: ${body.toByteArray().size}\r\n")
                                append("Connection: close\r\n\r\n")
                                append(body)
                            }
                            it.getOutputStream().write(resp.toByteArray())
                            it.getOutputStream().flush()
                        }
                    }
                }
            }
        }

        val report = Tr069InspectorEngine.inspect("127.0.0.1", port)
        runCatching { server.close() }
        worker.join(1000)

        assertTrue("Expected at least one HTTP request", capturedRequests.isNotEmpty())
        assertTrue(
            "Expected only read-only GET requests, got: $capturedRequests",
            capturedRequests.all { it.startsWith("GET ") }
        )
        assertEquals(TcpPortState.OPEN, report.tcpState)
        assertEquals(Tr069Confidence.CONFIRMED, report.confidence)
        assertTrue(report.capabilities.asList().all { it.status == CapabilityVerification.NOT_VERIFIED })
    }

    @Test
    fun inspect_closedPort_reportsClosedAndUnreachable() = runBlocking {
        val ephemeral = ServerSocket(0)
        val closedPort = ephemeral.localPort
        ephemeral.close()

        val report = Tr069InspectorEngine.inspect("127.0.0.1", closedPort)
        assertEquals(TcpPortState.CLOSED, report.tcpState)
        assertEquals(Tr069Confidence.UNREACHABLE, report.confidence)
        assertTrue(report.securityFindings.any { it.id == "port_closed" && it.severity == Tr069SecuritySeverity.GOOD })
    }

    @Test
    fun inspect_silentOpenSocket_handlesReadTimeoutGracefullyAsSuspected() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread(isDaemon = true) {
            runCatching {
                server.use { ss ->
                    while (!ss.isClosed) {
                        val sock = ss.accept()
                        thread(isDaemon = true) {
                            runCatching {
                                sock.use { Thread.sleep(3200) }
                            }
                        }
                    }
                }
            }
        }

        val report = Tr069InspectorEngine.inspect("127.0.0.1", port)
        runCatching { server.close() }
        worker.join(500)

        assertEquals(TcpPortState.OPEN, report.tcpState)
        assertEquals(Tr069Confidence.SUSPECTED, report.confidence)
        assertNotNull(report.httpInspection?.error)
    }
}
