package com.example.core.synchronization

import android.content.Context
import android.util.Log
import com.example.core.network.ProtocolCodec
import com.example.core.network.ProtocolTypes
import com.example.core.network.WireMessage
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * Real LAN WebRTC PeerConnection manager powered by stream-webrtc-android.
 * Uses local WebSocket signaling (no STUN/TURN cloud servers needed on local Wi-Fi/Hotspot)
 * for ultra-low-latency DataChannel frame sync ticks and optional mixed audio tracks across peers.
 */
class WebRtcSyncManager(
    private val context: Context,
    private val localDeviceId: String,
    private val sendSignal: (targetId: String, msg: WireMessage) -> Unit,
    private val onDataMessage: (peerId: String, json: String) -> Unit,
    private val onPeerStateChanged: (peerId: String, connected: Boolean) -> Unit
) {
    private val tag = "WebRtcSyncManager"
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private val peerConnections = ConcurrentHashMap<String, PeerConnection>()
    private val dataChannels = ConcurrentHashMap<String, DataChannel>()
    private var audioMixEnabled = false

    @Synchronized
    fun initialize() {
        if (factory != null) return
        try {
            val initOptions = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOptions)

            factory = PeerConnectionFactory.builder()
                .setOptions(PeerConnectionFactory.Options().apply {
                    disableEncryption = false
                    disableNetworkMonitor = false
                })
                .createPeerConnectionFactory()
        } catch (e: Throwable) {
            Log.w(tag, "WebRTC factory initialization unavailable: ${e.message}")
        }
    }

    fun setAudioMixEnabled(enabled: Boolean) {
        audioMixEnabled = enabled
        localAudioTrack?.setEnabled(enabled)
        if (enabled && localAudioTrack == null) {
            ensureLocalAudioTrack()
            peerConnections.values.forEach { pc ->
                localAudioTrack?.let { track ->
                    runCatching { pc.addTrack(track, listOf("cinema_audio_stream")) }
                }
            }
        }
    }

    private fun ensureLocalAudioTrack() {
        val f = factory ?: return
        if (localAudioTrack != null) return
        try {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "false"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "false"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "false"))
            }
            audioSource = f.createAudioSource(constraints)
            localAudioTrack = f.createAudioTrack("cinema_audio_0", audioSource).apply {
                setEnabled(audioMixEnabled)
            }
        } catch (e: Throwable) {
            Log.w(tag, "Audio track unavailable: ${e.message}")
        }
    }

    fun createOfferForPeer(peerId: String, sessionId: String) {
        initialize()
        val f = factory ?: return
        closePeer(peerId)

        val pc = createPeerConnection(peerId, sessionId, f) ?: return
        peerConnections[peerId] = pc

        val dcInit = DataChannel.Init().apply {
            ordered = true
            maxRetransmits = 0
        }
        val dc = pc.createDataChannel("cinema_frame_sync", dcInit)
        if (dc != null) {
            attachDataChannel(peerId, dc)
        }

        val mediaConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc ?: return
                pc.setLocalDescription(SimpleSdpObserver(), desc)
                sendSignal(
                    peerId,
                    WireMessage(
                        type = ProtocolTypes.WEBRTC_OFFER,
                        sessionId = sessionId,
                        senderId = localDeviceId,
                        targetId = peerId,
                        sdp = desc.description,
                        sdpType = desc.type.canonicalForm()
                    )
                )
            }
        }, mediaConstraints)
    }

    fun handleOffer(msg: WireMessage) {
        initialize()
        val f = factory ?: return
        val peerId = msg.senderId
        closePeer(peerId)

        val pc = createPeerConnection(peerId, msg.sessionId, f) ?: return
        peerConnections[peerId] = pc

        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, msg.sdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        answer ?: return
                        pc.setLocalDescription(SimpleSdpObserver(), answer)
                        sendSignal(
                            peerId,
                            WireMessage(
                                type = ProtocolTypes.WEBRTC_ANSWER,
                                sessionId = msg.sessionId,
                                senderId = localDeviceId,
                                targetId = peerId,
                                sdp = answer.description,
                                sdpType = answer.type.canonicalForm()
                            )
                        )
                    }
                }, constraints)
            }
        }, remoteDesc)
    }

    fun handleAnswer(msg: WireMessage) {
        val pc = peerConnections[msg.senderId] ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, msg.sdp)
        pc.setRemoteDescription(SimpleSdpObserver(), remoteDesc)
    }

    fun handleIceCandidate(msg: WireMessage) {
        val pc = peerConnections[msg.senderId] ?: return
        val candidate = IceCandidate(msg.iceSdpMid, msg.iceSdpMLineIndex, msg.iceCandidate)
        runCatching { pc.addIceCandidate(candidate) }
    }

    fun broadcastSyncData(msg: WireMessage): Int {
        val raw = ProtocolCodec.encode(msg)
        val bytes = raw.toByteArray(Charsets.UTF_8)
        var sentCount = 0
        dataChannels.values.forEach { dc ->
            if (dc.state() == DataChannel.State.OPEN) {
                val buffer = DataChannel.Buffer(ByteBuffer.wrap(bytes), false)
                if (runCatching { dc.send(buffer) }.getOrDefault(false)) {
                    sentCount++
                }
            }
        }
        return sentCount
    }

    fun connectedPeerCount(): Int = dataChannels.values.count { it.state() == DataChannel.State.OPEN }

    fun closePeer(peerId: String) {
        dataChannels.remove(peerId)?.let { runCatching { it.close() } }
        peerConnections.remove(peerId)?.let { runCatching { it.close() } }
        onPeerStateChanged(peerId, false)
    }

    fun release() {
        dataChannels.values.forEach { runCatching { it.close() } }
        dataChannels.clear()
        peerConnections.values.forEach { runCatching { it.close() } }
        peerConnections.clear()
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { factory?.dispose() }
        factory = null
    }

    private fun createPeerConnection(
        peerId: String,
        sessionId: String,
        f: PeerConnectionFactory
    ): PeerConnection? {
        // Pure local LAN ICE configuration (no cloud STUN/TURN servers required)
        val rtcConfig = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = f.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                sendSignal(
                    peerId,
                    WireMessage(
                        type = ProtocolTypes.WEBRTC_ICE,
                        sessionId = sessionId,
                        senderId = localDeviceId,
                        targetId = peerId,
                        iceCandidate = candidate.sdp,
                        iceSdpMid = candidate.sdpMid ?: "",
                        iceSdpMLineIndex = candidate.sdpMLineIndex
                    )
                )
            }

            override fun onDataChannel(channel: DataChannel?) {
                channel ?: return
                attachDataChannel(peerId, channel)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                val connected = newState == PeerConnection.PeerConnectionState.CONNECTED
                onPeerStateChanged(peerId, connected)
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) = Unit
        })

        if (pc != null && audioMixEnabled) {
            ensureLocalAudioTrack()
            localAudioTrack?.let { runCatching { pc.addTrack(it, listOf("cinema_audio_stream")) } }
        }
        return pc
    }

    private fun attachDataChannel(peerId: String, channel: DataChannel) {
        dataChannels[peerId] = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                onPeerStateChanged(peerId, channel.state() == DataChannel.State.OPEN)
            }

            override fun onMessage(buffer: DataChannel.Buffer?) {
                val b = buffer ?: return
                val bytes = ByteArray(b.data.remaining())
                b.data.get(bytes)
                val text = String(bytes, Charsets.UTF_8)
                onDataMessage(peerId, text)
            }
        })
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
