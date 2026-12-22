package io.github.alamingamer15_ig.model

enum class Role {
    NONE,
    HOST,
    CLIENT
}

data class PendingJoinRequest(
    val requestId: String,
    val peerName: String,
    val peerAddress: String
)

data class CallUiState(
    val isInRoom: Boolean = false,
    val role: Role = Role.NONE,
    val displayName: String = "",
    val localIp: String = "",
    val externalIp: String? = null,
    val signalingPort: Int = 50000,
    val webrtcUdpPort: Int = 50001,
    val upnpStatus: String = "Idle",
    val isMuted: Boolean = false,
    val connectionStatus: String = "Disconnected",
    val connectedPeerName: String? = null,
    val pendingRequest: PendingJoinRequest? = null,
    val statusMessage: String? = null
)
