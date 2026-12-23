package com.example.session

import android.content.Context
import android.os.SystemClock
import com.example.core.network.ProtocolCodec
import com.example.core.network.ProtocolTypes
import com.example.core.network.WireMessage
import com.example.core.synchronization.SyncClockEstimator
import com.example.core.synchronization.WebRtcSyncManager
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.PlaybackSyncCommand
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ReceiverMovieInfo(
    val url: String,
    val name: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int
)

/**
 * Manages Receiver pairing via QR JSON or manual IP/PIN, OkHttp WebSocket auth,
 * LAN WebRTC DataChannel peer sync, automatic reconnection, and clock offset pings.
 */
class ReceiverSessionManager(
    private val context: Context
) {
    val deviceId: String = "rx-${UUID.randomUUID().toString().take(8)}"
    val clockEstimator = SyncClockEstimator()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .pingInterval(5, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var webRtcManager: WebRtcSyncManager? = null
    private var syncLoopJob: Job? = null
    private var reconnectJob: Job? = null

    private var lastHostIp: String = ""
    private var lastWsPort: Int = 8766
    private var lastPin: String = ""
    private var lastToken: String = ""
    private var lastDeviceName: String = "Receiver Phone"
    private var autoReconnectEnabled: Boolean = true
    private var manualDisconnect: Boolean = false
    private var hostDeviceId: String = ""

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Not connected")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    private val _assignedPosition = MutableStateFlow<ScreenPosition?>(null)
    val assignedPosition: StateFlow<ScreenPosition?> = _assignedPosition.asStateFlow()

    private val _assignedIndex = MutableStateFlow<Int?>(null)
    val assignedIndex: StateFlow<Int?> = _assignedIndex.asStateFlow()

    private val _screenCount = MutableStateFlow(2)
    val screenCount: StateFlow<Int> = _screenCount.asStateFlow()

    private val _movieInfo = MutableStateFlow<ReceiverMovieInfo?>(null)
    val movieInfo: StateFlow<ReceiverMovieInfo?> = _movieInfo.asStateFlow()

    private val _syncHealth = MutableStateFlow(SyncHealth.DISCONNECTED)
    val syncHealth: StateFlow<SyncHealth> = _syncHealth.asStateFlow()

    private val _webRtcConnected = MutableStateFlow(false)
    val webRtcConnected: StateFlow<Boolean> = _webRtcConnected.asStateFlow()

    private val _audioMode = MutableStateFlow(AudioRoutingMode.HOST_ONLY)
    val audioMode: StateFlow<AudioRoutingMode> = _audioMode.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _playbackCommands = MutableSharedFlow<PlaybackSyncCommand>(extraBufferCapacity = 32)
    val playbackCommands: SharedFlow<PlaybackSyncCommand> = _playbackCommands.asSharedFlow()

    private var lastReportedDriftMs: Long = 0L
    private var lastReportedBuffering: Boolean = false

    fun connectWithQr(rawJson: String, deviceName: String, autoReconnect: Boolean): Boolean {
        val qr = ProtocolCodec.decodeQr(rawJson)
        if (qr == null) {
            _errorMessage.value = "Invalid cinema QR code format"
            return false
        }
        connect(
            hostIp = qr.ip,
            wsPort = qr.ws,
            pin = qr.pin,
            token = qr.tok,
            deviceName = deviceName,
            autoReconnect = autoReconnect
        )
        return true
    }

    fun connect(
        hostIp: String,
        wsPort: Int,
        pin: String,
        token: String,
        deviceName: String,
        autoReconnect: Boolean
    ) {
        manualDisconnect = false
        lastHostIp = hostIp.trim()
        lastWsPort = wsPort
        lastPin = pin.trim()
        lastToken = token.trim()
        lastDeviceName = deviceName.ifBlank { "Receiver Phone" }
        autoReconnectEnabled = autoReconnect
        _errorMessage.value = null
        _connectionStatus.value = "Connecting to $lastHostIp:$lastWsPort..."
        _syncHealth.value = SyncHealth.CONNECTING

        openWebSocket()
    }

    private fun openWebSocket() {
        webSocket?.close(1000, "Reconnecting")
        syncLoopJob?.cancel()
        clockEstimator.reset()

        val wsUrl = "ws://$lastHostIp:$lastWsPort/ws"
        val request = Request.Builder().url(wsUrl).build()

        webRtcManager?.release()
        webRtcManager = WebRtcSyncManager(
            context = context,
            localDeviceId = deviceId,
            sendSignal = { _, msg ->
                webSocket?.send(ProtocolCodec.encode(msg))
            },
            onDataMessage = { _, json ->
                ProtocolCodec.decode(json)?.let { handleMessage(it) }
            },
            onPeerStateChanged = { _, connected ->
                _webRtcConnected.value = connected
            }
        ).also { it.initialize() }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _isConnected.value = true
                _connectionStatus.value = "Authenticating with Host..."
                val reg = WireMessage(
                    type = ProtocolTypes.REGISTER,
                    senderId = deviceId,
                    deviceName = lastDeviceName,
                    pin = lastPin,
                    token = lastToken,
                    decoderSummary = "Hardware MediaCodec"
                )
                webSocket.send(ProtocolCodec.encode(reg))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                ProtocolCodec.decode(text)?.let { handleMessage(it) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _isConnected.value = false
                _webRtcConnected.value = false
                _syncHealth.value = SyncHealth.DISCONNECTED
                if (!manualDisconnect) {
                    _connectionStatus.value = "Connection lost: ${t.localizedMessage ?: "Network interrupted"}"
                    if (autoReconnectEnabled) scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _isConnected.value = false
                _webRtcConnected.value = false
                _syncHealth.value = SyncHealth.DISCONNECTED
                if (!manualDisconnect && autoReconnectEnabled) {
                    _connectionStatus.value = "Disconnected. Reconnecting..."
                    scheduleReconnect()
                }
            }
        })
    }

    private fun handleMessage(msg: WireMessage) {
        when (msg.type) {
            ProtocolTypes.REGISTER_ACK -> {
                hostDeviceId = msg.senderId
                if (msg.token.isNotBlank()) lastToken = msg.token
                _screenCount.value = msg.screenCount.coerceIn(2, 4)
                val pos = runCatching { ScreenPosition.valueOf(msg.position) }.getOrNull()
                _assignedPosition.value = pos
                _assignedIndex.value = if (msg.screenIndex >= 0) msg.screenIndex else null
                _connectionStatus.value = "Paired as ${pos?.label ?: "Screen"} (${msg.screenIndex + 1}/${msg.screenCount})"
                _syncHealth.value = SyncHealth.SYNCED
                startClockAndHeartbeatLoop()
            }
            ProtocolTypes.POSITION_ASSIGNED -> {
                _screenCount.value = msg.screenCount.coerceIn(2, 4)
                val pos = runCatching { ScreenPosition.valueOf(msg.position) }.getOrNull()
                _assignedPosition.value = pos
                _assignedIndex.value = if (msg.screenIndex >= 0) msg.screenIndex else null
                _connectionStatus.value = "Reassigned to ${pos?.label ?: "Screen"} (${msg.screenIndex + 1}/${msg.screenCount})"
            }
            ProtocolTypes.MOVIE_READY -> {
                _movieInfo.value = ReceiverMovieInfo(
                    url = msg.movieUrl,
                    name = msg.movieName,
                    durationMs = msg.movieDurationMs,
                    width = msg.videoWidth,
                    height = msg.videoHeight,
                    rotationDegrees = msg.videoRotation
                )
            }
            ProtocolTypes.CLOCK_PONG -> {
                val nowNs = SystemClock.elapsedRealtimeNanos()
                if (msg.clientMonotonicNs > 0L) {
                    clockEstimator.recordSample(msg.clientMonotonicNs, msg.serverMonotonicNs, nowNs)
                }
            }
            ProtocolTypes.PLAYBACK_CMD -> {
                _playbackCommands.tryEmit(
                    PlaybackSyncCommand(
                        action = msg.action,
                        positionMs = msg.positionMs,
                        playbackSpeed = msg.playbackSpeed,
                        serverMonotonicNs = msg.serverMonotonicNs,
                        targetMonotonicNs = msg.targetMonotonicNs,
                        sequence = msg.sequence
                    )
                )
            }
            ProtocolTypes.AUDIO_MODE -> {
                _audioMode.value = runCatching { AudioRoutingMode.valueOf(msg.audioMode) }
                    .getOrDefault(AudioRoutingMode.HOST_ONLY)
            }
            ProtocolTypes.WEBRTC_OFFER -> webRtcManager?.handleOffer(msg)
            ProtocolTypes.WEBRTC_ICE -> webRtcManager?.handleIceCandidate(msg)
            ProtocolTypes.SESSION_END -> {
                manualDisconnect = true
                _connectionStatus.value = "Host ended the cinema session"
                disconnect()
            }
            ProtocolTypes.ERROR -> {
                _errorMessage.value = msg.errorMessage.ifBlank { "Authentication rejected by Host" }
                manualDisconnect = true
                disconnect()
            }
        }
    }

    fun reportPlaybackMetrics(driftMs: Long, isBuffering: Boolean, health: SyncHealth) {
        lastReportedDriftMs = driftMs
        lastReportedBuffering = isBuffering
        _syncHealth.value = health
    }

    private fun startClockAndHeartbeatLoop() {
        syncLoopJob?.cancel()
        syncLoopJob = scope.launch {
            while (isActive && _isConnected.value) {
                val ping = WireMessage(
                    type = ProtocolTypes.CLOCK_PING,
                    senderId = deviceId,
                    clientMonotonicNs = SystemClock.elapsedRealtimeNanos()
                )
                val encodedPing = ProtocolCodec.encode(ping)
                webSocket?.send(encodedPing)

                val hb = WireMessage(
                    type = ProtocolTypes.HEARTBEAT,
                    senderId = deviceId,
                    rttMs = clockEstimator.latestRttMs,
                    clockOffsetMs = clockEstimator.estimatedOffsetMs,
                    driftMs = lastReportedDriftMs,
                    isBuffering = lastReportedBuffering,
                    webRtcConnected = _webRtcConnected.value,
                    decoderSummary = "Hardware MediaCodec"
                )
                val encodedHb = ProtocolCodec.encode(hb)
                webSocket?.send(encodedHb)
                webRtcManager?.broadcastSyncData(hb)
                delay(1500)
            }
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            var attempt = 1
            while (isActive && !manualDisconnect && !_isConnected.value && attempt <= 6) {
                delay((attempt * 1500L).coerceAtMost(8000L))
                if (manualDisconnect || _isConnected.value) break
                _connectionStatus.value = "Reconnect attempt $attempt..."
                openWebSocket()
                attempt++
            }
        }
    }

    fun disconnect() {
        manualDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        syncLoopJob?.cancel()
        syncLoopJob = null
        webRtcManager?.release()
        webRtcManager = null
        webSocket?.close(1000, "Client disconnected")
        webSocket = null
        _isConnected.value = false
        _webRtcConnected.value = false
        _syncHealth.value = SyncHealth.DISCONNECTED
    }
}
