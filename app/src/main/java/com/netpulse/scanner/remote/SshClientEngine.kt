package com.netpulse.scanner.remote

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Properties

/**
 * Authorized SSH command runner powered by modern JSch (mwiede fork, port 22).
 * Connects strictly with user-provided username/password credentials.
 */
object SshClientEngine {

    suspend fun runCommand(
        host: String,
        port: Int = 22,
        username: String,
        password: String,
        command: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val jsch = JSch()
            val session = jsch.getSession(username.trim(), host.trim(), port)
            session.setPassword(password)
            val cfg = Properties().apply {
                put("StrictHostKeyChecking", "no")
                put("PreferredAuthentications", "password,keyboard-interactive")
            }
            session.setConfig(cfg)
            session.connect(6000)
            try {
                val channel = session.openChannel("exec") as ChannelExec
                channel.setCommand(command.trim())
                val outBuf = ByteArrayOutputStream()
                val errBuf = ByteArrayOutputStream()
                channel.outputStream = null
                channel.setErrStream(errBuf)
                val inp = channel.inputStream
                channel.connect(5000)

                val tmp = ByteArray(2048)
                val deadline = System.currentTimeMillis() + 12_000L
                while (System.currentTimeMillis() < deadline) {
                    while (inp.available() > 0 && outBuf.size() < 65_536) {
                        val n = inp.read(tmp, 0, tmp.size)
                        if (n < 0) break
                        outBuf.write(tmp, 0, n)
                    }
                    if (channel.isClosed) break
                    Thread.sleep(80)
                }
                val exit = channel.exitStatus
                channel.disconnect()

                val stdout = outBuf.toString(Charsets.UTF_8.name()).trimEnd()
                val stderr = errBuf.toString(Charsets.UTF_8.name()).trimEnd()
                buildString {
                    if (stdout.isNotBlank()) appendLine(stdout)
                    if (stderr.isNotBlank()) appendLine("[stderr]\n$stderr")
                    if (isEmpty()) append("(no output · exit $exit)")
                }.trimEnd()
            } finally {
                session.disconnect()
            }
        }
    }
}
