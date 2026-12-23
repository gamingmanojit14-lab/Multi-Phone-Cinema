package com.example.core.synchronization

import com.example.domain.models.SyncHealth
import kotlin.math.abs

enum class DriftAction {
    NONE,
    MICRO_SPEED_ADJUST,
    HARD_RESYNC_SEEK
}

data class DriftDecision(
    val driftMs: Long,
    val action: DriftAction,
    val recommendedSpeedMultiplier: Float,
    val targetSeekPositionMs: Long,
    val health: SyncHealth
)

/**
 * NTP-style monotonic clock offset and drift estimator using rolling median filtering.
 */
class SyncClockEstimator(
    private val windowSize: Int = 9,
    val minorDriftThresholdMs: Long = 35L,
    val hardResyncThresholdMs: Long = 180L
) {
    private data class Sample(val rttNs: Long, val offsetNs: Long)

    private val samples = ArrayDeque<Sample>()

    @Volatile
    var latestRttMs: Long = 0L
        private set

    @Volatile
    var estimatedOffsetNs: Long = 0L
        private set

    val estimatedOffsetMs: Long
        get() = estimatedOffsetNs / 1_000_000L

    /**
     * Records a CLOCK_PING/CLOCK_PONG exchange.
     * t0 = client send monotonic ns
     * t1 = server receive/send monotonic ns
     * t2 = client receive monotonic ns
     */
    fun recordSample(clientSendNs: Long, serverMonotonicNs: Long, clientReceiveNs: Long) {
        val rttNs = (clientReceiveNs - clientSendNs).coerceAtLeast(0L)
        val midpointNs = clientSendNs + (rttNs / 2L)
        val offsetNs = serverMonotonicNs - midpointNs

        synchronized(samples) {
            samples.addLast(Sample(rttNs, offsetNs))
            while (samples.size > windowSize) {
                samples.removeFirst()
            }
            // Prefer lowest-RTT half of samples to eliminate Wi-Fi jitter spikes
            val best = samples.sortedBy { it.rttNs }.take(((samples.size + 1) / 2).coerceAtLeast(1))
            val sortedOffsets = best.map { it.offsetNs }.sorted()
            val sortedRtts = best.map { it.rttNs }.sorted()
            estimatedOffsetNs = sortedOffsets[sortedOffsets.size / 2]
            latestRttMs = sortedRtts[sortedRtts.size / 2] / 1_000_000L
        }
    }

    fun localToHostMonotonicNs(localMonotonicNs: Long): Long = localMonotonicNs + estimatedOffsetNs

    fun hostToLocalMonotonicNs(hostMonotonicNs: Long): Long = hostMonotonicNs - estimatedOffsetNs

    fun evaluateDrift(
        basePositionMs: Long,
        baseSpeed: Float,
        commandHostMonotonicNs: Long,
        localNowMonotonicNs: Long,
        actualPlayerPositionMs: Long,
        isPlaying: Boolean,
        isBuffering: Boolean
    ): DriftDecision {
        if (isBuffering) {
            return DriftDecision(0L, DriftAction.NONE, baseSpeed, actualPlayerPositionMs, SyncHealth.BUFFERING)
        }
        if (!isPlaying) {
            val pausedDrift = basePositionMs - actualPlayerPositionMs
            return if (abs(pausedDrift) > hardResyncThresholdMs) {
                DriftDecision(pausedDrift, DriftAction.HARD_RESYNC_SEEK, baseSpeed, basePositionMs.coerceAtLeast(0L), SyncHealth.RESYNCING)
            } else {
                DriftDecision(pausedDrift, DriftAction.NONE, baseSpeed, actualPlayerPositionMs, SyncHealth.SYNCED)
            }
        }

        val estimatedHostNowNs = localToHostMonotonicNs(localNowMonotonicNs)
        val elapsedMs = ((estimatedHostNowNs - commandHostMonotonicNs) / 1_000_000L).coerceAtLeast(0L)
        val expectedPositionMs = basePositionMs + (elapsedMs * baseSpeed).toLong()
        val driftMs = expectedPositionMs - actualPlayerPositionMs // positive = receiver is behind

        return when {
            abs(driftMs) <= minorDriftThresholdMs -> {
                DriftDecision(driftMs, DriftAction.NONE, baseSpeed, expectedPositionMs, SyncHealth.SYNCED)
            }
            abs(driftMs) <= hardResyncThresholdMs -> {
                // Smooth micro speed correction within +/- 4%
                val correction = (driftMs / 1000f).coerceIn(-0.04f, 0.04f)
                DriftDecision(
                    driftMs = driftMs,
                    action = DriftAction.MICRO_SPEED_ADJUST,
                    recommendedSpeedMultiplier = (baseSpeed + correction).coerceIn(0.5f, 2.0f),
                    targetSeekPositionMs = expectedPositionMs,
                    health = SyncHealth.MINOR_DRIFT
                )
            }
            else -> {
                DriftDecision(
                    driftMs = driftMs,
                    action = DriftAction.HARD_RESYNC_SEEK,
                    recommendedSpeedMultiplier = baseSpeed,
                    targetSeekPositionMs = expectedPositionMs.coerceAtLeast(0L),
                    health = SyncHealth.RESYNCING
                )
            }
        }
    }

    fun reset() {
        synchronized(samples) {
            samples.clear()
            estimatedOffsetNs = 0L
            latestRttMs = 0L
        }
    }
}
