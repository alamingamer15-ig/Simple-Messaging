package io.github.alamingamer15_ig

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.alamingamer15_ig.model.CallUiState
import io.github.alamingamer15_ig.model.Role
import io.github.alamingamer15_ig.service.VoiceCallService

class MainActivity : Activity() {

    private var showingRoom: Boolean? = null
    private var pendingPermissionAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        render(VoiceCallService.currentState)
    }

    override fun onStart() {
        super.onStart()
        VoiceCallService.stateListener = { state -> render(state) }
        render(VoiceCallService.currentState)
    }

    override fun onStop() {
        VoiceCallService.stateListener = null
        super.onStop()
    }

    private fun render(state: CallUiState) {
        if (state.isInRoom) {
            if (showingRoom != true) {
                setContentView(R.layout.activity_room)
                applySystemBarInsets(findViewById(R.id.roomRoot))
                bindRoomActions()
                showingRoom = true
            }
            updateRoomUi(state)
        } else {
            if (showingRoom != false) {
                setContentView(R.layout.activity_lobby)
                applySystemBarInsets(findViewById(R.id.rootScroll))
                bindLobbyActions()
                showingRoom = false
            }
        }
    }

    private fun bindLobbyActions() {
        val etName = findViewById<EditText>(R.id.etDisplayName)
        val etHostIp = findViewById<EditText>(R.id.etHostIp)
        val etSigPort = findViewById<EditText>(R.id.etSigPort)
        val etUdpPort = findViewById<EditText>(R.id.etUdpPort)
        val tvError = findViewById<TextView>(R.id.tvError)
        val tvTogglePorts = findViewById<TextView>(R.id.tvTogglePorts)
        val portContainer = findViewById<LinearLayout>(R.id.portSettingsContainer)

        fun showError(msg: String) {
            tvError.text = msg
            tvError.visibility = View.VISIBLE
        }

        tvTogglePorts.setOnClickListener {
            val expanded = portContainer.visibility == View.VISIBLE
            portContainer.visibility = if (expanded) View.GONE else View.VISIBLE
            tvTogglePorts.text = if (expanded) "Advanced Port Settings ▾" else "Advanced Port Settings ▴"
        }

        findViewById<Button>(R.id.btnCreateRoom).setOnClickListener {
            tvError.visibility = View.GONE
            val name = etName.text.toString().trim()
            if (name.isEmpty()) {
                showError("Please enter your name before creating a room.")
                return@setOnClickListener
            }
            val sigPort = etSigPort.text.toString().toIntOrNull() ?: VoiceCallService.DEFAULT_SIGNALING_PORT
            val udpPort = etUdpPort.text.toString().toIntOrNull() ?: VoiceCallService.DEFAULT_UDP_PORT
            runWithPermissions {
                sendServiceAction(VoiceCallService.ACTION_CREATE_ROOM) {
                    putExtra(VoiceCallService.EXTRA_NAME, name)
                    putExtra(VoiceCallService.EXTRA_SIGNALING_PORT, sigPort)
                    putExtra(VoiceCallService.EXTRA_UDP_PORT, udpPort)
                }
            }
        }

        findViewById<Button>(R.id.btnJoinRoom).setOnClickListener {
            tvError.visibility = View.GONE
            val name = etName.text.toString().trim()
            val hostIp = etHostIp.text.toString().trim()
            when {
                name.isEmpty() -> showError("Please enter your name before joining.")
                hostIp.isEmpty() -> showError("Please enter the host IP address.")
                else -> {
                    val sigPort = etSigPort.text.toString().toIntOrNull() ?: VoiceCallService.DEFAULT_SIGNALING_PORT
                    runWithPermissions {
                        sendServiceAction(VoiceCallService.ACTION_JOIN_ROOM) {
                            putExtra(VoiceCallService.EXTRA_NAME, name)
                            putExtra(VoiceCallService.EXTRA_HOST_IP, hostIp)
                            putExtra(VoiceCallService.EXTRA_SIGNALING_PORT, sigPort)
                        }
                    }
                }
            }
        }
    }

    private fun bindRoomActions() {
        findViewById<ImageButton>(R.id.btnToggleMute).setOnClickListener {
            sendServiceAction(VoiceCallService.ACTION_TOGGLE_MUTE)
        }
        findViewById<ImageButton>(R.id.btnLeave).setOnClickListener {
            sendServiceAction(VoiceCallService.ACTION_LEAVE_CALL)
        }
        findViewById<ImageButton>(R.id.btnCopyLocalIp).setOnClickListener {
            val s = VoiceCallService.currentState
            copyToClipboard("${s.localIp}:${s.signalingPort}")
        }
        findViewById<ImageButton>(R.id.btnCopyExternalIp).setOnClickListener {
            val s = VoiceCallService.currentState
            s.externalIp?.let { copyToClipboard("$it:${s.signalingPort}") }
        }
        findViewById<Button>(R.id.btnAllowJoin).setOnClickListener {
            VoiceCallService.currentState.pendingRequest?.let { req ->
                sendServiceAction(VoiceCallService.ACTION_ALLOW_JOIN) {
                    putExtra(VoiceCallService.EXTRA_REQUEST_ID, req.requestId)
                }
            }
        }
        findViewById<Button>(R.id.btnDenyJoin).setOnClickListener {
            VoiceCallService.currentState.pendingRequest?.let { req ->
                sendServiceAction(VoiceCallService.ACTION_DENY_JOIN) {
                    putExtra(VoiceCallService.EXTRA_REQUEST_ID, req.requestId)
                }
            }
        }
    }

    private fun updateRoomUi(state: CallUiState) {
        val statusColor = when {
            state.connectionStatus.contains("In Voice Call", ignoreCase = true) ->
                ContextCompat.getColor(this, R.color.status_green)
            state.connectionStatus.contains("fail", ignoreCase = true) ||
                state.connectionStatus.contains("disconnect", ignoreCase = true) ->
                ContextCompat.getColor(this, R.color.status_red)
            else -> ContextCompat.getColor(this, R.color.status_amber)
        }

        findViewById<TextView>(R.id.tvStatusPill).apply {
            text = "● ${state.connectionStatus}"
            setTextColor(statusColor)
        }
        findViewById<TextView>(R.id.tvRoomTitle).text =
            if (state.role == Role.HOST) "Your Voice Room" else "Connected Room"
        findViewById<TextView>(R.id.tvIdentity).text =
            "You: ${state.displayName} • MODE_IN_COMMUNICATION"

        findViewById<TextView>(R.id.tvMicEmoji).text = if (state.isMuted) "🔇" else "🎙️"
        findViewById<TextView>(R.id.tvPeerStatus).text = when {
            state.connectedPeerName != null -> "Speaking with ${state.connectedPeerName}"
            state.role == Role.HOST -> "Waiting for someone to join…"
            else -> "Waiting for host approval…"
        }

        findViewById<TextView>(R.id.tvLocalIp).text = "${state.localIp}:${state.signalingPort}"

        val extSection = findViewById<LinearLayout>(R.id.externalIpSection)
        if (state.role == Role.HOST) {
            extSection.visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvExternalIp).text =
                state.externalIp?.let { "$it:${state.signalingPort}" } ?: "Unavailable"
            findViewById<ImageButton>(R.id.btnCopyExternalIp).visibility =
                if (state.externalIp != null) View.VISIBLE else View.GONE
            findViewById<TextView>(R.id.tvUpnpStatus).text = "UPnP: ${state.upnpStatus}"
        } else {
            extSection.visibility = View.GONE
        }

        val tvStatusMsg = findViewById<TextView>(R.id.tvStatusMessage)
        if (state.statusMessage != null && state.pendingRequest == null) {
            tvStatusMsg.text = state.statusMessage
            tvStatusMsg.visibility = View.VISIBLE
        } else {
            tvStatusMsg.visibility = View.GONE
        }

        val joinCard = findViewById<LinearLayout>(R.id.joinRequestCard)
        val req = state.pendingRequest
        if (req != null) {
            joinCard.visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvJoinRequestBody).text =
                "${req.peerName} (${req.peerAddress}) wants to join your room"
        } else {
            joinCard.visibility = View.GONE
        }

        val btnMute = findViewById<ImageButton>(R.id.btnToggleMute)
        val tvMuteLabel = findViewById<TextView>(R.id.tvMuteLabel)
        btnMute.setImageResource(if (state.isMuted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        btnMute.setBackgroundResource(if (state.isMuted) R.drawable.bg_circle_red else R.drawable.bg_circle_surface)
        tvMuteLabel.text = if (state.isMuted) "Unmute" else "Mute"
    }

    private fun runWithPermissions(action: () -> Unit) {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) {
            action()
        } else {
            pendingPermissionAction = action
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (micGranted) {
                pendingPermissionAction?.invoke()
            } else {
                Toast.makeText(this, "Microphone permission is required", Toast.LENGTH_SHORT).show()
            }
            pendingPermissionAction = null
        }
    }

    private fun sendServiceAction(action: String, extras: Intent.() -> Unit = {}) {
        val intent = Intent(this, VoiceCallService::class.java).apply {
            this.action = action
            extras()
        }
        if (action == VoiceCallService.ACTION_CREATE_ROOM || action == VoiceCallService.ACTION_JOIN_ROOM) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun applySystemBarInsets(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("IP Address", text))
        Toast.makeText(this, "Copied $text", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_PERMISSIONS = 42
    }
}
