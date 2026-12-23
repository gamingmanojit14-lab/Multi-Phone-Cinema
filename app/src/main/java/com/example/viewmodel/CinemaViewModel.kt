package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CinemaApplication
import com.example.core.network.LocalNetworkHelper
import com.example.domain.models.AppPreferences
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.CompatibilityReport
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.domain.models.VideoMetadata
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CinemaUiState(
    val isHostMode: Boolean = true,
    val screenCount: Int = 2,
    val hostPosition: ScreenPosition = ScreenPosition.TOP,
    val selectedMovie: VideoMetadata? = null,
    val compatibilityReport: CompatibilityReport? = null,
    val isInspectingMovie: Boolean = false,
    val playerTestPatternOnly: Boolean = false,
    val localVolume: Float = 1.0f,
    val screenBrightness: Float = 0.9f,
    val playbackSpeed: Float = 1.0f,
    val calibrationDraft: CalibrationSettings = CalibrationSettings(),
    val calibrationFlashActive: Boolean = false,
    val statusBanner: String? = null,
    val localIpAddress: String = LocalNetworkHelper.getLocalIpAddress()
)

class CinemaViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CinemaApplication
    private val recentRepo = app.recentMoviesRepository
    private val calibrationRepo = app.calibrationRepository
    private val prefsRepo = app.preferencesRepository
    private val inspector = app.metadataInspector

    val hostManager = app.hostSessionManager
    val receiverManager = app.receiverSessionManager
    val cinemaPlayer = app.cinemaPlayer
    val playbackCoordinator = app.playbackCoordinator

    val recentMovies: StateFlow<List<VideoMetadata>> = recentRepo.recentMovies
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedCalibration: StateFlow<CalibrationSettings> = calibrationRepo.calibration
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CalibrationSettings())

    val preferences: StateFlow<AppPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    val hostDevices: StateFlow<List<ConnectedDevice>> = hostManager.devices
    val hostSessionActive: StateFlow<Boolean> = hostManager.sessionActive
    val hostQrJson: StateFlow<String> = hostManager.qrJson
    val hostPin: StateFlow<String> = hostManager.pin
    val hostIp: StateFlow<String> = hostManager.hostIp
    val hostHttpPort: StateFlow<Int> = hostManager.httpPort
    val hostWsPort: StateFlow<Int> = hostManager.wsPort
    val hostWebRtcPeers: StateFlow<Int> = hostManager.webRtcPeerCount

    val receiverConnected: StateFlow<Boolean> = receiverManager.isConnected
    val receiverStatus: StateFlow<String> = receiverManager.connectionStatus
    val receiverPosition: StateFlow<ScreenPosition?> = receiverManager.assignedPosition
    val receiverIndex: StateFlow<Int?> = receiverManager.assignedIndex
    val receiverScreenCount: StateFlow<Int> = receiverManager.screenCount
    val receiverMovieInfo = receiverManager.movieInfo
    val receiverSyncHealth: StateFlow<SyncHealth> = receiverManager.syncHealth
    val receiverWebRtcConnected: StateFlow<Boolean> = receiverManager.webRtcConnected
    val receiverError: StateFlow<String?> = receiverManager.errorMessage
    val receiverAudioMode: StateFlow<AudioRoutingMode> = receiverManager.audioMode

    val playerSnapshot = cinemaPlayer.snapshot

    private val _uiState = MutableStateFlow(CinemaUiState())
    val uiState: StateFlow<CinemaUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val loaded = calibrationRepo.loadOnce()
            _uiState.value = _uiState.value.copy(calibrationDraft = loaded)
        }
        viewModelScope.launch {
            preferences.collect { pref ->
                if (!hostManager.sessionActive.value) {
                    val count = pref.defaultScreenCount
                    val validPos = if (_uiState.value.hostPosition in ScreenPosition.positionsForCount(count)) {
                        _uiState.value.hostPosition
                    } else {
                        ScreenPosition.TOP
                    }
                    _uiState.value = _uiState.value.copy(
                        screenCount = count,
                        hostPosition = validPos
                    )
                }
            }
        }
    }

    fun selectLocalMovie(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isInspectingMovie = true, statusBanner = null)
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val metadata = inspector.inspectUri(uri)
            val report = inspector.evaluateCompatibility(metadata, _uiState.value.screenCount)
            recentRepo.recordMovie(metadata)
            _uiState.value = _uiState.value.copy(
                selectedMovie = metadata,
                compatibilityReport = report,
                isInspectingMovie = false
            )
            if (hostManager.sessionActive.value) {
                hostManager.updateMovie(metadata)
            }
        }
    }

    fun loadRecentMovie(movie: VideoMetadata) {
        viewModelScope.launch {
            val report = inspector.evaluateCompatibility(movie, _uiState.value.screenCount)
            _uiState.value = _uiState.value.copy(
                selectedMovie = movie,
                compatibilityReport = report,
                isHostMode = true
            )
            if (hostManager.sessionActive.value) {
                hostManager.updateMovie(movie)
            }
        }
    }

    fun removeRecentMovie(uriString: String) {
        viewModelScope.launch { recentRepo.removeMovie(uriString) }
    }

    fun clearRecentMovies() {
        viewModelScope.launch { recentRepo.clearHistory() }
    }

    fun refreshCompatibility() {
        val movie = _uiState.value.selectedMovie ?: return
        val report = inspector.evaluateCompatibility(movie, _uiState.value.screenCount)
        _uiState.value = _uiState.value.copy(compatibilityReport = report)
    }

    fun setScreenCount(count: Int) {
        val safeCount = count.coerceIn(2, 4)
        val allowed = ScreenPosition.positionsForCount(safeCount)
        val newPos = if (_uiState.value.hostPosition in allowed) _uiState.value.hostPosition else allowed.first()
        _uiState.value = _uiState.value.copy(
            screenCount = safeCount,
            hostPosition = newPos,
            compatibilityReport = _uiState.value.selectedMovie?.let {
                inspector.evaluateCompatibility(it, safeCount)
            }
        )
        hostManager.updateLayout(safeCount, newPos)
    }

    fun setHostPosition(position: ScreenPosition) {
        val allowed = ScreenPosition.positionsForCount(_uiState.value.screenCount)
        if (position !in allowed) return
        _uiState.value = _uiState.value.copy(hostPosition = position)
        hostManager.moveHostPosition(position)
    }

    fun reassignDevice(deviceId: String, position: ScreenPosition) {
        hostManager.reassignDevicePosition(deviceId, position)
        val hostDev = hostManager.devices.value.firstOrNull { it.isHost }
        if (hostDev?.assignedPosition != null) {
            _uiState.value = _uiState.value.copy(hostPosition = hostDev.assignedPosition)
        }
    }

    fun startHostRoom() {
        val state = _uiState.value
        val prefs = preferences.value
        hostManager.startSession(
            hostName = prefs.deviceName,
            screenCount = state.screenCount,
            hostPosition = state.hostPosition,
            movie = state.selectedMovie,
            audioMode = prefs.audioRoutingMode
        )
        _uiState.value = _uiState.value.copy(
            isHostMode = true,
            localIpAddress = hostManager.hostIp.value,
            statusBanner = "Cinema room active on ${hostManager.hostIp.value}"
        )
    }

    fun endHostRoom() {
        playbackCoordinator.stopMonitoring()
        cinemaPlayer.pause()
        hostManager.stopSession()
        _uiState.value = _uiState.value.copy(statusBanner = "Session ended")
    }

    fun prepareHostPlayer(testPatternFallback: Boolean = false): Boolean {
        val movie = _uiState.value.selectedMovie
        _uiState.value = _uiState.value.copy(
            isHostMode = true,
            playerTestPatternOnly = testPatternFallback || movie == null
        )
        if (movie != null && !testPatternFallback) {
            cinemaPlayer.loadMedia(movie.uriString, autoPlay = false)
            playbackCoordinator.startForRole(
                isHost = true,
                routingMode = preferences.value.audioRoutingMode,
                volume = _uiState.value.localVolume
            )
            if (hostManager.sessionActive.value) {
                hostManager.broadcastPlaybackCommand("START", 0L, _uiState.value.playbackSpeed)
            }
            return true
        }
        return false
    }

    fun connectReceiverWithQr(rawQr: String): Boolean {
        _uiState.value = _uiState.value.copy(isHostMode = false)
        return receiverManager.connectWithQr(
            rawJson = rawQr,
            deviceName = preferences.value.deviceName,
            autoReconnect = preferences.value.autoReconnect
        )
    }

    fun connectReceiverManual(ip: String, wsPort: Int, pin: String) {
        _uiState.value = _uiState.value.copy(isHostMode = false)
        receiverManager.connect(
            hostIp = ip,
            wsPort = wsPort,
            pin = pin,
            token = "",
            deviceName = preferences.value.deviceName,
            autoReconnect = preferences.value.autoReconnect
        )
    }

    fun disconnectReceiver() {
        playbackCoordinator.stopMonitoring()
        cinemaPlayer.pause()
        receiverManager.disconnect()
    }

    fun prepareReceiverPlayer() {
        val movie = receiverManager.movieInfo.value
        _uiState.value = _uiState.value.copy(
            isHostMode = false,
            playerTestPatternOnly = movie == null
        )
        if (movie != null) {
            cinemaPlayer.loadMedia(movie.url, autoPlay = false)
            playbackCoordinator.startForRole(
                isHost = false,
                routingMode = receiverManager.audioMode.value,
                volume = _uiState.value.localVolume
            )
        }
    }

    fun togglePlayPause() {
        val isPlaying = cinemaPlayer.isPlaying()
        if (_uiState.value.isHostMode) {
            if (isPlaying) playbackCoordinator.hostPause() else playbackCoordinator.hostPlay()
        } else {
            if (isPlaying) cinemaPlayer.pause() else cinemaPlayer.play()
        }
    }

    fun seekTo(positionMs: Long) {
        if (_uiState.value.isHostMode) {
            playbackCoordinator.hostSeek(positionMs)
        } else {
            cinemaPlayer.seekTo(positionMs)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.value = _uiState.value.copy(playbackSpeed = speed)
        if (_uiState.value.isHostMode) {
            playbackCoordinator.hostSetSpeed(speed)
        } else {
            cinemaPlayer.setPlaybackSpeed(speed)
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _uiState.value = _uiState.value.copy(localVolume = clamped)
        playbackCoordinator.updateAudio(preferences.value.audioRoutingMode, clamped)
    }

    fun setBrightness(brightness: Float) {
        _uiState.value = _uiState.value.copy(screenBrightness = brightness.coerceIn(0.1f, 1f))
    }

    fun updateCalibrationDraft(transform: (CalibrationSettings) -> CalibrationSettings) {
        _uiState.value = _uiState.value.copy(calibrationDraft = transform(_uiState.value.calibrationDraft))
    }

    fun setAspectRatioModeQuick(mode: AspectRatioMode) {
        val updated = _uiState.value.calibrationDraft.copy(aspectRatioMode = mode)
        _uiState.value = _uiState.value.copy(calibrationDraft = updated)
        viewModelScope.launch { calibrationRepo.save(updated) }
    }

    fun saveCalibration() {
        viewModelScope.launch {
            calibrationRepo.save(_uiState.value.calibrationDraft)
            _uiState.value = _uiState.value.copy(statusBanner = "Calibration saved to device")
        }
    }

    fun resetCalibration() {
        val defaults = CalibrationSettings()
        _uiState.value = _uiState.value.copy(calibrationDraft = defaults)
        viewModelScope.launch {
            calibrationRepo.resetDefaults()
            _uiState.value = _uiState.value.copy(statusBanner = "Calibration reset to defaults")
        }
    }

    fun triggerPositionTestFlash() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(calibrationFlashActive = true)
            delay(650)
            _uiState.value = _uiState.value.copy(calibrationFlashActive = false)
        }
    }

    fun setDeviceName(name: String) {
        viewModelScope.launch { prefsRepo.setDeviceName(name) }
    }

    fun setDefaultScreenCount(count: Int) {
        viewModelScope.launch { prefsRepo.setDefaultScreenCount(count) }
    }

    fun setAudioRoutingMode(mode: AudioRoutingMode) {
        viewModelScope.launch {
            prefsRepo.setAudioRoutingMode(mode)
            playbackCoordinator.updateAudio(mode, _uiState.value.localVolume)
        }
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setKeepScreenAwake(enabled) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoReconnect(enabled) }
    }

    fun clearBanner() {
        _uiState.value = _uiState.value.copy(statusBanner = null)
    }

    fun clearStagedCache() {
        hostManager.mediaServer.clearStagedFile()
        _uiState.value = _uiState.value.copy(statusBanner = "Temporary staging cache cleared")
    }

    fun refreshLocalIp() {
        _uiState.value = _uiState.value.copy(localIpAddress = LocalNetworkHelper.getLocalIpAddress())
    }

    override fun onCleared() {
        super.onCleared()
        playbackCoordinator.stopMonitoring()
    }
}
