package com.example.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerSnapshot(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val errorMessage: String? = null
)

/**
 * Thread-safe hardware-decoding AndroidX Media3 ExoPlayer wrapper feeding decoded video frames
 * directly into OpenGLRenderer's SurfaceTexture Surface with tuned cinema buffering.
 *
 * All ExoPlayer calls are strictly marshaled onto the Main thread to prevent
 * IllegalStateException when OpenGLRenderer invokes surface callbacks from GLThread.
 */
@OptIn(UnstableApi::class)
class CinemaPlayer(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var exoPlayer: ExoPlayer? = null

    @Volatile
    private var currentSurface: Surface? = null

    @Volatile
    private var currentSource: String? = null

    private val _snapshot = MutableStateFlow(PlayerSnapshot())
    val snapshot: StateFlow<PlayerSnapshot> = _snapshot.asStateFlow()

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun ensurePlayer(): ExoPlayer {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "ensurePlayer() must be invoked on the main thread"
        }
        return exoPlayer ?: run {
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 4_000,
                    /* maxBufferMs = */ 18_000,
                    /* bufferForPlaybackMs = */ 1_200,
                    /* bufferForPlaybackAfterRebufferMs = */ 2_500
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()

            ExoPlayer.Builder(context.applicationContext)
                .setLoadControl(loadControl)
                .build()
                .apply {
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build()
                    setAudioAttributes(audioAttrs, false)
                    repeatMode = Player.REPEAT_MODE_OFF
                    addListener(playerListener)
                    currentSurface?.takeIf { it.isValid }?.let { setVideoSurface(it) }
                }
                .also { exoPlayer = it }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            _snapshot.value = _snapshot.value.copy(
                isReady = playbackState == Player.STATE_READY,
                isBuffering = playbackState == Player.STATE_BUFFERING,
                durationMs = player.duration.coerceAtLeast(0L),
                currentPositionMs = player.currentPosition.coerceAtLeast(0L),
                errorMessage = if (playbackState == Player.STATE_READY) null else _snapshot.value.errorMessage
            )
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer ?: return
            _snapshot.value = _snapshot.value.copy(
                isPlaying = isPlaying,
                currentPositionMs = player.currentPosition.coerceAtLeast(0L)
            )
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _snapshot.value = _snapshot.value.copy(
                videoWidth = videoSize.width,
                videoHeight = videoSize.height
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            _snapshot.value = _snapshot.value.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = error.localizedMessage ?: "Video playback error (${error.errorCodeName})"
            )
        }
    }

    fun attachSurface(surface: Surface) {
        currentSurface = surface
        runOnMain {
            if (surface.isValid && currentSurface === surface) {
                runCatching { exoPlayer?.setVideoSurface(surface) }
                    .onFailure { err ->
                        _snapshot.value = _snapshot.value.copy(
                            errorMessage = "Video surface error: ${err.localizedMessage ?: "Unable to attach display"}"
                        )
                    }
            }
        }
    }

    fun detachSurface(expectedSurface: Surface? = null) {
        runOnMain {
            if (expectedSurface == null || currentSurface === expectedSurface) {
                currentSurface = null
                runCatching { exoPlayer?.clearVideoSurface() }
            }
        }
    }

    fun loadMedia(uriString: String, autoPlay: Boolean = false) {
        runOnMain {
            try {
                if (uriString.isBlank()) {
                    _snapshot.value = _snapshot.value.copy(
                        isBuffering = false,
                        errorMessage = "No valid video URI provided."
                    )
                    return@runOnMain
                }
                val player = ensurePlayer()
                if (currentSource == uriString && player.playbackState != Player.STATE_IDLE) {
                    if (autoPlay) player.play()
                    return@runOnMain
                }
                currentSource = uriString
                _snapshot.value = _snapshot.value.copy(errorMessage = null, isBuffering = true)
                val item = MediaItem.fromUri(Uri.parse(uriString))
                currentSurface?.takeIf { it.isValid }?.let { player.setVideoSurface(it) }
                player.setMediaItem(item)
                player.prepare()
                player.playWhenReady = autoPlay
            } catch (e: Throwable) {
                _snapshot.value = _snapshot.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Unable to open video: ${e.localizedMessage ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    fun play() {
        runOnMain { runCatching { exoPlayer?.play() } }
    }

    fun pause() {
        runOnMain { runCatching { exoPlayer?.pause() } }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        runOnMain {
            runCatching { exoPlayer?.seekTo(clamped) }
            _snapshot.value = _snapshot.value.copy(currentPositionMs = clamped)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safe = speed.coerceIn(0.5f, 2.0f)
        runOnMain { runCatching { exoPlayer?.playbackParameters = PlaybackParameters(safe) } }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        runOnMain { runCatching { exoPlayer?.volume = safe } }
    }

    fun currentPositionMs(): Long = _snapshot.value.currentPositionMs
    fun durationMs(): Long = _snapshot.value.durationMs
    fun isPlaying(): Boolean = _snapshot.value.isPlaying
    fun isBuffering(): Boolean = _snapshot.value.isBuffering

    fun pollPosition() {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            _snapshot.value = _snapshot.value.copy(
                currentPositionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING
            )
        }
    }

    fun release() {
        runOnMain {
            runCatching {
                exoPlayer?.removeListener(playerListener)
                exoPlayer?.release()
            }
            exoPlayer = null
            currentSurface = null
            currentSource = null
            _snapshot.value = PlayerSnapshot()
        }
    }
}
