package com.netpulse.scanner.inspector

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Burp Suite–style explicit local HTTP/HTTPS debugging proxy server.
 * Binds only while explicitly started by the user.
 * Keeps up to 300 transactions in memory (ring buffer, Samsung A04 friendly).
 */
class LocalHttpProxyServer(context: Context) {
    private val caManager = LocalCaManager(context.applicationContext)
    private val executor = Executors.newCachedThreadPool()
    private val runningFlag = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile var decryptHttps: Boolean = false

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _port = MutableStateFlow(8888)
    val port: StateFlow<Int> = _port.asStateFlow()

    private val _transactions = MutableStateFlow<List<HttpTransaction>>(emptyList())
    val transactions: StateFlow<List<HttpTransaction>> = _transactions.asStateFlow()

    fun getCaManager(): LocalCaManager = caManager

    fun start(listenPort: Int = 8888, decryptHttpsEnabled: Boolean = false): Result<Unit> {
        if (runningFlag.get()) return Result.success(Unit)
        return runCatching {
            decryptHttps = decryptHttpsEnabled
            if (decryptHttpsEnabled) caManager.ensureRootCa()
            val ss = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", listenPort))
            }
            serverSocket = ss
            _port.value = listenPort
            runningFlag.set(true)
            _running.value = true

            executor.execute {
                while (runningFlag.get()) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    executor.execute { handleClient(client) }
                }
            }
        }
    }

    fun stop() {
        runningFlag.set(false)
        _running.value = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun clear() {
        _transactions.value = emptyList()
    }

    private fun recordTransaction(tx: HttpTransaction) {
        synchronized(this) {
            _transactions.value = (listOf(tx) + _transactions.value).take(300)
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 15_000
            val clientIp = InspectorHelpers.normalizeClientIp(client.inetAddress?.hostAddress)
            val inp = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()

            val firstLine = readLineAscii(inp) ?: return
            val parts = firstLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]

            val reqHeaders = readHeaders(inp)

            if (method == "CONNECT") {
                val host = target.substringBefore(":").trim()
                val dstPort = target.substringAfter(":", "443").toIntOrNull() ?: 443
                handleConnect(client, inp, out, clientIp, host, dstPort)
            } else {
                val url = if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                    URL(target)
                } else {
                    val hostHdr = reqHeaders.entries.firstOrNull { it.key.equals("Host", true) }?.value ?: return
                    URL("http://$hostHdr$target")
                }
                val dstPort = if (url.port > 0) url.port else 80
                val reqBodyBytes = readRequestBody(inp, reqHeaders)
                forwardHttpAndRecord(
                    out = out,
                    clientIp = clientIp,
                    method = method,
                    scheme = "http",
                    host = url.host,
                    port = dstPort,
                    path = url.file.ifBlank { "/" },
                    fullUrl = url.toString(),
                    reqHeaders = reqHeaders,
                    reqBodyBytes = reqBodyBytes,
                    useTlsUpstream = false,
                    decrypted = false
                )
            }
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
        }
    }

    private fun handleConnect(
        client: Socket,
        clientIn: BufferedInputStream,
        clientOut: OutputStream,
        clientIp: String,
        host: String,
        dstPort: Int
    ) {
        val t0 = System.currentTimeMillis()
        // Tell client tunnel is established
        clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
        clientOut.flush()

        if (decryptHttps) {
            try {
                val sslCtx = caManager.getSslContextForHost(host)
                val sslClient = (sslCtx.socketFactory.createSocket(client, host, dstPort, true) as SSLSocket).apply {
                    useClientMode = false
                    soTimeout = 15_000
                    startHandshake()
                }
                val decIn = BufferedInputStream(sslClient.getInputStream())
                val decOut = sslClient.getOutputStream()
                val reqLine = readLineAscii(decIn) ?: return
                val parts = reqLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1]
                val reqHeaders = readHeaders(decIn)
                val reqBodyBytes = readRequestBody(decIn, reqHeaders)
                val fullUrl = "https://$host${if (dstPort != 443) ":$dstPort" else ""}$path"
                forwardHttpAndRecord(
                    out = decOut,
                    clientIp = clientIp,
                    method = method,
                    scheme = "https",
                    host = host,
                    port = dstPort,
                    path = path,
                    fullUrl = fullUrl,
                    reqHeaders = reqHeaders,
                    reqBodyBytes = reqBodyBytes,
                    useTlsUpstream = true,
                    decrypted = true
                )
                runCatching { sslClient.close() }
                return
            } catch (e: Exception) {
                recordTransaction(
                    HttpTransaction(
                        id = UUID.randomUUID().toString(),
                        timestampMs = t0,
                        method = "CONNECT",
                        scheme = "https",
                        host = host,
                        port = dstPort,
                        path = "/",
                        url = "https://$host:$dstPort",
                        statusLine = "TLS Rejected / Pinned",
                        isTunnel = true,
                        note = "TLS rejected by client (${e.javaClass.simpleName}: ${e.message ?: "handshake failed"}). If browser already trusts NetPulse CA, this may be an app using pinning or a cancelled pre-connect socket.",
                        clientIp = clientIp
                    )
                )
                return
            }
        }

        // Plain blind tunnel mode (logs host, port, bytes, duration without decrypting)
        val upstream = Socket()
        var bytesTransferred = 0L
        try {
            upstream.connect(InetSocketAddress(host, dstPort), 5000)
            upstream.soTimeout = 20_000
            val upIn = upstream.getInputStream()
            val upOut = upstream.getOutputStream()

            val c2u = executor.submit<Long> { copyStream(clientIn, upOut) }
            val u2c = copyStream(upIn, clientOut)
            bytesTransferred = u2c + runCatching { c2u.get() }.getOrDefault(0L)
        } finally {
            runCatching { upstream.close() }
            recordTransaction(
                HttpTransaction(
                    id = UUID.randomUUID().toString(),
                    timestampMs = t0,
                    method = "CONNECT",
                    scheme = "https",
                    host = host,
                    port = dstPort,
                    path = "(encrypted tunnel)",
                    url = "https://$host${if (dstPort != 443) ":$dstPort" else ""}",
                    statusCode = 200,
                    statusLine = "Tunnelled",
                    durationMs = System.currentTimeMillis() - t0,
                    sizeBytes = bytesTransferred,
                    isTunnel = true,
                    note = "Enable 'Decrypt HTTPS' + trust NetPulse CA .crt on that device to view HTTPS body & headers.",
                    clientIp = clientIp
                )
            )
        }
    }

    private fun forwardHttpAndRecord(
        out: OutputStream,
        clientIp: String,
        method: String,
        scheme: String,
        host: String,
        port: Int,
        path: String,
        fullUrl: String,
        reqHeaders: Map<String, String>,
        reqBodyBytes: ByteArray,
        useTlsUpstream: Boolean,
        decrypted: Boolean
    ) {
        val t0 = System.currentTimeMillis()
        val upstream: Socket = if (useTlsUpstream) {
            (SSLSocketFactory.getDefault().createSocket(host, port) as SSLSocket).apply {
                soTimeout = 15_000
                startHandshake()
            }
        } else {
            Socket().apply {
                connect(InetSocketAddress(host, port), 5000)
                soTimeout = 15_000
            }
        }

        try {
            val upOut = upstream.getOutputStream()
            val sb = StringBuilder()
            sb.append("$method $path HTTP/1.1\r\n")
            var hasConn = false
            reqHeaders.forEach { (k, v) ->
                if (k.equals("Proxy-Connection", true) || k.equals("Accept-Encoding", true)) return@forEach
                if (k.equals("Connection", true)) {
                    sb.append("Connection: close\r\n")
                    hasConn = true
                } else {
                    sb.append("$k: $v\r\n")
                }
            }
            if (!hasConn) sb.append("Connection: close\r\n")
            sb.append("\r\n")
            upOut.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            if (reqBodyBytes.isNotEmpty()) upOut.write(reqBodyBytes)
            upOut.flush()

            val upIn = BufferedInputStream(upstream.getInputStream())
            val statusLine = readLineAscii(upIn) ?: "HTTP/1.1 502 Bad Gateway"
            val statusCode = Regex("HTTP/\\d\\.\\d\\s+(\\d{3})").find(statusLine)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val respHeaders = readHeaders(upIn)

            // Read response bytes (capped preview at 64 KB for RAM safety while forwarding all bytes to client!)
            out.write("$statusLine\r\n".toByteArray(Charsets.ISO_8859_1))
            respHeaders.forEach { (k, v) ->
                if (k.equals("Connection", true)) return@forEach
                out.write("$k: $v\r\n".toByteArray(Charsets.ISO_8859_1))
            }
            out.write("Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))

            val previewBuf = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var totalRespBytes = 0L
            while (true) {
                val n = upIn.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                totalRespBytes += n
                if (previewBuf.size() < 65_536) {
                    val keep = minOf(n, 65_536 - previewBuf.size())
                    previewBuf.write(buf, 0, keep)
                }
            }
            out.flush()

            recordTransaction(
                HttpTransaction(
                    id = UUID.randomUUID().toString(),
                    timestampMs = t0,
                    method = method,
                    scheme = scheme,
                    host = host,
                    port = port,
                    path = path,
                    url = fullUrl,
                    requestHeaders = reqHeaders,
                    requestBody = decodeHttpBodyPreview(reqBodyBytes, reqHeaders),
                    statusCode = statusCode,
                    statusLine = statusLine,
                    responseHeaders = respHeaders,
                    responseBody = decodeHttpBodyPreview(previewBuf.toByteArray(), respHeaders),
                    durationMs = System.currentTimeMillis() - t0,
                    sizeBytes = totalRespBytes,
                    isTunnel = false,
                    isDecryptedHttps = decrypted,
                    clientIp = clientIp
                )
            )
        } finally {
            runCatching { upstream.close() }
        }
    }

    private fun copyStream(inp: InputStream, out: OutputStream): Long {
        var total = 0L
        val buf = ByteArray(8192)
        try {
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                out.flush()
                total += n
            }
        } catch (_: Exception) {
        }
        return total
    }

    private fun readLineAscii(inp: InputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = inp.read()
            if (b == -1) return if (out.size() == 0) null else out.toString(Charsets.ISO_8859_1.name())
            if (b == '\n'.code) {
                val s = out.toString(Charsets.ISO_8859_1.name())
                return if (prev == '\r'.code) s.dropLast(1) else s
            }
            out.write(b)
            prev = b
            if (out.size() > 8192) break
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun readHeaders(inp: InputStream): Map<String, String> {
        val map = linkedMapOf<String, String>()
        while (true) {
            val line = readLineAscii(inp) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        return map
    }

    private fun readRequestBody(inp: InputStream, headers: Map<String, String>): ByteArray {
        val len = headers.entries.firstOrNull { it.key.equals("Content-Length", true) }
            ?.value?.toIntOrNull()?.coerceIn(0, 256 * 1024) ?: 0
        if (len == 0) return ByteArray(0)
        val buf = ByteArray(len)
        var readTotal = 0
        while (readTotal < len) {
            val n = inp.read(buf, readTotal, len - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return if (readTotal == len) buf else buf.copyOf(readTotal)
    }

    companion object {
        /**
         * Decodes HTTP body previews safely:
         * - De-chunks `Transfer-Encoding: chunked`
         * - Decompresses `gzip` and `deflate`
         * - Labels `zstd` / `br` / binary payloads cleanly instead of garbled replacement chars
         */
        internal fun decodeHttpBodyPreview(rawBytes: ByteArray, headers: Map<String, String>): String {
            if (rawBytes.isEmpty()) return ""
            val transferEnc = headers.entries.firstOrNull { it.key.equals("Transfer-Encoding", true) }?.value.orEmpty()
            val contentEnc = headers.entries.firstOrNull { it.key.equals("Content-Encoding", true) }?.value.orEmpty().lowercase()

            val bodyBytes = if (transferEnc.contains("chunked", ignoreCase = true)) {
                decodeChunkedBestEffort(rawBytes)
            } else {
                rawBytes
            }
            if (bodyBytes.isEmpty()) return ""

            val looksGzip = bodyBytes.size >= 2 &&
                (bodyBytes[0].toInt() and 0xFF) == 0x1F &&
                (bodyBytes[1].toInt() and 0xFF) == 0x8B
            val looksZstd = bodyBytes.size >= 4 &&
                (bodyBytes[0].toInt() and 0xFF) == 0x28 &&
                (bodyBytes[1].toInt() and 0xFF) == 0xB5 &&
                (bodyBytes[2].toInt() and 0xFF) == 0x2F &&
                (bodyBytes[3].toInt() and 0xFF) == 0xFD

            val decodedBytes: ByteArray = when {
                contentEnc.contains("gzip") || looksGzip -> {
                    runCatching {
                        java.util.zip.GZIPInputStream(bodyBytes.inputStream()).use { it.readBytes() }
                    }.getOrElse {
                        return "[Gzip-compressed payload: ${bodyBytes.size} bytes — could not decompress]"
                    }
                }
                contentEnc.contains("deflate") -> {
                    runCatching {
                        java.util.zip.InflaterInputStream(bodyBytes.inputStream()).use { it.readBytes() }
                    }.getOrElse {
                        return "[Deflate-compressed payload: ${bodyBytes.size} bytes — could not decompress]"
                    }
                }
                contentEnc.contains("zstd") || looksZstd -> {
                    return "[Zstandard (zstd) compressed response: ${bodyBytes.size} bytes. Remove 'Accept-Encoding' header in Repeater to receive plain readable text.]"
                }
                contentEnc.contains("br") -> {
                    return "[Brotli (br) compressed response: ${bodyBytes.size} bytes. Remove 'Accept-Encoding' header in Repeater to receive plain readable text.]"
                }
                else -> bodyBytes
            }

            val sample = minOf(decodedBytes.size, 256)
            var binaryCount = 0
            for (i in 0 until sample) {
                val c = decodedBytes[i].toInt() and 0xFF
                if (c < 9 || (c in 14..31)) binaryCount++
            }
            return if (binaryCount > sample * 0.25) {
                "[Binary payload: ${decodedBytes.size} bytes]"
            } else {
                String(decodedBytes, Charsets.UTF_8)
            }
        }

        internal fun decodeChunkedBestEffort(data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            var pos = 0
            while (pos < data.size) {
                // Find \r\n ending chunk-size line
                var lineEnd = pos
                while (lineEnd + 1 < data.size && !(data[lineEnd] == '\r'.code.toByte() && data[lineEnd + 1] == '\n'.code.toByte())) {
                    lineEnd++
                }
                if (lineEnd + 1 >= data.size) break
                val sizeStr = String(data, pos, lineEnd - pos, Charsets.ISO_8859_1)
                    .substringBefore(";")
                    .trim()
                val chunkSize = sizeStr.toIntOrNull(16) ?: return data
                pos = lineEnd + 2
                if (chunkSize == 0) break
                val available = (data.size - pos).coerceAtLeast(0)
                val toCopy = minOf(chunkSize, available)
                if (toCopy > 0) out.write(data, pos, toCopy)
                pos += toCopy
                if (pos + 1 < data.size && data[pos] == '\r'.code.toByte() && data[pos + 1] == '\n'.code.toByte()) {
                    pos += 2
                }
            }
            return if (out.size() > 0) out.toByteArray() else data
        }

        /**
         * Burp-style Request Repeater: executes a user-edited HTTP/HTTPS request and returns the live response.
         */
        suspend fun sendRepeatedRequest(
            method: String,
            urlStr: String,
            headersText: String,
            body: String
        ): HttpTransaction = withContext(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            val url = URL(urlStr.trim())
            val reqHeaders = linkedMapOf<String, String>()
            headersText.lineSequence().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) reqHeaders[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                requestMethod = method.uppercase()
                instanceFollowRedirects = false
                reqHeaders.forEach { (k, v) ->
                    if (!k.equals("Content-Length", true) &&
                        !k.equals("Host", true) &&
                        !k.equals("Accept-Encoding", true) &&
                        !k.equals("Connection", true)
                    ) {
                        setRequestProperty(k, v)
                    }
                }
                // Request uncompressed body so Cloudflare/CDNs don't return zstd/br binary bytes
                setRequestProperty("Accept-Encoding", "identity")
                if (method.uppercase() in setOf("POST", "PUT", "PATCH") && body.isNotEmpty()) {
                    doOutput = true
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            return@withContext try {
                val code = conn.responseCode
                val msg = conn.responseMessage.orEmpty()
                val respHeaders = linkedMapOf<String, String>()
                conn.headerFields.forEach { (k, v) ->
                    if (k != null && v != null) respHeaders[k] = v.joinToString(", ")
                }
                val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                val bytes = stream?.use { inp ->
                    val bos = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (bos.size() < 65_536) {
                        val n = inp.read(buf, 0, minOf(buf.size, 65_536 - bos.size()))
                        if (n <= 0) break
                        bos.write(buf, 0, n)
                    }
                    bos.toByteArray()
                } ?: ByteArray(0)
                HttpTransaction(
                    id = UUID.randomUUID().toString(),
                    timestampMs = t0,
                    method = method.uppercase(),
                    scheme = url.protocol,
                    host = url.host,
                    port = if (url.port > 0) url.port else if (url.protocol == "https") 443 else 80,
                    path = url.file.ifBlank { "/" },
                    url = urlStr.trim(),
                    requestHeaders = reqHeaders,
                    requestBody = body,
                    statusCode = code,
                    statusLine = "HTTP/1.1 $code $msg",
                    responseHeaders = respHeaders,
                    responseBody = decodeHttpBodyPreview(bytes, respHeaders),
                    durationMs = System.currentTimeMillis() - t0,
                    sizeBytes = bytes.size.toLong()
                )
            } finally {
                conn.disconnect()
            }
        }
    }
}
