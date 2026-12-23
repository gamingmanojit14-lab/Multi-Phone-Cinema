package com.example.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.example.domain.models.AudioRoutingMode

/**
 * Enforces single-source default audio output on the Host phone, Receiver muting,
 * AudioFocus lifecycle, and volume scaling.
 */
class AudioController(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null

    fun computeEffectiveVolume(
        isHost: Boolean,
        userVolume: Float,
        routingMode: AudioRoutingMode
    ): Float {
        val clamped = userVolume.coerceIn(0f, 1f)
        return when (routingMode) {
            AudioRoutingMode.HOST_ONLY -> if (isHost) clamped else 0f
            AudioRoutingMode.WEBRTC_MIX -> if (isHost) clamped else 0f // Receivers receive WebRTC mixed audio track instead of duplicate ExoPlayer audio
            AudioRoutingMode.ALL_MUTED -> 0f
        }
    }

    fun requestFocus(onDuckOrLoss: (Float) -> Unit): Boolean {
        val am = audioManager ?: return false
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onDuckOrLoss(0f)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onDuckOrLoss(0.25f)
                    AudioManager.AUDIOFOCUS_GAIN -> onDuckOrLoss(1f)
                }
            }
            .build()
        focusRequest = request
        return am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandonFocus() {
        val request = focusRequest ?: return
        audioManager?.abandonAudioFocusRequest(request)
        focusRequest = null
    }
}
