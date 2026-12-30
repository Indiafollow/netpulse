package com.netpulse.scanner.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

object AdbTcpClient {
    private const val A_CNXN = 0x4E584E43
    private const val A_AUTH = 0x48545541
    private const val A_OPEN = 0x4E45504F
    private const val A_OKAY = 0x59414B4F
    private const val A_CLSE = 0x45534C43
    private const val A_WRTE = 0x45545257
    private const val ADB_VERSION = 0x01000000
    private const val MAX_DATA = 4096

    // Extended security audit port list covering remote shells, ADB, TVs, CCTV, DBs & IoT
    val fullSecurityPorts: List<Int> = listOf(
        20, 21, 22, 23, 25, 53, 69, 80, 81, 110, 123, 135, 139, 143, 161, 389,
        443, 445, 515, 548, 554, 631, 993, 995, 1080, 1433, 1723, 1883, 1900,
        2049, 2222, 2375, 3000, 3128, 3306, 3389, 3478, 4444, 4747, 5000, 5001,
        5060, 5353, 5432, 5554, 5555, 5556, 5900, 5901, 6379, 6466, 6467, 6668,
        7000, 7547, 8000, 8008, 8009, 8080, 8081, 8090, 8123, 8291, 8443, 8554,
        8883, 8888, 9000, 9090, 9100, 10000, 27017, 32400, 34567, 37777, 49152, 62078
    ).distinct().sorted()

    sealed class AdbResult {
        data class Success(val output: String) : AdbResult()
        data class AuthRequired(val port: Int) : AdbResult()
        data class Error(val message: String) : AdbResult()
    }

    suspend fun checkAdbPort(host: String, port: Int = 5555): String = withContext(Dispatchers.IO) {
        val open = runCatching {
            Socket().use { it.connect(InetSocketAddress(host, port), 1400) }
            true
        }.getOrDefault(false)
        if (!open) return@withContext "Closed (Safe — ADB port $port is not reachable)"
        try {
            Socket().use { socket ->
                socket.soTimeout = 2200
                socket.connect(InetSocketAddress(host, port), 1600)
                val out = socket.getOutputStream()
                val inp = DataInputStream(socket.getInputStream())
                writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray())
                val resp = readPacket(inp) ?: return@withContext "OPEN (Port $port reachable, no ADB banner)"
                when (resp.command) {
                    A_CNXN -> "OPEN — Unauthenticated ADB shell active (HIGH SECURITY RISK)"
                    A_AUTH -> "OPEN — ADB enabled (requires RSA authorization on TV)"
                    else -> "OPEN — Port $port active"
                }
            }
        } catch (_: Exception) {
            "OPEN (Port $port reachable)"
        }
    }

    suspend fun runShellCommand(host: String, command: String, port: Int = 5555): AdbResult =
        withContext(Dispatchers.IO) {
            val cleanCmd = command.trim()
            if (cleanCmd.isBlank()) return@withContext AdbResult.Error("Command is empty")
            try {
                Socket().use { socket ->
                    socket.soTimeout = 5000
                    socket.connect(InetSocketAddress(host, port), 2500)
                    val out = socket.getOutputStream()
                    val inp = DataInputStream(socket.getInputStream())

                    // 1. Handshake
                    writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray())
                    val cnxnResp = readPacket(inp)
                        ?: return@withContext AdbResult.Error("No ADB response from $host:$port")
                    when (cnxnResp.command) {
                        A_AUTH -> return@withContext AdbResult.AuthRequired(port)
                        A_CNXN -> Unit
                        else -> return@withContext AdbResult.Error("Unexpected ADB reply on port $port")
                    }

                    // 2. Open shell stream
                    val localId = 1
                    writePacket(out, A_OPEN, localId, 0, "shell:$cleanCmd\u0000".toByteArray())

                    val outputBuf = StringBuilder()
                    var remoteId = 0
                    val deadline = System.currentTimeMillis() + 5500L
                    while (System.currentTimeMillis() < deadline) {
                        val pkt = runCatching { readPacket(inp) }.getOrNull() ?: break
                        when (pkt.command) {
                            A_OKAY -> {
                                remoteId = pkt.arg0
                            }
                            A_WRTE -> {
                                remoteId = pkt.arg0
                                outputBuf.append(String(pkt.data, Charsets.UTF_8))
                                writePacket(out, A_OKAY, localId, remoteId, ByteArray(0))
                            }
                            A_CLSE -> {
                                break
                            }
                        }
                    }
                    if (remoteId != 0) {
                        runCatching { writePacket(out, A_CLSE, localId, remoteId, ByteArray(0)) }
                    }
                    val text = outputBuf.toString().trim()
                    AdbResult.Success(if (text.isBlank()) "Command executed (no output)." else text.take(4000))
                }
            } catch (e: java.net.ConnectException) {
                AdbResult.Error("Port $port is closed on $host (enable Wireless Debugging / ADB on your TV first).")
            } catch (e: Exception) {
                AdbResult.Error(e.message ?: "Connection failed")
            }
        }

    suspend fun fetchCastDeviceInfo(ip: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("http://$ip:8008/setup/eureka_info?params=name,build_info,device_info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 1600
                readTimeout = 1600
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val name = json.optString("name")
            val version = json.optJSONObject("build_info")?.optString("cast_build_revision").orEmpty()
            val model = json.optJSONObject("device_info")?.optString("model_name").orEmpty()
            buildString {
                if (name.isNotBlank()) append("Name: $name\n")
                if (model.isNotBlank()) append("Model: $model\n")
                if (version.isNotBlank()) append("Cast Build: $version")
            }.trim().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray
    )

    private fun writePacket(out: OutputStream, command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val checksum = data.sumOf { it.toInt() and 0xFF }
        val buf = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(data.size)
        buf.putInt(checksum)
        buf.putInt(command xor -1)
        if (data.isNotEmpty()) buf.put(data)
        out.write(buf.array())
        out.flush()
    }

    private fun readPacket(inp: DataInputStream): AdbPacket? {
        val header = ByteArray(24)
        inp.readFully(header)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val len = buf.int.coerceIn(0, 65536)
        buf.int // checksum
        buf.int // magic
        val data = ByteArray(len)
        if (len > 0) inp.readFully(data)
        return AdbPacket(command, arg0, arg1, data)
    }
}
