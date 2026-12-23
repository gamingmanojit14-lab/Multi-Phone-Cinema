package com.example.core.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure Kotlin RFC 6455 WebSocket server designed for zero-dependency offline LAN signaling.
 */
class SimpleWebSocketServer(
    private val onClientConnected: (clientId: String, remoteIp: String) -> Unit,
    private val onTextMessage: (clientId: String, remoteIp: String, text: String) -> Unit,
    private val onClientDisconnected: (clientId: String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val clients = ConcurrentHashMap<String, ClientConnection>()

    @Volatile
    var boundPort: Int = 0
        private set

    private data class ClientConnection(
        val id: String,
        val remoteIp: String,
        val socket: Socket,
        val output: OutputStream,
        val writeLock: Any = Any()
    )

    fun start(preferredPort: Int): Int {
        stop()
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
                val clientSocket = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                clientSocket.tcpNoDelay = true
                scope.launch { handleClient(clientSocket) }
            }
        }
        return boundPort
    }

    private fun handleClient(socket: Socket) {
        val clientId = UUID.randomUUID().toString()
        val remoteIp = socket.inetAddress?.hostAddress ?: "unknown"
        try {
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headers = readHttpHeaders(input) ?: run {
                socket.close()
                return
            }
            val wsKey = headers["sec-websocket-key"] ?: run {
                output.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                socket.close()
                return
            }

            val acceptKey = computeAcceptKey(wsKey.trim())
            val response = buildString {
                append("HTTP/1.1 101 Switching Protocols\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Accept: $acceptKey\r\n\r\n")
            }
            output.write(response.toByteArray(Charsets.US_ASCII))
            output.flush()

            val conn = ClientConnection(clientId, remoteIp, socket, output)
            clients[clientId] = conn
            onClientConnected(clientId, remoteIp)

            val dataIn = DataInputStream(input)
            while (!socket.isClosed) {
                val b1 = dataIn.read()
                if (b1 == -1) break
                val opcode = b1 and 0x0F
                val b2 = dataIn.read()
                if (b2 == -1) break
                val masked = (b2 and 0x80) != 0
                var payloadLen = (b2 and 0x7F).toLong()
                when (payloadLen) {
                    126L -> payloadLen = dataIn.readUnsignedShort().toLong()
                    127L -> payloadLen = dataIn.readLong()
                }
                if (payloadLen < 0 || payloadLen > 4 * 1024 * 1024) break

                val maskKey = if (masked) ByteArray(4).also { dataIn.readFully(it) } else null
                val payload = ByteArray(payloadLen.toInt())
                dataIn.readFully(payload)
                if (maskKey != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                    }
                }

                when (opcode) {
                    0x1 -> onTextMessage(clientId, remoteIp, String(payload, Charsets.UTF_8))
                    0x8 -> {
                        sendFrame(conn, 0x8, ByteArray(0))
                        break
                    }
                    0x9 -> sendFrame(conn, 0xA, payload) // Ping -> Pong
                    else -> Unit
                }
            }
        } catch (_: Exception) {
            // Connection dropped or closed
        } finally {
            clients.remove(clientId)
            runCatching { socket.close() }
            onClientDisconnected(clientId)
        }
    }

    fun sendToClient(clientId: String, text: String): Boolean {
        val conn = clients[clientId] ?: return false
        return sendFrame(conn, 0x1, text.toByteArray(Charsets.UTF_8))
    }

    fun broadcast(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        clients.values.forEach { sendFrame(it, 0x1, bytes) }
    }

    fun disconnectClient(clientId: String) {
        clients.remove(clientId)?.let {
            runCatching { it.socket.close() }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        clients.values.forEach { runCatching { it.socket.close() } }
        clients.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
    }

    private fun sendFrame(conn: ClientConnection, opcode: Int, payload: ByteArray): Boolean {
        return try {
            synchronized(conn.writeLock) {
                val out = conn.output
                out.write(0x80 or (opcode and 0x0F))
                val len = payload.size
                when {
                    len <= 125 -> out.write(len)
                    len <= 65535 -> {
                        out.write(126)
                        out.write((len shr 8) and 0xFF)
                        out.write(len and 0xFF)
                    }
                    else -> {
                        out.write(127)
                        for (shift in 56 downTo 0 step 8) {
                            out.write(((len.toLong() shr shift) and 0xFF).toInt())
                        }
                    }
                }
                if (payload.isNotEmpty()) {
                    out.write(payload)
                }
                out.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun computeAcceptKey(key: String): String {
        val magic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1")
        val digest = sha1.digest((key + magic).toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    private fun readHttpHeaders(input: InputStream): Map<String, String>? {
        val buffer = ByteArrayOutputStream()
        var matchedEnd = 0
        while (buffer.size() < 16_384) {
            val b = input.read()
            if (b == -1) return null
            buffer.write(b)
            matchedEnd = when {
                (matchedEnd == 0 || matchedEnd == 2) && b == '\r'.code -> matchedEnd + 1
                (matchedEnd == 1 || matchedEnd == 3) && b == '\n'.code -> matchedEnd + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matchedEnd == 4) break
        }
        val text = String(buffer.toByteArray(), Charsets.ISO_8859_1)
        val lines = text.split("\r\n")
        val map = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon > 0) {
                map[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        return map
    }
}
