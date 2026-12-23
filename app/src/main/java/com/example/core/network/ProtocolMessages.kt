package com.example.core.network

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object ProtocolTypes {
    const val REGISTER = "REGISTER"
    const val REGISTER_ACK = "REGISTER_ACK"
    const val POSITION_ASSIGNED = "POSITION_ASSIGNED"
    const val MOVIE_READY = "MOVIE_READY"
    const val PLAYBACK_CMD = "PLAYBACK_CMD"
    const val CLOCK_PING = "CLOCK_PING"
    const val CLOCK_PONG = "CLOCK_PONG"
    const val HEARTBEAT = "HEARTBEAT"
    const val WEBRTC_OFFER = "WEBRTC_OFFER"
    const val WEBRTC_ANSWER = "WEBRTC_ANSWER"
    const val WEBRTC_ICE = "WEBRTC_ICE"
    const val CALIBRATION_SYNC = "CALIBRATION_SYNC"
    const val AUDIO_MODE = "AUDIO_MODE"
    const val SESSION_END = "SESSION_END"
    const val ERROR = "ERROR"
}

@JsonClass(generateAdapter = true)
data class WireMessage(
    val type: String,
    val sessionId: String = "",
    val senderId: String = "",
    val targetId: String = "",
    val deviceName: String = "",
    val pin: String = "",
    val token: String = "",
    val position: String = "",
    val screenIndex: Int = -1,
    val screenCount: Int = 2,
    val movieUrl: String = "",
    val movieName: String = "",
    val movieDurationMs: Long = 0L,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoRotation: Int = 0,
    val action: String = "",
    val positionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sequence: Long = 0L,
    val clientMonotonicNs: Long = 0L,
    val serverMonotonicNs: Long = 0L,
    val targetMonotonicNs: Long = 0L,
    val rttMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val driftMs: Long = 0L,
    val isBuffering: Boolean = false,
    val webRtcConnected: Boolean = false,
    val decoderSummary: String = "",
    val audioMode: String = "",
    val sdp: String = "",
    val sdpType: String = "",
    val iceCandidate: String = "",
    val iceSdpMid: String = "",
    val iceSdpMLineIndex: Int = 0,
    val errorMessage: String = ""
)

@JsonClass(generateAdapter = true)
data class QrPairingJson(
    val v: Int = 1,
    val sid: String,
    val ip: String,
    val http: Int,
    val ws: Int,
    val pin: String,
    val tok: String,
    val n: Int,
    val exp: Long
)

object ProtocolCodec {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val messageAdapter = moshi.adapter(WireMessage::class.java)
    private val qrAdapter = moshi.adapter(QrPairingJson::class.java)

    fun encode(msg: WireMessage): String = messageAdapter.toJson(msg)
    fun decode(raw: String): WireMessage? = runCatching { messageAdapter.fromJson(raw) }.getOrNull()

    fun encodeQr(payload: QrPairingJson): String = qrAdapter.toJson(payload)
    fun decodeQr(raw: String): QrPairingJson? = runCatching { qrAdapter.fromJson(raw) }.getOrNull()
}
