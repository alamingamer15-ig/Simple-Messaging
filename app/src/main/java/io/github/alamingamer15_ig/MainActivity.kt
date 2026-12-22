package io.github.alamingamer15_ig

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.alamingamer15_ig.model.CallUiState
import io.github.alamingamer15_ig.model.Role
import io.github.alamingamer15_ig.service.VoiceCallService
import io.github.alamingamer15_ig.ui.theme.P2PVoiceChatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            P2PVoiceChatTheme {
                val state by VoiceCallService.uiState.collectAsStateWithLifecycle()
                VoiceChatApp(state = state)
            }
        }
    }
}

@Composable
private fun VoiceChatApp(state: CallUiState) {
    val context = LocalContext.current
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            pendingAction?.invoke()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice chat", Toast.LENGTH_SHORT).show()
        }
        pendingAction = null
    }

    fun runWithPermissions(action: () -> Unit) {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) action() else {
            pendingAction = action
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    fun sendServiceAction(action: String, extras: Intent.() -> Unit = {}) {
        val intent = Intent(context, VoiceCallService::class.java).apply {
            this.action = action
            extras()
        }
        if (action == VoiceCallService.ACTION_CREATE_ROOM || action == VoiceCallService.ACTION_JOIN_ROOM) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            context.startService(intent)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        if (state.isInRoom) {
            ActiveRoomScreen(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                onToggleMute = { sendServiceAction(VoiceCallService.ACTION_TOGGLE_MUTE) },
                onAllowJoin = { reqId ->
                    sendServiceAction(VoiceCallService.ACTION_ALLOW_JOIN) {
                        putExtra(VoiceCallService.EXTRA_REQUEST_ID, reqId)
                    }
                },
                onDenyJoin = { reqId ->
                    sendServiceAction(VoiceCallService.ACTION_DENY_JOIN) {
                        putExtra(VoiceCallService.EXTRA_REQUEST_ID, reqId)
                    }
                },
                onLeave = { sendServiceAction(VoiceCallService.ACTION_LEAVE_CALL) }
            )
        } else {
            LobbyScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                onCreateRoom = { name, sigPort, udpPort ->
                    runWithPermissions {
                        sendServiceAction(VoiceCallService.ACTION_CREATE_ROOM) {
                            putExtra(VoiceCallService.EXTRA_NAME, name)
                            putExtra(VoiceCallService.EXTRA_SIGNALING_PORT, sigPort)
                            putExtra(VoiceCallService.EXTRA_UDP_PORT, udpPort)
                        }
                    }
                },
                onJoinRoom = { name, hostIp, sigPort ->
                    runWithPermissions {
                        sendServiceAction(VoiceCallService.ACTION_JOIN_ROOM) {
                            putExtra(VoiceCallService.EXTRA_NAME, name)
                            putExtra(VoiceCallService.EXTRA_HOST_IP, hostIp)
                            putExtra(VoiceCallService.EXTRA_SIGNALING_PORT, sigPort)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun LobbyScreen(
    modifier: Modifier = Modifier,
    onCreateRoom: (name: String, sigPort: Int, udpPort: Int) -> Unit,
    onJoinRoom: (name: String, hostIp: String, sigPort: Int) -> Unit
) {
    var displayName by rememberSaveable { mutableStateOf("") }
    var hostIp by rememberSaveable { mutableStateOf("") }
    var sigPortText by rememberSaveable { mutableStateOf(VoiceCallService.DEFAULT_SIGNALING_PORT.toString()) }
    var udpPortText by rememberSaveable { mutableStateOf(VoiceCallService.DEFAULT_UDP_PORT.toString()) }
    var showAdvancedPorts by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Studio mic emblem
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "🎙️", fontSize = 40.sp)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "P2P Voice Chat",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Direct IP-to-IP • UPnP • WebRTC UDP • No Password",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Identity Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Your Identity",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = {
                        displayName = it
                        errorText = null
                    },
                    label = { Text("Enter your name (required)") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Host Room Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Host a Room",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Maps ports automatically via UPnP and alerts you in the notification bar when someone joins.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        val name = displayName.trim()
                        if (name.isEmpty()) {
                            errorText = "Please enter your name before creating a room."
                            return@Button
                        }
                        val sigPort = sigPortText.toIntOrNull() ?: VoiceCallService.DEFAULT_SIGNALING_PORT
                        val udpPort = udpPortText.toIntOrNull() ?: VoiceCallService.DEFAULT_UDP_PORT
                        onCreateRoom(name, sigPort, udpPort)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Create Room")
                }
            }
        }

        // Join Room Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Join a Room",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = hostIp,
                    onValueChange = {
                        hostIp = it
                        errorText = null
                    },
                    label = { Text("Host IP address") },
                    leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        val name = displayName.trim()
                        val ip = hostIp.trim()
                        when {
                            name.isEmpty() -> errorText = "Please enter your name before joining."
                            ip.isEmpty() -> errorText = "Please enter the host IP address."
                            else -> {
                                val sigPort = sigPortText.toIntOrNull() ?: VoiceCallService.DEFAULT_SIGNALING_PORT
                                onJoinRoom(name, ip, sigPort)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Request to Join")
                }
            }
        }

        // Collapsible Port Settings
        TextButton(onClick = { showAdvancedPorts = !showAdvancedPorts }) {
            Text("Advanced Port Settings")
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (showAdvancedPorts) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null
            )
        }

        AnimatedVisibility(visible = showAdvancedPorts) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = sigPortText,
                    onValueChange = { sigPortText = it.filter(Char::isDigit) },
                    label = { Text("Signaling TCP") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = udpPortText,
                    onValueChange = { udpPortText = it.filter(Char::isDigit) },
                    label = { Text("WebRTC UDP") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (errorText != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f))
            ) {
                Text(
                    text = errorText!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun ActiveRoomScreen(
    state: CallUiState,
    modifier: Modifier = Modifier,
    onToggleMute: () -> Unit,
    onAllowJoin: (String) -> Unit,
    onDenyJoin: (String) -> Unit,
    onLeave: () -> Unit
) {
    val context = LocalContext.current
    val statusColor = when {
        state.connectionStatus.contains("In Voice Call", ignoreCase = true) -> Color(0xFF22C55E)
        state.connectionStatus.contains("fail", ignoreCase = true) ||
            state.connectionStatus.contains("disconnect", ignoreCase = true) -> MaterialTheme.colorScheme.error
        else -> Color(0xFFF59E0B)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header + Status Pill
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = statusColor.copy(alpha = 0.18f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.connectionStatus,
                        color = statusColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = if (state.role == Role.HOST) "Your Voice Room" else "Connected Room",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "You: ${state.displayName} • MODE_IN_COMMUNICATION",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Center Call Avatar + Details Card
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(
                        if (state.isMuted) MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(text = if (state.isMuted) "🔇" else "🎙️", fontSize = 52.sp)
            }

            Text(
                text = when {
                    state.connectedPeerName != null -> "Speaking with ${state.connectedPeerName}"
                    state.role == Role.HOST -> "Waiting for someone to join…"
                    else -> "Waiting for host approval…"
                },
                style = MaterialTheme.typography.titleMedium
            )

            // Network / UPnP info card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Local IP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${state.localIp}:${state.signalingPort}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        IconButton(onClick = {
                            copyToClipboard(context, "${state.localIp}:${state.signalingPort}")
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Local IP")
                        }
                    }

                    if (state.role == Role.HOST) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "External IP (UPnP)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = state.externalIp?.let { "$it:${state.signalingPort}" } ?: "Unavailable",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (state.externalIp != null) {
                                IconButton(onClick = {
                                    copyToClipboard(context, "${state.externalIp}:${state.signalingPort}")
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy External IP")
                                }
                            }
                        }
                        Text(
                            text = "UPnP: ${state.upnpStatus}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (state.statusMessage != null && state.pendingRequest == null) {
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Inline Join Request Card (in addition to heads-up notification prompt — NO overlay)
            if (state.pendingRequest != null) {
                val req = state.pendingRequest
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Join Request",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${req.peerName} (${req.peerAddress}) wants to join your room",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onAllowJoin(req.requestId) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Allow")
                            }
                            OutlinedButton(
                                onClick = { onDenyJoin(req.requestId) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Deny")
                            }
                        }
                    }
                }
            }
        }

        // Bottom Call Controls (mirrored in persistent notification bar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (state.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = if (state.isMuted) "Unmute" else "Mute",
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (state.isMuted) "Unmute" else "Mute",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(
                    onClick = onLeave,
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "Leave call",
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Leave",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("IP Address", text))
    Toast.makeText(context, "Copied $text", Toast.LENGTH_SHORT).show()
}
