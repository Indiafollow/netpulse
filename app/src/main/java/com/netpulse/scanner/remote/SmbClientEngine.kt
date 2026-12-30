package com.netpulse.scanner.remote

import android.content.Context
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

data class SmbEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastWriteMs: Long
)

data class SmbShareProbe(
    val shareName: String,
    val accessible: Boolean,
    val note: String
)

/**
 * Authorized SMB2/SMB3 file browser powered by smbj (port 445).
 * Connects strictly with user-provided credentials (or explicit guest toggle).
 */
object SmbClientEngine {

    val commonShareNames = listOf(
        "Public", "Users", "Shared", "Share", "Documents", "Downloads",
        "Media", "Videos", "Music", "Backup", "C$", "D$", "E$"
    )

    private fun buildClient(): SMBClient {
        val cfg = SmbConfig.builder()
            .withTimeout(8, TimeUnit.SECONDS)
            .withSoTimeout(10, TimeUnit.SECONDS)
            .build()
        return SMBClient(cfg)
    }

    private fun buildAuth(username: String, password: String, domain: String, guest: Boolean): AuthenticationContext {
        return if (guest) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(username.trim(), password.toCharArray(), domain.trim())
        }
    }

    suspend fun probeShares(
        host: String,
        port: Int = 445,
        username: String,
        password: String,
        domain: String = "",
        guest: Boolean = false
    ): Result<List<SmbShareProbe>> = withContext(Dispatchers.IO) {
        runCatching {
            val found = mutableListOf<SmbShareProbe>()
            buildClient().use { client ->
                client.connect(host.trim(), port).use { conn ->
                    val session = conn.authenticate(buildAuth(username, password, domain, guest))
                    session.use { s ->
                        for (name in commonShareNames) {
                            val probe = runCatching {
                                s.connectShare(name).use { share ->
                                    if (share is DiskShare) {
                                        share.list("") // quick read check
                                    }
                                    SmbShareProbe(name, true, "Accessible")
                                }
                            }.getOrElse { e ->
                                val msg = e.message.orEmpty()
                                val note = when {
                                    "STATUS_BAD_NETWORK_NAME" in msg -> "Not found"
                                    "STATUS_ACCESS_DENIED" in msg -> "Access denied"
                                    else -> msg.take(60).ifBlank { e.javaClass.simpleName }
                                }
                                SmbShareProbe(name, false, note)
                            }
                            if (probe.accessible || probe.note == "Access denied") {
                                found.add(probe)
                            }
                        }
                    }
                }
            }
            found
        }
    }

    suspend fun listDirectory(
        host: String,
        port: Int = 445,
        shareName: String,
        path: String,
        username: String,
        password: String,
        domain: String = "",
        guest: Boolean = false
    ): Result<List<SmbEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = path.trim().trim('/').replace('/', '\\')
            buildClient().use { client ->
                client.connect(host.trim(), port).use { conn ->
                    conn.authenticate(buildAuth(username, password, domain, guest)).use { session ->
                        val share = session.connectShare(shareName.trim()) as? DiskShare
                            ?: error("'$shareName' is not a file share")
                        share.use { ds ->
                            ds.list(cleanPath)
                                .filter { it.fileName != "." && it.fileName != ".." }
                                .map { info ->
                                    val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                                    val nextPath = if (cleanPath.isBlank()) info.fileName else "$cleanPath\\${info.fileName}"
                                    SmbEntry(
                                        name = info.fileName,
                                        path = nextPath,
                                        isDirectory = isDir,
                                        sizeBytes = if (isDir) 0L else info.endOfFile,
                                        lastWriteMs = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                                    )
                                }
                                .sortedWith(compareByDescending<SmbEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                        }
                    }
                }
            }
        }
    }

    suspend fun readFilePreview(
        host: String,
        port: Int = 445,
        shareName: String,
        filePath: String,
        username: String,
        password: String,
        domain: String = "",
        guest: Boolean = false,
        maxBytes: Int = 65_536
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = filePath.trim().trim('/').replace('/', '\\')
            buildClient().use { client ->
                client.connect(host.trim(), port).use { conn ->
                    conn.authenticate(buildAuth(username, password, domain, guest)).use { session ->
                        val share = session.connectShare(shareName.trim()) as? DiskShare
                            ?: error("'$shareName' is not a file share")
                        share.use { ds ->
                            ds.openFile(
                                cleanPath,
                                EnumSet.of(AccessMask.GENERIC_READ),
                                null,
                                SMB2ShareAccess.ALL,
                                SMB2CreateDisposition.FILE_OPEN,
                                null
                            ).use { file ->
                                val bos = ByteArrayOutputStream()
                                file.inputStream.use { inp ->
                                    val buf = ByteArray(4096)
                                    while (bos.size() < maxBytes) {
                                        val n = inp.read(buf, 0, minOf(buf.size, maxBytes - bos.size()))
                                        if (n <= 0) break
                                        bos.write(buf, 0, n)
                                    }
                                }
                                val bytes = bos.toByteArray()
                                val sample = minOf(bytes.size, 256)
                                val binaryCount = (0 until sample).count { i ->
                                    val c = bytes[i].toInt() and 0xFF
                                    c < 9 || (c in 14..31)
                                }
                                if (sample > 0 && binaryCount > sample * 0.25) {
                                    "[Binary file (${bytes.size}+ bytes) — tap Download to save & open it]"
                                } else {
                                    String(bytes, Charsets.UTF_8)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun downloadFile(
        context: Context,
        host: String,
        port: Int = 445,
        shareName: String,
        filePath: String,
        fileName: String,
        username: String,
        password: String,
        domain: String = "",
        guest: Boolean = false
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = filePath.trim().trim('/').replace('/', '\\')
            val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(outDir, safeName)

            buildClient().use { client ->
                client.connect(host.trim(), port).use { conn ->
                    conn.authenticate(buildAuth(username, password, domain, guest)).use { session ->
                        val share = session.connectShare(shareName.trim()) as? DiskShare
                            ?: error("'$shareName' is not a file share")
                        share.use { ds ->
                            ds.openFile(
                                cleanPath,
                                EnumSet.of(AccessMask.GENERIC_READ),
                                null,
                                SMB2ShareAccess.ALL,
                                SMB2CreateDisposition.FILE_OPEN,
                                null
                            ).use { file ->
                                file.inputStream.use { inp ->
                                    FileOutputStream(dest).use { out ->
                                        inp.copyTo(out)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            dest
        }
    }
}
