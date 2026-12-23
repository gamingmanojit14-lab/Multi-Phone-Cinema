package com.example.session

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.example.core.network.LocalNetworkHelper
import com.example.core.network.ProtocolCodec
import com.example.core.network.ProtocolTypes
import com.example.core.network.QrPairingJson
import com.example.core.network.SimpleWebSocketServer
import com.example.core.network.WireMessage
import com.example.core.security.SessionSecurity
import com.example.core.synchronization.WebRtcSyncManager
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.domain.models.VideoMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Authoritative Host session controller managing HTTP media serving, RFC 6455 WebSocket
 * signaling, LAN WebRTC peer connections, device assignment, and playback command broadcasts.
 */
class HostSessionManager(
    private val context: Context
) {
    val hostDeviceId: String = "host-${UUID.randomUUID().toString().take(8)}"
    val mediaServer = LocalMediaServer(context)
    val assignmentManager = DeviceAssignmentManager()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sequenceGen = AtomicLong(1L)
    private val clientToDeviceId = ConcurrentHashMap<String, String>()
    private val deviceToClientId = ConcurrentHashMap<String, String>()

    private var wsServer: SimpleWebSocketServer? = null
    private var webRtcManager: WebRtcSyncManager? = null
    private var heartbeatJob: Job? = null

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

    private val _devices = MutableStateFlow<List<ConnectedDevice>>(emptyList())
    val devices: StateFlow<List<ConnectedDevice>> = _devices.asStateFlow()

    private val _sessionId = MutableStateFlow("")
    val sessionId: StateFlow<String> = _sessionId.asStateFlow()

    private val _pin = MutableStateFlow("")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _token = MutableStateFlow("")
    val token: StateFlow<String> = _token.asStateFlow()

    private val _hostIp = MutableStateFlow(LocalNetworkHelper.getLocalIpAddress())
    val hostIp: StateFlow<String> = _hostIp.asStateFlow()

    private val _httpPort = MutableStateFlow(8765)
    val httpPort: StateFlow<Int> = _httpPort.asStateFlow()

    private val _wsPort = MutableStateFlow(8766)
    val wsPort: StateFlow<Int> = _wsPort.asStateFlow()

    private val _expiresAtMs = MutableStateFlow(0L)
    val expiresAtMs: StateFlow<Long> = _expiresAtMs.asStateFlow()

    private val _qrJson = MutableStateFlow("")
    val qrJson: StateFlow<String> = _qrJson.asStateFlow()

    private val _webRtcPeerCount = MutableStateFlow(0)
    val webRtcPeerCount: StateFlow<Int> = _webRtcPeerCount.asStateFlow()

    private var currentMovie: VideoMetadata? = null
    private var currentHostName: String = "Host Phone"

    fun startSession(
        hostName: String,
        screenCount: Int,
        hostPosition: ScreenPosition,
        movie: VideoMetadata?,
        audioMode: AudioRoutingMode
    ) {
        stopSession()
        currentHostName = hostName
        currentMovie = movie

        val sid = SessionSecurity.generateSessionId()
        val generatedPin = SessionSecurity.generatePin()
        val generatedToken = SessionSecurity.generateSessionToken()
        val expiry = System.currentTimeMillis() + SessionSecurity.DEFAULT_SESSION_TTL_MS

        _sessionId.value = sid
        _pin.value = generatedPin
        _token.value = generatedToken
        _expiresAtMs.value = expiry

        scope.launch {
            val ip = LocalNetworkHelper.getLocalIpAddress()
            _hostIp.value = ip

            val http = runCatching { mediaServer.start(8765) }.getOrDefault(0)
            _httpPort.value = http
            if (movie != null) {
                runCatching {
                    mediaServer.configureMedia(
                        uri = Uri.parse(movie.uriString),
                        mimeType = movie.mimeType,
                        knownSizeBytes = movie.fileSizeBytes,
                        token = generatedToken,
                        expiresAtMs = expiry,
                        supportsSeekableFd = movie.supportsSeekableFd
                    )
                }
            }

            val server = SimpleWebSocketServer(
                onClientConnected = { _, _ -> },
                onTextMessage = { clientId, remoteIp, text -> handleIncomingMessage(clientId, remoteIp, text) },
                onClientDisconnected = { clientId -> handleDisconnect(clientId) }
            )
            val ws = runCatching { server.start(8766) }.getOrDefault(0)
            wsServer = server
            _wsPort.value = ws

            _devices.value = assignmentManager.configure(
                newScreenCount = screenCount,
                newHostPosition = hostPosition,
                hostDeviceId = hostDeviceId,
                hostDeviceName = hostName,
                hostIp = ip
            )

            webRtcManager = WebRtcSyncManager(
                context = context,
                localDeviceId = hostDeviceId,
                sendSignal = { targetDeviceId, msg ->
                    deviceToClientId[targetDeviceId]?.let { cid ->
                        wsServer?.sendToClient(cid, ProtocolCodec.encode(msg))
                    }
                },
                onDataMessage = { peerId, json ->
                    ProtocolCodec.decode(json)?.let { msg ->
                        handleRtcDataMessage(peerId, msg)
                    }
                },
                onPeerStateChanged = { peerId, connected ->
                    _devices.value = assignmentManager.updateDevice(peerId) {
                        it.copy(
                            webRtcConnected = connected,
                            syncHealth = if (connected) SyncHealth.SYNCED else it.syncHealth
                        )
                    }
                    _webRtcPeerCount.value = webRtcManager?.connectedPeerCount() ?: 0
                }
            ).also {
                it.initialize()
                it.setAudioMixEnabled(audioMode == AudioRoutingMode.WEBRTC_MIX)
            }

            _qrJson.value = ProtocolCodec.encodeQr(
                QrPairingJson(
                    sid = sid,
                    ip = ip,
                    http = http,
                    ws = ws,
                    pin = generatedPin,
                    tok = generatedToken,
                    n = screenCount,
                    exp = expiry
                )
            )

            _sessionActive.value = true
            startHealthMonitor()
        }
    }

    fun updateMovie(movie: VideoMetadata) {
        currentMovie = movie
        if (!_sessionActive.value) return
        val tok = _token.value
        val exp = _expiresAtMs.value
        scope.launch {
            runCatching {
                mediaServer.configureMedia(
                    uri = Uri.parse(movie.uriString),
                    mimeType = movie.mimeType,
                    knownSizeBytes = movie.fileSizeBytes,
                    token = tok,
                    expiresAtMs = exp,
                    supportsSeekableFd = movie.supportsSeekableFd
                )
            }
            broadcastMovieReady(movie)
        }
    }

    fun updateLayout(screenCount: Int, hostPosition: ScreenPosition) {
        _devices.value = assignmentManager.configure(
            newScreenCount = screenCount,
            newHostPosition = hostPosition,
            hostDeviceId = hostDeviceId,
            hostDeviceName = currentHostName,
            hostIp = _hostIp.value
        )
        if (_sessionActive.value) {
            _qrJson.value = ProtocolCodec.encodeQr(
                QrPairingJson(
                    sid = _sessionId.value,
                    ip = _hostIp.value,
                    http = _httpPort.value,
                    ws = _wsPort.value,
                    pin = _pin.value,
                    tok = _token.value,
                    n = screenCount,
                    exp = _expiresAtMs.value
                )
            )
            broadcastAssignments()
        }
    }

    fun moveHostPosition(position: ScreenPosition) {
        _devices.value = assignmentManager.setHostPosition(position, hostDeviceId)
        if (_sessionActive.value) broadcastAssignments()
    }

    fun reassignDevicePosition(deviceId: String, position: ScreenPosition) {
        _devices.value = assignmentManager.reassignDevice(deviceId, position)
        if (_sessionActive.value) broadcastAssignments()
    }

    fun setAudioRoutingMode(mode: AudioRoutingMode) {
        webRtcManager?.setAudioMixEnabled(mode == AudioRoutingMode.WEBRTC_MIX)
        val msg = WireMessage(
            type = ProtocolTypes.AUDIO_MODE,
            sessionId = _sessionId.value,
            senderId = hostDeviceId,
            audioMode = mode.name
        )
        broadcastDual(msg)
    }

    fun broadcastPlaybackCommand(action: String, positionMs: Long, speed: Float) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val leadTimeNs = 120_000_000L // 120ms future execution target for LAN alignment
        val msg = WireMessage(
            type = ProtocolTypes.PLAYBACK_CMD,
            sessionId = _sessionId.value,
            senderId = hostDeviceId,
            action = action,
            positionMs = positionMs,
            playbackSpeed = speed,
            sequence = sequenceGen.getAndIncrement(),
            serverMonotonicNs = nowNs,
            targetMonotonicNs = nowNs + leadTimeNs
        )
        broadcastDual(msg)
    }

    fun isReadyForSyncedPlayback(): Boolean = assignmentManager.isCompleteForPlayback()

    fun getMovieStreamUrl(): String? {
        if (!_sessionActive.value || currentMovie == null) return null
        return mediaServer.buildStreamUrl(_hostIp.value, _token.value)
    }

    fun stopSession() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        val activeServer = wsServer
        val activeRtc = webRtcManager
        val wasActive = _sessionActive.value
        val sid = _sessionId.value
        wsServer = null
        webRtcManager = null
        _webRtcPeerCount.value = 0
        _sessionActive.value = false
        _qrJson.value = ""
        clientToDeviceId.clear()
        deviceToClientId.clear()

        scope.launch {
            if (wasActive && activeServer != null) {
                val endMsg = WireMessage(
                    type = ProtocolTypes.SESSION_END,
                    sessionId = sid,
                    senderId = hostDeviceId
                )
                runCatching { activeServer.broadcast(ProtocolCodec.encode(endMsg)) }
            }
            runCatching { activeRtc?.release() }
            runCatching { activeServer?.stop() }
            runCatching { mediaServer.stop() }
        }
    }

    private fun handleIncomingMessage(clientId: String, remoteIp: String, raw: String) {
        val msg = ProtocolCodec.decode(raw) ?: return
        when (msg.type) {
            ProtocolTypes.REGISTER -> handleRegister(clientId, remoteIp, msg)
            ProtocolTypes.CLOCK_PING -> {
                val pong = WireMessage(
                    type = ProtocolTypes.CLOCK_PONG,
                    sessionId = _sessionId.value,
                    senderId = hostDeviceId,
                    clientMonotonicNs = msg.clientMonotonicNs,
                    serverMonotonicNs = SystemClock.elapsedRealtimeNanos()
                )
                wsServer?.sendToClient(clientId, ProtocolCodec.encode(pong))
            }
            ProtocolTypes.HEARTBEAT -> handleHeartbeat(msg)
            ProtocolTypes.WEBRTC_ANSWER -> webRtcManager?.handleAnswer(msg)
            ProtocolTypes.WEBRTC_ICE -> webRtcManager?.handleIceCandidate(msg)
        }
    }

    private fun handleRtcDataMessage(peerId: String, msg: WireMessage) {
        when (msg.type) {
            ProtocolTypes.HEARTBEAT -> handleHeartbeat(msg.copy(senderId = peerId))
            ProtocolTypes.CLOCK_PING -> {
                val pong = WireMessage(
                    type = ProtocolTypes.CLOCK_PONG,
                    sessionId = _sessionId.value,
                    senderId = hostDeviceId,
                    clientMonotonicNs = msg.clientMonotonicNs,
                    serverMonotonicNs = SystemClock.elapsedRealtimeNanos()
                )
                webRtcManager?.broadcastSyncData(pong)
            }
        }
    }

    private fun handleRegister(clientId: String, remoteIp: String, msg: WireMessage) {
        if (SessionSecurity.isExpired(_expiresAtMs.value)) {
            sendError(clientId, "Session expired")
            return
        }
        val tokenOk = msg.token.isNotBlank() && SessionSecurity.constantTimeEquals(_token.value, msg.token)
        val pinOk = msg.pin.isNotBlank() && SessionSecurity.validatePin(_pin.value, msg.pin)
        if (!tokenOk && !pinOk) {
            sendError(clientId, "Invalid PIN or session token")
            return
        }

        val devId = msg.senderId.ifBlank { "rx-${clientId.take(6)}" }
        val (registered, updatedList) = assignmentManager.registerReceiver(
            ConnectedDevice(
                deviceId = devId,
                deviceName = msg.deviceName.ifBlank { "Receiver Phone" },
                isHost = false,
                assignedPosition = null,
                screenIndex = null,
                ipAddress = remoteIp,
                isAuthenticated = true,
                decoderSummary = msg.decoderSummary.ifBlank { "MediaCodec Ready" },
                lastHeartbeatMs = System.currentTimeMillis(),
                syncHealth = SyncHealth.CONNECTING
            )
        )

        if (registered.assignedPosition == null) {
            sendError(clientId, "All ${assignmentManager.getScreenCount()} cinema screen slots are full")
            return
        }

        clientToDeviceId[clientId] = devId
        deviceToClientId[devId] = clientId
        _devices.value = updatedList

        val ack = WireMessage(
            type = ProtocolTypes.REGISTER_ACK,
            sessionId = _sessionId.value,
            senderId = hostDeviceId,
            targetId = devId,
            token = _token.value,
            position = registered.assignedPosition.name,
            screenIndex = registered.screenIndex ?: -1,
            screenCount = assignmentManager.getScreenCount(),
            serverMonotonicNs = SystemClock.elapsedRealtimeNanos()
        )
        wsServer?.sendToClient(clientId, ProtocolCodec.encode(ack))

        currentMovie?.let { movie ->
            val movieMsg = WireMessage(
                type = ProtocolTypes.MOVIE_READY,
                sessionId = _sessionId.value,
                senderId = hostDeviceId,
                movieUrl = mediaServer.buildStreamUrl(_hostIp.value, _token.value),
                movieName = movie.fileName,
                movieDurationMs = movie.durationMs,
                videoWidth = movie.displayWidth,
                videoHeight = movie.displayHeight,
                videoRotation = movie.rotationDegrees
            )
            wsServer?.sendToClient(clientId, ProtocolCodec.encode(movieMsg))
        }

        // Initiate real LAN WebRTC peer connection for low-latency frame sync & audio mix
        scope.launch {
            delay(250)
            webRtcManager?.createOfferForPeer(devId, _sessionId.value)
        }
    }

    private fun handleHeartbeat(msg: WireMessage) {
        if (msg.senderId.isBlank()) return
        val health = when {
            msg.isBuffering -> SyncHealth.BUFFERING
            kotlin.math.abs(msg.driftMs) <= 35L -> SyncHealth.SYNCED
            kotlin.math.abs(msg.driftMs) <= 180L -> SyncHealth.MINOR_DRIFT
            else -> SyncHealth.RESYNCING
        }
        _devices.value = assignmentManager.updateDevice(msg.senderId) {
            it.copy(
                rttMs = msg.rttMs,
                clockOffsetMs = msg.clockOffsetMs,
                driftMs = msg.driftMs,
                isBuffering = msg.isBuffering,
                webRtcConnected = msg.webRtcConnected || it.webRtcConnected,
                decoderSummary = msg.decoderSummary.ifBlank { it.decoderSummary },
                syncHealth = health,
                lastHeartbeatMs = System.currentTimeMillis()
            )
        }
    }

    private fun handleDisconnect(clientId: String) {
        val devId = clientToDeviceId.remove(clientId) ?: return
        deviceToClientId.remove(devId)
        webRtcManager?.closePeer(devId)
        _devices.value = assignmentManager.updateDevice(devId) {
            it.copy(syncHealth = SyncHealth.DISCONNECTED, webRtcConnected = false)
        }
    }

    private fun broadcastAssignments() {
        val count = assignmentManager.getScreenCount()
        val snapshot = assignmentManager.snapshot().filter { !it.isHost }
        val sid = _sessionId.value
        scope.launch {
            snapshot.forEach { device ->
                val cid = deviceToClientId[device.deviceId] ?: return@forEach
                val pos = device.assignedPosition ?: return@forEach
                val msg = WireMessage(
                    type = ProtocolTypes.POSITION_ASSIGNED,
                    sessionId = sid,
                    senderId = hostDeviceId,
                    targetId = device.deviceId,
                    position = pos.name,
                    screenIndex = device.screenIndex ?: 0,
                    screenCount = count
                )
                runCatching { wsServer?.sendToClient(cid, ProtocolCodec.encode(msg)) }
            }
        }
    }

    private fun broadcastMovieReady(movie: VideoMetadata) {
        val msg = WireMessage(
            type = ProtocolTypes.MOVIE_READY,
            sessionId = _sessionId.value,
            senderId = hostDeviceId,
            movieUrl = mediaServer.buildStreamUrl(_hostIp.value, _token.value),
            movieName = movie.fileName,
            movieDurationMs = movie.durationMs,
            videoWidth = movie.displayWidth,
            videoHeight = movie.displayHeight,
            videoRotation = movie.rotationDegrees
        )
        broadcastDual(msg)
    }

    private fun broadcastDual(msg: WireMessage) {
        val encoded = ProtocolCodec.encode(msg)
        scope.launch {
            runCatching { wsServer?.broadcast(encoded) }
            runCatching { webRtcManager?.broadcastSyncData(msg) }
        }
    }

    private fun sendError(clientId: String, message: String) {
        val msg = WireMessage(
            type = ProtocolTypes.ERROR,
            sessionId = _sessionId.value,
            senderId = hostDeviceId,
            errorMessage = message
        )
        val encoded = ProtocolCodec.encode(msg)
        scope.launch {
            runCatching { wsServer?.sendToClient(clientId, encoded) }
        }
    }

    private fun startHealthMonitor() {
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(3000)
                val now = System.currentTimeMillis()
                assignmentManager.snapshot().filter { !it.isHost }.forEach { device ->
                    if (device.syncHealth != SyncHealth.DISCONNECTED && now - device.lastHeartbeatMs > 9000) {
                        _devices.value = assignmentManager.updateDevice(device.deviceId) {
                            it.copy(syncHealth = SyncHealth.DISCONNECTED)
                        }
                    }
                }
                _webRtcPeerCount.value = webRtcManager?.connectedPeerCount() ?: 0
            }
        }
    }
}
