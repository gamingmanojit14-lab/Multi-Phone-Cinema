package com.example.domain.models

enum class ScreenPosition(val label: String, val shortLabel: String) {
    TOP("TOP", "TOP"),
    MIDDLE("MIDDLE", "MID"),
    UPPER_MIDDLE("UPPER-MIDDLE", "U-MID"),
    LOWER_MIDDLE("LOWER-MIDDLE", "L-MID"),
    BOTTOM("BOTTOM", "BOT");

    companion object {
        fun positionsForCount(screenCount: Int): List<ScreenPosition> = when (screenCount) {
            2 -> listOf(TOP, BOTTOM)
            3 -> listOf(TOP, MIDDLE, BOTTOM)
            4 -> listOf(TOP, UPPER_MIDDLE, LOWER_MIDDLE, BOTTOM)
            else -> throw IllegalArgumentException("Supported screen counts are 2, 3, or 4 (got $screenCount)")
        }

        fun indexOf(position: ScreenPosition, screenCount: Int): Int {
            val list = positionsForCount(screenCount)
            return list.indexOf(position).also {
                if (it < 0) throw IllegalArgumentException("$position is not valid for $screenCount-phone layout")
            }
        }

        fun fromIndex(index: Int, screenCount: Int): ScreenPosition {
            val list = positionsForCount(screenCount)
            require(index in list.indices) { "Index $index out of range for $screenCount phones" }
            return list[index]
        }
    }
}

enum class AspectRatioMode(val label: String, val description: String) {
    FIT("FIT", "Preserve full movie aspect ratio with black bars if needed"),
    FILL("FILL", "Fill stacked virtual screen without distortion"),
    STRETCH("STRETCH", "Stretch frame to fill entire stacked display"),
    CUSTOM("CUSTOM", "Manual zoom, crop boundary, and bezel alignment")
}

enum class AudioRoutingMode(val label: String, val description: String) {
    HOST_ONLY("Host Speaker", "Default: audio plays only from Host phone"),
    WEBRTC_MIX("WebRTC Audio Mix", "Stream mixed PCM audio channel to peers over LAN"),
    ALL_MUTED("Silent Preview", "Mute audio on every device")
}

enum class SyncHealth(val label: String) {
    SYNCED("Synced"),
    MINOR_DRIFT("Adjusting"),
    RESYNCING("Resyncing"),
    BUFFERING("Buffering"),
    CONNECTING("Connecting"),
    DISCONNECTED("Offline")
}

enum class CompatibilityLevel {
    OPTIMAL,
    WARNING,
    UNSUPPORTED
}

data class CropRegion(
    val screenIndex: Int,
    val screenCount: Int,
    val startU: Float,
    val endU: Float,
    val startV: Float,
    val endV: Float,
    val position: ScreenPosition
)

data class CalibrationSettings(
    val id: Int = 1,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val verticalZoom: Float = 1.0f,
    val horizontalZoom: Float = 1.0f,
    val bezelCompensationPercent: Float = 0.0f,
    val cropBoundaryOffset: Float = 0.0f,
    val verticalAlignment: Float = 0.0f,
    val horizontalAlignment: Float = 0.0f,
    val blackBarOpacity: Float = 1.0f,
    val testPatternEnabled: Boolean = false,
    val phoneAspectRatio: Float = 9f / 19.5f
)

data class VideoMetadata(
    val uriString: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val bitrateBps: Long,
    val rotationDegrees: Int,
    val videoCodec: String,
    val audioCodec: String,
    val hasAudio: Boolean,
    val supportsSeekableFd: Boolean = true
) {
    val displayWidth: Int get() = if (rotationDegrees % 180 != 0) height else width
    val displayHeight: Int get() = if (rotationDegrees % 180 != 0) width else height
    val aspectRatio: Float
        get() = if (displayHeight > 0) displayWidth.toFloat() / displayHeight.toFloat() else 16f / 9f
}

data class CompatibilityCheckItem(
    val name: String,
    val value: String,
    val level: CompatibilityLevel,
    val detail: String
)

data class CompatibilityReport(
    val overallLevel: CompatibilityLevel,
    val summary: String,
    val recommendedAction: String,
    val hardwareDecoderName: String?,
    val availableMemoryMb: Long,
    val estimatedBitrateMbps: Float,
    val items: List<CompatibilityCheckItem>
)

data class ConnectedDevice(
    val deviceId: String,
    val deviceName: String,
    val isHost: Boolean,
    val assignedPosition: ScreenPosition?,
    val screenIndex: Int?,
    val ipAddress: String,
    val isAuthenticated: Boolean,
    val isBuffering: Boolean = false,
    val rttMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val driftMs: Long = 0L,
    val syncHealth: SyncHealth = SyncHealth.CONNECTING,
    val webRtcConnected: Boolean = false,
    val decoderSummary: String = "Checking...",
    val lastHeartbeatMs: Long = 0L
)

data class PairingPayload(
    val sessionId: String,
    val hostIp: String,
    val httpPort: Int,
    val wsPort: Int,
    val pin: String,
    val token: String,
    val screenCount: Int,
    val expiresAtEpochMs: Long
)

data class SessionState(
    val sessionId: String = "",
    val isSessionActive: Boolean = false,
    val isHost: Boolean = false,
    val screenCount: Int = 2,
    val hostPosition: ScreenPosition = ScreenPosition.TOP,
    val hostIp: String = "0.0.0.0",
    val httpPort: Int = 8765,
    val wsPort: Int = 8766,
    val pin: String = "",
    val token: String = "",
    val expiresAtEpochMs: Long = 0L,
    val selectedMovie: VideoMetadata? = null,
    val compatibilityReport: CompatibilityReport? = null,
    val devices: List<ConnectedDevice> = emptyList(),
    val assignedPosition: ScreenPosition? = null,
    val assignedIndex: Int? = null,
    val movieStreamUrl: String? = null,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val playbackDurationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isBuffering: Boolean = false,
    val audioRoutingMode: AudioRoutingMode = AudioRoutingMode.HOST_ONLY,
    val localVolume: Float = 1.0f,
    val brightness: Float = 0.9f,
    val connectionMessage: String = "Ready",
    val errorMessage: String? = null,
    val webRtcPeersConnected: Int = 0
)

data class AppPreferences(
    val deviceName: String = "Cinema Phone",
    val defaultScreenCount: Int = 2,
    val audioRoutingMode: AudioRoutingMode = AudioRoutingMode.HOST_ONLY,
    val keepScreenAwake: Boolean = true,
    val autoReconnect: Boolean = true
)

data class PlaybackSyncCommand(
    val action: String, // PLAY, PAUSE, RESUME, SEEK, SPEED, PREPARE, START
    val positionMs: Long,
    val playbackSpeed: Float,
    val serverMonotonicNs: Long,
    val targetMonotonicNs: Long,
    val sequence: Long
)
