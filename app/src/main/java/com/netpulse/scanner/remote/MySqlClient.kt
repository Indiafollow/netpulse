package com.netpulse.scanner.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

data class MySqlBanner(
    val protocolVersion: Int,
    val serverVersion: String,
    val threadId: Long,
    val authPlugin: String,
    val supportsSsl: Boolean,
    val salt: ByteArray
) {
    override fun equals(other: Any?): Boolean = other is MySqlBanner && serverVersion == other.serverVersion && threadId == other.threadId
    override fun hashCode(): Int = serverVersion.hashCode() * 31 + threadId.hashCode()
}

data class MySqlQueryResult(
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val okMessage: String? = null,
    val error: String? = null
)

/**
 * Pure-Kotlin lightweight MySQL / MariaDB 4.1 wire-protocol client (port 3306).
 * Zero external JDBC/R8 bloat. Supports banner inspection, mysql_native_password login
 * (including blank password for local XAMPP/dev setups), and COM_QUERY table results.
 */
object MySqlClient {

    suspend fun probeBanner(host: String, port: Int = 3306): Result<MySqlBanner> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.soTimeout = 4000
                s.connect(InetSocketAddress(host.trim(), port), 3000)
                val inp = DataInputStream(s.getInputStream())
                val pkt = readPacket(inp) ?: error("Empty response from $host:$port")
                if ((pkt.payload[0].toInt() and 0xFF) == 0xFF) {
                    error(parseErrMessage(pkt.payload))
                }
                parseInitialHandshake(pkt.payload)
            }
        }
    }

    suspend fun executeQuery(
        host: String,
        port: Int = 3306,
        username: String,
        password: String,
        database: String,
        sql: String
    ): MySqlQueryResult = withContext(Dispatchers.IO) {
        try {
            Socket().use { s ->
                s.soTimeout = 6000
                s.connect(InetSocketAddress(host.trim(), port), 3000)
                val inp = DataInputStream(s.getInputStream())
                val out = s.getOutputStream()

                // 1. Greeting
                val greet = readPacket(inp) ?: return@withContext MySqlQueryResult(error = "No server greeting")
                if ((greet.payload[0].toInt() and 0xFF) == 0xFF) {
                    return@withContext MySqlQueryResult(error = parseErrMessage(greet.payload))
                }
                val banner = parseInitialHandshake(greet.payload)

                // 2. Auth response (mysql_native_password)
                val authResp = buildHandshakeResponse41(
                    user = username.trim(),
                    password = password,
                    database = database.trim(),
                    salt = banner.salt,
                    plugin = if (banner.authPlugin.contains("native", true) || banner.authPlugin.isBlank())
                        "mysql_native_password" else banner.authPlugin
                )
                writePacket(out, greet.seq + 1, authResp)

                val loginReply = readPacket(inp) ?: return@withContext MySqlQueryResult(error = "Connection closed during login")
                when (loginReply.payload[0].toInt() and 0xFF) {
                    0x00 -> Unit // OK
                    0xFF -> return@withContext MySqlQueryResult(error = parseErrMessage(loginReply.payload))
                    0xFE -> {
                        val requestedPlugin = readNullTerminated(loginReply.payload, 1).first
                        if (requestedPlugin.contains("caching_sha2_password", true)) {
                            return@withContext MySqlQueryResult(
                                error = "MySQL 8+ requested 'caching_sha2_password' (non-TLS auth unsupported). For local dev DBs, alter user to mysql_native_password or use a TLS MySQL client."
                            )
                        }
                        if (requestedPlugin.contains("mysql_native_password", true)) {
                            val newSalt = readNullTerminated(loginReply.payload, 1 + requestedPlugin.length + 1).first.toByteArray(Charsets.ISO_8859_1)
                            val scramble = nativePasswordScramble(password, if (newSalt.size >= 20) newSalt.copyOf(20) else banner.salt)
                            writePacket(out, loginReply.seq + 1, scramble)
                            val second = readPacket(inp) ?: return@withContext MySqlQueryResult(error = "Closed after auth switch")
                            if ((second.payload[0].toInt() and 0xFF) == 0xFF) {
                                return@withContext MySqlQueryResult(error = parseErrMessage(second.payload))
                            }
                        } else {
                            return@withContext MySqlQueryResult(error = "Unsupported MySQL auth plugin: $requestedPlugin")
                        }
                    }
                    else -> {
                        return@withContext MySqlQueryResult(
                            error = "Server '${banner.serverVersion}' requested plugin '${banner.authPlugin}' (extra auth step)."
                        )
                    }
                }

                // 3. Send COM_QUERY (0x03)
                val qPayload = ByteArrayOutputStream().apply {
                    write(0x03)
                    write(sql.trim().toByteArray(Charsets.UTF_8))
                }.toByteArray()
                writePacket(out, 0, qPayload)

                val first = readPacket(inp) ?: return@withContext MySqlQueryResult(error = "No query response")
                val tag = first.payload[0].toInt() and 0xFF
                when (tag) {
                    0x00 -> return@withContext MySqlQueryResult(okMessage = "OK — command executed (${banner.serverVersion})")
                    0xFF -> return@withContext MySqlQueryResult(error = parseErrMessage(first.payload))
                }

                // ResultSet: column count
                val colCount = readLenEncInt(first.payload, 0).first.toInt().coerceIn(0, 64)
                val cols = mutableListOf<String>()
                for (i in 0 until colCount) {
                    val colPkt = readPacket(inp) ?: break
                    cols.add(parseColumnName(colPkt.payload))
                }
                // EOF packet after column definitions
                readPacket(inp)

                // Read rows (cap 100 rows for mobile RAM safety)
                val rows = mutableListOf<List<String>>()
                while (rows.size < 100) {
                    val rowPkt = readPacket(inp) ?: break
                    val rTag = rowPkt.payload[0].toInt() and 0xFF
                    if (rTag == 0xFE && rowPkt.payload.size < 9) break
                    if (rTag == 0xFF) return@withContext MySqlQueryResult(error = parseErrMessage(rowPkt.payload))
                    rows.add(parseTextRow(rowPkt.payload, colCount))
                }

                MySqlQueryResult(columns = cols, rows = rows)
            }
        } catch (e: Exception) {
            MySqlQueryResult(error = e.message ?: e.javaClass.simpleName)
        }
    }

    internal fun parseInitialHandshake(payload: ByteArray): MySqlBanner {
        val proto = payload[0].toInt() and 0xFF
        val (ver, pos1) = readNullTerminated(payload, 1)
        var pos = pos1
        val threadId = u32Le(payload, pos); pos += 4
        val salt1 = payload.copyOfRange(pos, minOf(pos + 8, payload.size)); pos += 8
        pos += 1 // filler
        val capLow = if (pos + 2 <= payload.size) u16Le(payload, pos) else 0; pos += 2
        pos += 1 // charset
        pos += 2 // status flags
        val capHigh = if (pos + 2 <= payload.size) u16Le(payload, pos) else 0; pos += 2
        val caps = capLow or (capHigh shl 16)
        val authPluginDataLen = if (pos < payload.size) payload[pos].toInt() and 0xFF else 0; pos += 1
        pos += 10 // reserved

        var salt = salt1
        if ((caps and 0x00008000) != 0) { // CLIENT_SECURE_CONNECTION
            val part2Len = maxOf(13, authPluginDataLen - 8)
            val end = minOf(pos + part2Len, payload.size)
            val salt2 = payload.copyOfRange(pos, end)
            val cleanSalt2 = if (salt2.isNotEmpty() && salt2.last() == 0.toByte()) salt2.copyOf(salt2.size - 1) else salt2
            salt = salt1 + cleanSalt2
            pos += part2Len
        }
        val plugin = if ((caps and 0x00080000) != 0 && pos < payload.size) {
            readNullTerminated(payload, pos).first
        } else "mysql_native_password"

        val supportsSsl = (caps and 0x00000800) != 0 // CLIENT_SSL
        return MySqlBanner(proto, ver, threadId, plugin, supportsSsl, salt.take(20).toByteArray())
    }

    internal fun nativePasswordScramble(password: String, salt: ByteArray): ByteArray {
        if (password.isEmpty()) return ByteArray(0)
        val sha1 = MessageDigest.getInstance("SHA-1")
        val stage1 = sha1.digest(password.toByteArray(Charsets.UTF_8))
        sha1.reset()
        val stage2 = sha1.digest(stage1)
        sha1.reset()
        sha1.update(salt)
        sha1.update(stage2)
        val stage3 = sha1.digest()
        return ByteArray(stage1.size) { i -> (stage1[i].toInt() xor stage3[i].toInt()).toByte() }
    }

    private fun buildHandshakeResponse41(
        user: String,
        password: String,
        database: String,
        salt: ByteArray,
        plugin: String
    ): ByteArray {
        var caps = 0x00000001 or // CLIENT_LONG_PASSWORD
            0x00000004 or // CLIENT_LONG_FLAG
            0x00000200 or // CLIENT_PROTOCOL_41
            0x00008000 or // CLIENT_SECURE_CONNECTION
            0x00080000    // CLIENT_PLUGIN_AUTH
        if (database.isNotBlank()) caps = caps or 0x00000008 // CLIENT_CONNECT_WITH_DB

        val authBytes = nativePasswordScramble(password, salt)
        val bos = ByteArrayOutputStream()
        writeU32Le(bos, caps.toLong())
        writeU32Le(bos, 16_777_216L) // max packet size
        bos.write(33) // utf8_general_ci
        repeat(23) { bos.write(0) }
        bos.write(user.toByteArray(Charsets.UTF_8)); bos.write(0)
        bos.write(authBytes.size)
        if (authBytes.isNotEmpty()) bos.write(authBytes)
        if (database.isNotBlank()) {
            bos.write(database.toByteArray(Charsets.UTF_8)); bos.write(0)
        }
        bos.write(plugin.toByteArray(Charsets.UTF_8)); bos.write(0)
        return bos.toByteArray()
    }

    private data class RawPkt(val seq: Int, val payload: ByteArray)

    private fun readPacket(inp: DataInputStream): RawPkt? {
        val hdr = ByteArray(4)
        return try {
            inp.readFully(hdr)
            val len = (hdr[0].toInt() and 0xFF) or
                ((hdr[1].toInt() and 0xFF) shl 8) or
                ((hdr[2].toInt() and 0xFF) shl 16)
            val seq = hdr[3].toInt() and 0xFF
            val payload = ByteArray(len)
            inp.readFully(payload)
            RawPkt(seq, payload)
        } catch (_: Exception) {
            null
        }
    }

    private fun writePacket(out: OutputStream, seq: Int, payload: ByteArray) {
        val hdr = byteArrayOf(
            (payload.size and 0xFF).toByte(),
            ((payload.size ushr 8) and 0xFF).toByte(),
            ((payload.size ushr 16) and 0xFF).toByte(),
            (seq and 0xFF).toByte()
        )
        out.write(hdr)
        out.write(payload)
        out.flush()
    }

    private fun parseErrMessage(payload: ByteArray): String {
        if (payload.size < 4) return "MySQL error"
        var pos = 3 // skip 0xFF + err_code(2)
        if (pos < payload.size && payload[pos] == '#'.code.toByte()) pos += 6 // SQLState marker + 5 chars
        return String(payload, pos, (payload.size - pos).coerceAtLeast(0), Charsets.UTF_8)
    }

    private fun parseColumnName(payload: ByteArray): String {
        var pos = 0
        repeat(4) { // skip catalog, schema, table, org_table
            val (_, next) = readLenEncString(payload, pos)
            pos = next
        }
        return readLenEncString(payload, pos).first
    }

    private fun parseTextRow(payload: ByteArray, colCount: Int): List<String> {
        val row = mutableListOf<String>()
        var pos = 0
        for (i in 0 until colCount) {
            if (pos >= payload.size) { row.add("NULL"); continue }
            if ((payload[pos].toInt() and 0xFF) == 0xFB) {
                row.add("NULL")
                pos++
            } else {
                val (s, next) = readLenEncString(payload, pos)
                row.add(s)
                pos = next
            }
        }
        return row
    }

    private fun readNullTerminated(data: ByteArray, start: Int): Pair<String, Int> {
        var i = start
        while (i < data.size && data[i] != 0.toByte()) i++
        return String(data, start, (i - start).coerceAtLeast(0), Charsets.UTF_8) to (i + 1)
    }

    private fun readLenEncInt(data: ByteArray, start: Int): Pair<Long, Int> {
        if (start >= data.size) return 0L to start
        val b = data[start].toInt() and 0xFF
        return when {
            b < 0xFB -> b.toLong() to (start + 1)
            b == 0xFC && start + 3 <= data.size -> u16Le(data, start + 1).toLong() to (start + 3)
            b == 0xFD && start + 4 <= data.size -> {
                val v = (data[start + 1].toLong() and 0xFF) or
                    ((data[start + 2].toLong() and 0xFF) shl 8) or
                    ((data[start + 3].toLong() and 0xFF) shl 16)
                v to (start + 4)
            }
            else -> 0L to (start + 1)
        }
    }

    private fun readLenEncString(data: ByteArray, start: Int): Pair<String, Int> {
        val (len, next) = readLenEncInt(data, start)
        val end = (next + len.toInt()).coerceAtMost(data.size)
        return String(data, next, (end - next).coerceAtLeast(0), Charsets.UTF_8) to end
    }

    private fun u16Le(d: ByteArray, p: Int): Int =
        (d[p].toInt() and 0xFF) or ((d[p + 1].toInt() and 0xFF) shl 8)

    private fun u32Le(d: ByteArray, p: Int): Long =
        (d[p].toLong() and 0xFF) or
            ((d[p + 1].toLong() and 0xFF) shl 8) or
            ((d[p + 2].toLong() and 0xFF) shl 16) or
            ((d[p + 3].toLong() and 0xFF) shl 24)

    private fun writeU32Le(bos: ByteArrayOutputStream, v: Long) {
        bos.write((v and 0xFF).toInt())
        bos.write(((v ushr 8) and 0xFF).toInt())
        bos.write(((v ushr 16) and 0xFF).toInt())
        bos.write(((v ushr 24) and 0xFF).toInt())
    }
}
