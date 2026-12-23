package io.github.alamingamer15_ig.rtc

import android.content.Context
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
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Audio-only WebRTC manager tuned for low RAM + crisp voice quality (Opus mono, 32 kbps, FEC, DTX).
 * No video factories, no video tracks, no data channels.
 */
class WebRtcManager(
    context: Context,
    private val onIceCandidateGenerated: (IceCandidate) -> Unit,
    private val onConnectionStateChanged: (PeerConnection.PeerConnectionState) -> Unit
) {
    private val peerConnectionFactory: PeerConnectionFactory
    private val audioDeviceModule: JavaAudioDeviceModule
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    init {
        val initOptions = PeerConnectionFactory.InitializationOptions.builder(context)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOptions)

        audioDeviceModule = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .createPeerConnectionFactory()
    }

    fun startPeerConnection() {
        closePeerConnection()

        // Direct IP-to-IP: empty iceServers uses UDP host candidates (no STUN/TURN server).
        val rtcConfig = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            // Keep RAM tight: no pre-allocated candidate pool & bounded jitter buffer
            iceCandidatePoolSize = 0
            audioJitterBufferMaxPackets = 50
            audioJitterBufferFastAccelerate = true
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }

        peerConnection = peerConnectionFactory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate) = onIceCandidateGenerated(candidate)
                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) =
                    onConnectionStateChanged(newState)

                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onDataChannel(channel: DataChannel) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
            }
        )

        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }

        audioSource = peerConnectionFactory.createAudioSource(audioConstraints)
        localAudioTrack = peerConnectionFactory.createAudioTrack("audio_local", audioSource).apply {
            setEnabled(true)
        }
        peerConnection?.addTrack(localAudioTrack, listOf("voice_stream"))
    }

    fun createOffer(onOfferReady: (String) -> Unit) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                val tuned = tuneOpusSdp(desc.description)
                val tunedDesc = SessionDescription(desc.type, tuned)
                pc.setLocalDescription(SimpleSdpObserver(), tunedDesc)
                onOfferReady(tuned)
            }
        }, constraints)
    }

    fun handleOfferAndCreateAnswer(sdp: String, onAnswerReady: (String) -> Unit) {
        val pc = peerConnection ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answerDesc: SessionDescription) {
                        val tuned = tuneOpusSdp(answerDesc.description)
                        val tunedDesc = SessionDescription(answerDesc.type, tuned)
                        pc.setLocalDescription(SimpleSdpObserver(), tunedDesc)
                        onAnswerReady(tuned)
                    }
                }, constraints)
            }
        }, remoteDesc)
    }

    fun handleAnswer(sdp: String) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(SimpleSdpObserver(), SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun addIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun setMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun closePeerConnection() {
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
    }

    fun release() {
        closePeerConnection()
        runCatching { peerConnectionFactory.dispose() }
        runCatching { audioDeviceModule.release() }
    }

    /**
     * Tunes Opus SDP fmtp for crisp speech with minimal buffer & CPU/RAM overhead:
     * - mono (stereo=0): halves codec buffers for mic voice
     * - maxaveragebitrate=32000: clean wideband/fullband voice clarity
     * - useinbandfec=1: recovers lost UDP packets without large jitter buffers
     * - usedtx=1: saves bandwidth & CPU during silence
     * - minptime=10: low-latency frames
     */
    private fun tuneOpusSdp(sdp: String): String {
        val opusMatch = Regex("""a=rtpmap:(\d+)\s+opus/48000/2""", RegexOption.IGNORE_CASE).find(sdp)
            ?: return sdp
        val pt = opusMatch.groupValues[1]
        val fmtpParams = "minptime=10;useinbandfec=1;usedtx=1;maxaveragebitrate=32000;stereo=0"
        val fmtpRegex = Regex("""(a=fmtp:$pt\s+[^\r\n]*)""")
        return if (fmtpRegex.containsMatchIn(sdp)) {
            fmtpRegex.replace(sdp) { m ->
                val line = m.groupValues[1]
                val extras = listOf(
                    "minptime=10",
                    "useinbandfec=1",
                    "usedtx=1",
                    "maxaveragebitrate=32000",
                    "stereo=0"
                ).filterNot { kv -> line.contains(kv.substringBefore("=")) }
                if (extras.isEmpty()) line else "$line;\${extras.joinToString(";")}"
            }
        } else {
            sdp.replace(opusMatch.value, "\${opusMatch.value}\r\na=fmtp:$pt $fmtpParams")
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
