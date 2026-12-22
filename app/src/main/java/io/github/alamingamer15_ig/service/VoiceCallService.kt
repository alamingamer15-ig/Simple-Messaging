package io.github.alamingamer15_ig.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.alamingamer15_ig.MainActivity
import io.github.alamingamer15_ig.model.CallUiState
import io.github.alamingamer15_ig.model.PendingJoinRequest
import io.github.alamingamer15_ig.model.Role
import io.github.alamingamer15_ig.network.SignalingClient
import io.github.alamingamer15_ig.network.SignalingListener
import io.github.alamingamer15_ig.network.SignalingServer
import io.github.alamingamer15_ig.rtc.WebRtcManager
import io.github.alamingamer15_ig.upnp.UpnpPortMapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection

class VoiceCallService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var upnpMapper: UpnpPortMapper
    private var webRtcManager: WebRtcManager? = null
    private var signalingServer: SignalingServer? = null
    private var signalingClient: SignalingClient? = null

    private var previousAudioMode: Int = AudioManager.MODE_NORMAL

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        upnpMapper = UpnpPortMapper(this)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CREATE_ROOM -> {
                val name = intent.getStringExtra(EXTRA_NAME)?.trim().orEmpty()
                val sigPort = intent.getIntExtra(EXTRA_SIGNALING_PORT, DEFAULT_SIGNALING_PORT)
                val udpPort = intent.getIntExtra(EXTRA_UDP_PORT, DEFAULT_UDP_PORT)
                startHostRoom(name, sigPort, udpPort)
            }
            ACTION_JOIN_ROOM -> {
                val name = intent.getStringExtra(EXTRA_NAME)?.trim().orEmpty()
                val hostIp = intent.getStringExtra(EXTRA_HOST_IP)?.trim().orEmpty()
                val sigPort = intent.getIntExtra(EXTRA_SIGNALING_PORT, DEFAULT_SIGNALING_PORT)
                startJoinRoom(name, hostIp, sigPort)
            }
            ACTION_TOGGLE_MUTE -> toggleMute()
            ACTION_SET_MUTE -> setMute(intent.getBooleanExtra(EXTRA_MUTED, false))
            ACTION_ALLOW_JOIN -> {
                val reqId = intent.getStringExtra(EXTRA_REQUEST_ID)
                if (reqId != null) approveJoinRequest(reqId)
            }
            ACTION_DENY_JOIN -> {
                val reqId = intent.getStringExtra(EXTRA_REQUEST_ID)
                if (reqId != null) denyJoinRequest(reqId)
            }
            ACTION_LEAVE_CALL -> {
                leaveAndStop()
            }
        }
        return START_NOT_STICKY
    }

    private fun startHostRoom(displayName: String, sigPort: Int, udpPort: Int) {
        enterCommunicationAudioMode()
        val localIp = UpnpPortMapper.getLocalIpv4Address() ?: "Unknown"

        _uiState.value = CallUiState(
            isInRoom = true,
            role = Role.HOST,
            displayName = displayName,
            localIp = localIp,
            signalingPort = sigPort,
            webrtcUdpPort = udpPort,
            upnpStatus = "Mapping ports via UPnP...",
            connectionStatus = "Waiting for peer to join..."
        )

        promoteToForeground(buildCallNotification())
        ensureWebRtc()

        signalingServer?.stop()
        signalingServer = SignalingServer(
            port = sigPort,
            hostName = displayName,
            scope = serviceScope,
            listener = object : SignalingListener {
                override fun onJoinRequest(requestId: String, peerName: String, peerAddress: String) {
                    val req = PendingJoinRequest(requestId, peerName, peerAddress)
                    _uiState.update {
                        it.copy(
                            pendingRequest = req,
                            statusMessage = "$peerName wants to join"
                        )
                    }
                    // Heads-up notification bar prompt (NO UI overlay)
                    showJoinRequestNotification(req)
                }

                override fun onAnswer(sdp: String) {
                    webRtcManager?.handleAnswer(sdp)
                }

                override fun onIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
                    webRtcManager?.addIceCandidate(sdpMid, sdpMLineIndex, candidate)
                }

                override fun onPeerDisconnected() {
                    webRtcManager?.closePeerConnection()
                    _uiState.update {
                        it.copy(
                            connectedPeerName = null,
                            connectionStatus = "Peer left. Waiting for peer..."
                        )
                    }
                    updateCallNotification()
                }

                override fun onError(message: String) {
                    _uiState.update { it.copy(statusMessage = message) }
                }
            }
        ).also { it.start() }

        serviceScope.launch {
            val result = upnpMapper.mapPorts(sigPort, udpPort)
            _uiState.update {
                it.copy(
                    externalIp = result.externalIp,
                    upnpStatus = result.message
                )
            }
            updateCallNotification()
        }
    }

    private fun startJoinRoom(displayName: String, hostIp: String, sigPort: Int) {
        enterCommunicationAudioMode()
        val localIp = UpnpPortMapper.getLocalIpv4Address() ?: "Unknown"

        _uiState.value = CallUiState(
            isInRoom = true,
            role = Role.CLIENT,
            displayName = displayName,
            localIp = localIp,
            signalingPort = sigPort,
            connectionStatus = "Requesting to join $hostIp:$sigPort..."
        )

        promoteToForeground(buildCallNotification())
        ensureWebRtc()

        signalingClient?.close()
        signalingClient = SignalingClient(
            hostIp = hostIp,
            port = sigPort,
            myName = displayName,
            scope = serviceScope,
            listener = object : SignalingListener {
                override fun onJoinAccepted(hostName: String) {
                    _uiState.update {
                        it.copy(
                            connectedPeerName = hostName,
                            connectionStatus = "Approved! Connecting audio..."
                        )
                    }
                    webRtcManager?.startPeerConnection()
                    updateCallNotification()
                }

                override fun onJoinDenied(reason: String) {
                    _uiState.update { it.copy(statusMessage = reason) }
                    leaveAndStop()
                }

                override fun onOffer(sdp: String) {
                    webRtcManager?.handleOfferAndCreateAnswer(sdp) { answerSdp ->
                        signalingClient?.sendAnswer(answerSdp)
                    }
                }

                override fun onIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
                    webRtcManager?.addIceCandidate(sdpMid, sdpMLineIndex, candidate)
                }

                override fun onPeerDisconnected() {
                    _uiState.update { it.copy(statusMessage = "Host ended the call") }
                    leaveAndStop()
                }

                override fun onError(message: String) {
                    _uiState.update {
                        it.copy(
                            connectionStatus = "Connection failed",
                            statusMessage = message
                        )
                    }
                    updateCallNotification()
                }
            }
        ).also { it.connect() }
    }

    private fun approveJoinRequest(requestId: String) {
        val pending = _uiState.value.pendingRequest
        notificationManager.cancel(NOTIF_ID_JOIN_REQUEST)
        _uiState.update {
            it.copy(
                pendingRequest = null,
                connectedPeerName = pending?.peerName ?: "Peer",
                connectionStatus = "Connecting audio with ${pending?.peerName ?: "peer"}...",
                statusMessage = null
            )
        }
        signalingServer?.approveJoin(requestId)
        webRtcManager?.startPeerConnection()
        webRtcManager?.createOffer { offerSdp ->
            signalingServer?.sendOffer(offerSdp)
        }
        updateCallNotification()
    }

    private fun denyJoinRequest(requestId: String) {
        notificationManager.cancel(NOTIF_ID_JOIN_REQUEST)
        signalingServer?.denyJoin(requestId)
        _uiState.update {
            it.copy(
                pendingRequest = null,
                statusMessage = "Declined join request"
            )
        }
    }

    private fun ensureWebRtc() {
        if (webRtcManager != null) return
        webRtcManager = WebRtcManager(
            context = this,
            onIceCandidateGenerated = { candidate ->
                val state = _uiState.value
                if (state.role == Role.HOST) {
                    signalingServer?.sendIceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp)
                } else {
                    signalingClient?.sendIceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp)
                }
            },
            onConnectionStateChanged = { rtcState ->
                val statusText = when (rtcState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> "In Voice Call (UDP)"
                    PeerConnection.PeerConnectionState.CONNECTING -> "Connecting audio..."
                    PeerConnection.PeerConnectionState.DISCONNECTED -> "Audio disconnected"
                    PeerConnection.PeerConnectionState.FAILED -> "Connection failed"
                    PeerConnection.PeerConnectionState.CLOSED -> "Call ended"
                    else -> _uiState.value.connectionStatus
                }
                _uiState.update { it.copy(connectionStatus = statusText) }
                updateCallNotification()
            }
        )
    }

    private fun toggleMute() {
        setMute(!_uiState.value.isMuted)
    }

    private fun setMute(muted: Boolean) {
        webRtcManager?.setMuted(muted)
        _uiState.update { it.copy(isMuted = muted) }
        updateCallNotification()
    }

    private fun enterCommunicationAudioMode() {
        previousAudioMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    private fun restoreAudioMode() {
        audioManager.mode = if (previousAudioMode == AudioManager.MODE_IN_COMMUNICATION) {
            AudioManager.MODE_NORMAL
        } else {
            previousAudioMode
        }
    }

    private fun leaveAndStop() {
        val role = _uiState.value.role
        if (role == Role.HOST) {
            signalingServer?.sendLeave()
        } else if (role == Role.CLIENT) {
            signalingClient?.sendLeave()
        }

        notificationManager.cancel(NOTIF_ID_JOIN_REQUEST)

        // Stop peer connection immediately
        webRtcManager?.release()
        webRtcManager = null

        signalingServer?.stop()
        signalingServer = null
        signalingClient?.close()
        signalingClient = null

        restoreAudioMode()

        serviceScope.launch {
            if (role == Role.HOST) {
                upnpMapper.removeMappings()
            }
            _uiState.value = CallUiState()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun promoteToForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID_ACTIVE_CALL, notification, type)
    }

    private fun updateCallNotification() {
        if (_uiState.value.isInRoom) {
            notificationManager.notify(NOTIF_ID_ACTIVE_CALL, buildCallNotification())
        }
    }

    private fun buildCallNotification(): Notification {
        val state = _uiState.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceCallService::class.java).apply { action = ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val leaveActionIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, VoiceCallService::class.java).apply { action = ACTION_LEAVE_CALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteLabel = if (state.isMuted) "Unmute" else "Mute"
        val title = if (state.role == Role.HOST) "Hosting Room (${state.displayName})" else "Voice Call (${state.displayName})"
        val body = buildString {
            append(state.connectionStatus)
            if (state.isMuted) append(" • Mic muted")
        }

        return NotificationCompat.Builder(this, CHANNEL_CALL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .addAction(android.R.drawable.ic_lock_silent_mode, muteLabel, muteActionIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Leave", leaveActionIntent)
            .build()
    }

    private fun showJoinRequestNotification(req: PendingJoinRequest) {
        val allowIntent = PendingIntent.getService(
            this,
            10,
            Intent(this, VoiceCallService::class.java).apply {
                action = ACTION_ALLOW_JOIN
                putExtra(EXTRA_REQUEST_ID, req.requestId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val denyIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, VoiceCallService::class.java).apply {
                action = ACTION_DENY_JOIN
                putExtra(EXTRA_REQUEST_ID, req.requestId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_JOIN_REQUEST)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Join Request")
            .setContentText("${req.peerName} (${req.peerAddress}) wants to join your room")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_input_add, "Allow", allowIntent)
            .addAction(android.R.drawable.ic_delete, "Deny", denyIntent)
            .build()

        notificationManager.notify(NOTIF_ID_JOIN_REQUEST, notif)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val callChannel = NotificationChannel(
                CHANNEL_CALL,
                "Active Voice Call",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing voice call controls (Mute, Unmute, Leave)"
            }

            val joinChannel = NotificationChannel(
                CHANNEL_JOIN_REQUEST,
                "Room Join Requests",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when someone wants to join your room"
            }

            notificationManager.createNotificationChannel(callChannel)
            notificationManager.createNotificationChannel(joinChannel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webRtcManager?.release()
        webRtcManager = null
        signalingServer?.stop()
        signalingClient?.close()
        restoreAudioMode()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val DEFAULT_SIGNALING_PORT = 50000
        const val DEFAULT_UDP_PORT = 50001

        const val CHANNEL_CALL = "voice_call_channel"
        const val CHANNEL_JOIN_REQUEST = "join_request_channel"
        const val NOTIF_ID_ACTIVE_CALL = 1001
        const val NOTIF_ID_JOIN_REQUEST = 1002

        const val ACTION_CREATE_ROOM = "io.github.alamingamer15_ig.CREATE_ROOM"
        const val ACTION_JOIN_ROOM = "io.github.alamingamer15_ig.JOIN_ROOM"
        const val ACTION_TOGGLE_MUTE = "io.github.alamingamer15_ig.TOGGLE_MUTE"
        const val ACTION_SET_MUTE = "io.github.alamingamer15_ig.SET_MUTE"
        const val ACTION_ALLOW_JOIN = "io.github.alamingamer15_ig.ALLOW_JOIN"
        const val ACTION_DENY_JOIN = "io.github.alamingamer15_ig.DENY_JOIN"
        const val ACTION_LEAVE_CALL = "io.github.alamingamer15_ig.LEAVE_CALL"

        const val EXTRA_NAME = "extra_name"
        const val EXTRA_HOST_IP = "extra_host_ip"
        const val EXTRA_SIGNALING_PORT = "extra_signaling_port"
        const val EXTRA_UDP_PORT = "extra_udp_port"
        const val EXTRA_MUTED = "extra_muted"
        const val EXTRA_REQUEST_ID = "extra_request_id"

        private val _uiState = MutableStateFlow(CallUiState())
        val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()
    }
}
