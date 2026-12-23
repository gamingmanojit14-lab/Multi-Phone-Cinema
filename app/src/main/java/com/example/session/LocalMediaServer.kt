package com.example.session

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.core.security.SessionSecurity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.channels.FileChannel

data class HttpByteRange(val start: Long, val endInclusive: Long) {
    val length: Long get() = (endInclusive - start) + 1L
}

object HttpRangeParser {
    fun parse(headerValue: String?, totalLength: Long): HttpByteRange? {
        if (headerValue.isNullOrBlank() || totalLength <= 0L) return null
        val trimmed = headerValue.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
        val spec = trimmed.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null

        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()

        return when {
            startStr.isEmpty() && endStr.isNotEmpty() -> {
                val suffixLen = endStr.toLongOrNull() ?: return null
                if (suffixLen <= 0L) return null
                val start = (totalLength - suffixLen).coerceAtLeast(0L)
                HttpByteRange(start, totalLength - 1L)
            }
            startStr.isNotEmpty() && endStr.isEmpty() -> {
                val start = startStr.toLongOrNull() ?: return null
                if (start < 0L || start >= totalLength) return null
                HttpByteRange(start, totalLength - 1L)
            }
            startStr.isNotEmpty() && endStr.isNotEmpty() -> {
                val start = startStr.toLongOrNull() ?: return null
                val end = endStr.toLongOrNull() ?: return null
                if (start < 0L || start >= totalLength || end < start) return null
                HttpByteRange(start, end.coerceAtMost(totalLength - 1L))
            }
            else -> null
        }
    }
}

/**
 * Embedded HTTP/1.1 media server serving a single Host-selected local video file to
 * concurrent Receiver phones with RFC 9110 byte-range seeking, MIME detection,
 * constant-time session token auth, and SAF random-access staging fallback.
 */
class LocalMediaServer(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    private var activeUri: Uri? = null

    @Volatile
    private var activeFile: File? = null

    @Volatile
    private var activeMimeType: String = "video/mp4"

    @Volatile
    private var activeLength: Long = 0L

    @Volatile
    private var activeToken: String = ""

    @Volatile
    private var expiresAtEpochMs: Long = 0L

    private var stagedTempFile: File? = null

    fun configureMedia(
        uri: Uri,
        mimeType: String,
        knownSizeBytes: Long,
        token: String,
        expiresAtMs: Long,
        supportsSeekableFd: Boolean = true
    ) {
        activeMimeType = mimeType.ifBlank { "video/mp4" }
        activeToken = token
        expiresAtEpochMs = expiresAtMs
        activeUri = uri
        activeFile = null

        val pfdLength = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        }.getOrDefault(-1L)

        if (supportsSeekableFd && pfdLength > 0L) {
            activeLength = pfdLength
            clearStagedFile()
        } else if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            activeFile = f
            activeLength = f.length()
        } else {
            // Safe temporary staging for document providers that don't expose seekable FD
            activeLength = knownSizeBytes
            stageUriToCache(uri)
        }
    }

    /**
     * Direct file binding helper (used in JVM unit/integration tests and staged files).
     */
    fun configureFile(
        file: File,
        mimeType: String = "video/mp4",
        token: String,
        expiresAtMs: Long = System.currentTimeMillis() + SessionSecurity.DEFAULT_SESSION_TTL_MS
    ) {
        activeUri = null
        activeFile = file
        activeMimeType = mimeType
        activeLength = file.length()
        activeToken = token
        expiresAtEpochMs = expiresAtMs
    }

    private fun stageUriToCache(uri: Uri) {
        runCatching {
            clearStagedFile()
            val dir = File(context.cacheDir, "cinema_staging").apply { mkdirs() }
            val temp = File(dir, "staged_movie_${System.currentTimeMillis()}.bin")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (temp.exists() && temp.length() > 0L) {
                stagedTempFile = temp
                activeFile = temp
                activeLength = temp.length()
            }
        }
    }

    fun start(preferredPort: Int): Int {
        stopServerOnly()
        val socket = ServerSocket()
        socket.reuseAddress = true
        try {
            socket.bind(InetSocketAddress("0.0.0.0", preferredPort))
        } catch (_: Exception) {
            socket.bind(InetSocketAddress("0.0.0.0", 0))
        }
        serverSocket = socket
        boundPort = socket.localPort

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                client.tcpNoDelay = true
                scope.launch { handleRequest(client) }
            }
        }
        return boundPort
    }

    fun buildStreamUrl(hostIp: String, token: String): String {
        return "http://$hostIp:$boundPort/media?token=$token"
    }

    private fun handleRequest(socket: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
            val output = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeSimpleResponse(output, 400, "Bad Request", "Malformed HTTP request")
                return
            }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            if (method != "GET" && method != "HEAD") {
                writeSimpleResponse(output, 405, "Method Not Allowed", "Only GET and HEAD supported")
                return
            }

            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")
            if (path != "/media") {
                writeSimpleResponse(output, 404, "Not Found", "Unknown media endpoint")
                return
            }

            if (SessionSecurity.isExpired(expiresAtEpochMs)) {
                writeSimpleResponse(output, 403, "Forbidden", "Session expired")
                return
            }

            val queryToken = parseQueryParam(query, "token")
            val headerToken = headers["x-cinema-token"]
            val suppliedToken = queryToken ?: headerToken ?: ""
            if (activeToken.isEmpty() || !SessionSecurity.constantTimeEquals(activeToken, suppliedToken)) {
                writeSimpleResponse(output, 401, "Unauthorized", "Invalid or missing session token")
                return
            }

            val totalLength = activeLength
            if (totalLength <= 0L || (activeFile == null && activeUri == null)) {
                writeSimpleResponse(output, 503, "Service Unavailable", "No movie configured")
                return
            }

            val rangeHeader = headers["range"]
            if (rangeHeader != null) {
                val range = HttpRangeParser.parse(rangeHeader, totalLength)
                if (range == null) {
                    val responseHeaders = buildString {
                        append("HTTP/1.1 416 Range Not Satisfiable\r\n")
                        append("Content-Range: bytes */$totalLength\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(responseHeaders.toByteArray(Charsets.ISO_8859_1))
                    output.flush()
                    return
                }
                val responseHeaders = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Type: $activeMimeType\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Range: bytes ${range.start}-${range.endInclusive}/$totalLength\r\n")
                    append("Content-Length: ${range.length}\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(responseHeaders.toByteArray(Charsets.ISO_8859_1))
                if (method == "GET") {
                    streamByteRange(output, range.start, range.length)
                }
                output.flush()
            } else {
                val responseHeaders = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $activeMimeType\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: $totalLength\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(responseHeaders.toByteArray(Charsets.ISO_8859_1))
                if (method == "GET") {
                    streamByteRange(output, 0L, totalLength)
                }
                output.flush()
            }
        } catch (_: Exception) {
            // Client aborted seek/connection cleanly
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun streamByteRange(output: OutputStream, start: Long, length: Long) {
        val buffer = ByteArray(64 * 1024)
        val file = activeFile
        val uri = activeUri

        val pfd: ParcelFileDescriptor? = if (file == null && uri != null) {
            context.contentResolver.openFileDescriptor(uri, "r")
        } else null

        val fis = when {
            file != null -> FileInputStream(file)
            pfd != null -> FileInputStream(pfd.fileDescriptor)
            else -> return
        }

        try {
            fis.use { stream ->
                val channel: FileChannel = stream.channel
                channel.position(start)
                var remaining = length
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = stream.read(buffer, 0, toRead)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        } finally {
            runCatching { pfd?.close() }
        }
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun parseQueryParam(query: String, key: String): String? {
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val k = pair.substringBefore('=')
            if (k == key) {
                val raw = pair.substringAfter('=', "")
                return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        return null
    }

    fun clearStagedFile() {
        stagedTempFile?.let { runCatching { it.delete() } }
        stagedTempFile = null
    }

    private fun stopServerOnly() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
    }

    fun stop() {
        stopServerOnly()
        activeToken = ""
        activeUri = null
        activeFile = null
        activeLength = 0L
        clearStagedFile()
    }
}
