package com.example.playback

import android.content.Context
import android.os.SystemClock
import com.example.core.synchronization.DriftAction
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.PlaybackSyncCommand
import com.example.session.HostSessionManager
import com.example.session.ReceiverSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates Media3 CinemaPlayer, AudioController, Host authoritative command broadcasts,
 * and Receiver monotonic clock drift correction.
 */
class PlaybackCoordinator(
    context: Context,
    val player: CinemaPlayer,
    val audioController: AudioController,
    private val hostManager: HostSessionManager,
    private val receiverManager: ReceiverSessionManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var receiverCmdJob: Job? = null
    private var syncMonitorJob: Job? = null
    private var pollJob: Job? = null

    private var lastCommand: PlaybackSyncCommand? = null
    private var lastSequenceApplied: Long = -1L
    private var isHostRole: Boolean = true
    private var currentRoutingMode: AudioRoutingMode = AudioRoutingMode.HOST_ONLY
    private var userVolume: Float = 1.0f

    fun startForRole(isHost: Boolean, routingMode: AudioRoutingMode, volume: Float) {
        stopMonitoring()
        isHostRole = isHost
        currentRoutingMode = routingMode
        userVolume = volume

        applyEffectiveVolume()

        pollJob = scope.launch {
            while (isActive) {
                player.pollPosition()
                delay(250)
            }
        }

        if (!isHost) {
            receiverCmdJob = scope.launch {
                receiverManager.playbackCommands.collect { cmd ->
                    applyReceiverCommand(cmd)
                }
            }
            syncMonitorJob = scope.launch {
                while (isActive) {
                    delay(500)
                    evaluateReceiverDrift()
                }
            }
        }
    }

    fun updateAudio(routingMode: AudioRoutingMode, volume: Float) {
        currentRoutingMode = routingMode
        userVolume = volume
        applyEffectiveVolume()
        if (isHostRole) {
            hostManager.setAudioRoutingMode(routingMode)
        }
    }

    private fun applyEffectiveVolume() {
        val vol = audioController.computeEffectiveVolume(isHostRole, userVolume, currentRoutingMode)
        player.setVolume(vol)
    }

    fun hostPlay() {
        player.play()
        val pos = player.currentPositionMs()
        hostManager.broadcastPlaybackCommand("PLAY", pos, lastCommand?.playbackSpeed ?: 1.0f)
    }

    fun hostPause() {
        player.pause()
        val pos = player.currentPositionMs()
        hostManager.broadcastPlaybackCommand("PAUSE", pos, lastCommand?.playbackSpeed ?: 1.0f)
    }

    fun hostSeek(positionMs: Long) {
        player.seekTo(positionMs)
        hostManager.broadcastPlaybackCommand("SEEK", positionMs, lastCommand?.playbackSpeed ?: 1.0f)
    }

    fun hostSetSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        val action = if (player.isPlaying()) "PLAY" else "PAUSE"
        hostManager.broadcastPlaybackCommand(action, player.currentPositionMs(), speed)
    }

    private suspend fun applyReceiverCommand(cmd: PlaybackSyncCommand) {
        if (cmd.sequence <= lastSequenceApplied && cmd.sequence != 0L) return
        lastSequenceApplied = cmd.sequence
        lastCommand = cmd

        // Convert target monotonic execution time to Receiver's local clock
        val targetLocalNs = receiverManager.clockEstimator.hostToLocalMonotonicNs(cmd.targetMonotonicNs)
        val waitMs = ((targetLocalNs - SystemClock.elapsedRealtimeNanos()) / 1_000_000L)
        if (waitMs in 5L..400L) {
            delay(waitMs)
        }

        when (cmd.action) {
            "PLAY", "RESUME", "START" -> {
                player.setPlaybackSpeed(cmd.playbackSpeed)
                val drift = kotlin.math.abs(cmd.positionMs - player.currentPositionMs())
                if (drift > 180L) player.seekTo(cmd.positionMs)
                player.play()
            }
            "PAUSE" -> {
                player.pause()
                player.seekTo(cmd.positionMs)
            }
            "SEEK" -> {
                player.seekTo(cmd.positionMs)
            }
            "SPEED" -> {
                player.setPlaybackSpeed(cmd.playbackSpeed)
            }
        }
    }

    private fun evaluateReceiverDrift() {
        val cmd = lastCommand ?: return
        val decision = receiverManager.clockEstimator.evaluateDrift(
            basePositionMs = cmd.positionMs,
            baseSpeed = cmd.playbackSpeed,
            commandHostMonotonicNs = cmd.serverMonotonicNs,
            localNowMonotonicNs = SystemClock.elapsedRealtimeNanos(),
            actualPlayerPositionMs = player.currentPositionMs(),
            isPlaying = cmd.action == "PLAY" || cmd.action == "RESUME" || cmd.action == "START",
            isBuffering = player.isBuffering()
        )
        when (decision.action) {
            DriftAction.NONE -> player.setPlaybackSpeed(cmd.playbackSpeed)
            DriftAction.MICRO_SPEED_ADJUST -> player.setPlaybackSpeed(decision.recommendedSpeedMultiplier)
            DriftAction.HARD_RESYNC_SEEK -> player.seekTo(decision.targetSeekPositionMs)
        }
        receiverManager.reportPlaybackMetrics(decision.driftMs, player.isBuffering(), decision.health)
    }

    fun stopMonitoring() {
        receiverCmdJob?.cancel()
        receiverCmdJob = null
        syncMonitorJob?.cancel()
        syncMonitorJob = null
        pollJob?.cancel()
        pollJob = null
        lastCommand = null
        lastSequenceApplied = -1L
    }
}
