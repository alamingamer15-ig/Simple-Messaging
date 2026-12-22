package io.github.alamingamer15_ig.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Direct IP-to-IP JSON line signaling channel (no central server, no room password).
 * Handles JOIN_REQUEST / ALLOW / DENY + WebRTC SDP Offer/Answer + ICE candidates.
 */
interface SignalingListener {
    fun onJoinRequest(requestId: String, peerName: String, peerAddress: String) {}
    fun onJoinAccepted(hostName: String) {}
    fun onJoinDenied(reason: String) {}
    fun onOffer(sdp: String) {}
    fun onAnswer(sdp: String) {}
    fun onIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {}
    fun onPeerDisconnected() {}
    fun onError(message: String) {}
}

class SignalingServer(
    private val port: Int,
    private val hostName: String,
    private val scope: CoroutineScope,
    private val listener: SignalingListener
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val pendingSockets = ConcurrentHashMap<String, ClientConnection>()
    @Volatile
    private var activeConnection: ClientConnection? = null

    fun start() {
        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                serverSocket = ServerSocket(port).apply { reuseAddress = true }
                while (serverSocket?.isClosed == false) {
                    val socket = serverSocket?.accept() ?: break
                    val conn = ClientConnection(socket)
                    val requestId = UUID.randomUUID().toString()
                    pendingSockets[requestId] = conn
                    launch { readLoop(requestId, conn) }
                }
            } catch (e: Exception) {
                if (serverSocket?.isClosed == false) {
                    listener.onError("Signaling server error: ${e.localizedMessage}")
                }
            }
        }
    }

    private fun readLoop(requestId: String, conn: ClientConnection) {
        try {
            var line: String?
            while (conn.reader.readLine().also { line = it } != null) {
                val json = JSONObject(line ?: continue)
                when (json.optString("type")) {
                    "JOIN_REQUEST" -> {
                        val name = json.optString("name", "Guest")
                        val addr = conn.socket.inetAddress?.hostAddress ?: "unknown"
                        listener.onJoinRequest(requestId, name, addr)
                    }
                    "OFFER" -> listener.onOffer(json.getString("sdp"))
                    "ANSWER" -> listener.onAnswer(json.getString("sdp"))
                    "ICE" -> listener.onIceCandidate(
                        json.getString("sdpMid"),
                        json.getInt("sdpMLineIndex"),
                        json.getString("candidate")
                    )
                    "LEAVE" -> {
                        listener.onPeerDisconnected()
                        break
                    }
                }
            }
        } catch (_: Exception) {
            if (activeConnection === conn) {
                listener.onPeerDisconnected()
            }
        } finally {
            pendingSockets.remove(requestId)
            if (activeConnection === conn) {
                activeConnection = null
            }
            conn.close()
        }
    }

    fun approveJoin(requestId: String) {
        val conn = pendingSockets.remove(requestId) ?: return
        activeConnection?.close()
        activeConnection = conn
        sendJson(conn, JSONObject().apply {
            put("type", "JOIN_ACCEPTED")
            put("hostName", hostName)
        })
    }

    fun denyJoin(requestId: String, reason: String = "Host declined your request") {
        val conn = pendingSockets.remove(requestId) ?: return
        sendJson(conn, JSONObject().apply {
            put("type", "JOIN_DENIED")
            put("reason", reason)
        })
        scope.launch(Dispatchers.IO) { conn.close() }
    }

    fun sendOffer(sdp: String) = activeConnection?.let {
        sendJson(it, JSONObject().apply {
            put("type", "OFFER")
            put("sdp", sdp)
        })
    }

    fun sendAnswer(sdp: String) = activeConnection?.let {
        sendJson(it, JSONObject().apply {
            put("type", "ANSWER")
            put("sdp", sdp)
        })
    }

    fun sendIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) = activeConnection?.let {
        sendJson(it, JSONObject().apply {
            put("type", "ICE")
            put("sdpMid", sdpMid)
            put("sdpMLineIndex", sdpMLineIndex)
            put("candidate", candidate)
        })
    }

    fun sendLeave() = activeConnection?.let {
        sendJson(it, JSONObject().apply { put("type", "LEAVE") })
    }

    fun stop() {
        acceptJob?.cancel()
        pendingSockets.values.forEach { it.close() }
        pendingSockets.clear()
        activeConnection?.close()
        activeConnection = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun sendJson(conn: ClientConnection, json: JSONObject) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                synchronized(conn.writer) {
                    conn.writer.write(json.toString())
                    conn.writer.newLine()
                    conn.writer.flush()
                }
            }
        }
    }

    private class ClientConnection(val socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        fun close() {
            runCatching { socket.close() }
        }
    }
}

class SignalingClient(
    private val hostIp: String,
    private val port: Int,
    private val myName: String,
    private val scope: CoroutineScope,
    private val listener: SignalingListener
) {
    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    private var readJob: Job? = null

    fun connect() {
        readJob = scope.launch(Dispatchers.IO) {
            try {
                val s = Socket(hostIp, port)
                socket = s
                writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))

                // Send join request with display name (no password required)
                sendJson(JSONObject().apply {
                    put("type", "JOIN_REQUEST")
                    put("name", myName)
                })

                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val json = JSONObject(line ?: continue)
                    when (json.optString("type")) {
                        "JOIN_ACCEPTED" -> listener.onJoinAccepted(json.optString("hostName", "Host"))
                        "JOIN_DENIED" -> {
                            listener.onJoinDenied(json.optString("reason", "Denied"))
                            break
                        }
                        "OFFER" -> listener.onOffer(json.getString("sdp"))
                        "ANSWER" -> listener.onAnswer(json.getString("sdp"))
                        "ICE" -> listener.onIceCandidate(
                            json.getString("sdpMid"),
                            json.getInt("sdpMLineIndex"),
                            json.getString("candidate")
                        )
                        "LEAVE" -> {
                            listener.onPeerDisconnected()
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                if (socket?.isClosed == false || socket == null) {
                    listener.onError("Could not reach host $hostIp:$port (${e.localizedMessage})")
                }
            } finally {
                close()
            }
        }
    }

    fun sendAnswer(sdp: String) = sendJson(JSONObject().apply {
        put("type", "ANSWER")
        put("sdp", sdp)
    })

    fun sendIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) = sendJson(JSONObject().apply {
        put("type", "ICE")
        put("sdpMid", sdpMid)
        put("sdpMLineIndex", sdpMLineIndex)
        put("candidate", candidate)
    })

    fun sendLeave() = sendJson(JSONObject().apply { put("type", "LEAVE") })

    fun close() {
        readJob?.cancel()
        runCatching { socket?.close() }
        socket = null
        writer = null
    }

    private fun sendJson(json: JSONObject) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val w = writer ?: return@launch
                synchronized(w) {
                    w.write(json.toString())
                    w.newLine()
                    w.flush()
                }
            }
        }
    }
}
