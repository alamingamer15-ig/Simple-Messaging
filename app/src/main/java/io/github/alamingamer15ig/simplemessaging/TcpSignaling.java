package io.github.alamingamer15ig.simplemessaging;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Direct TCP room signaling. One host is authoritative; clients never connect
 * to one another directly. Messages are UTF-8 JSON objects terminated by LF.
 */
public final class TcpSignaling {
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int MAX_LINE_CHARS = 65536;
    private static final int MAX_PARTICIPANTS = 8;

    private TcpSignaling() {}

    public interface Listener {
        default void onStatus(String message) {}
        default void onJoinRequest(JoinRequest request) {}
        default void onRoomState(List<String> names) {}
        default void onJoined(String clientId, String hostName) {}
        default void onSignal(String fromClientId, JSONObject payload) {}
        default void onClosed(String reason) {}
    }

    public static final class JoinRequest {
        public final String id;
        public final String name;

        private JoinRequest(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static void post(Handler handler, Runnable action) {
        handler.post(action);
    }

    private static void send(BufferedWriter writer, JSONObject message) throws IOException {
        synchronized (writer) {
            writer.write(message.toString());
            writer.write('\n');
            writer.flush();
        }
    }

    private static JSONObject packet(String type) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("type", type);
        return object;
    }

    private static String readPacket(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        if (line != null && line.length() > MAX_LINE_CHARS) {
            throw new IOException("Signaling packet is too large.");
        }
        return line;
    }

    public static final class Server implements Closeable {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService workers = Executors.newCachedThreadPool();
        private final Listener listener;
        private final String hostName;
        private final String hostId = "host";
        private final ServerSocket serverSocket = new ServerSocket();
        private final Map<String, Peer> pending = new ConcurrentHashMap<>();
        private final Map<String, Peer> peers = new ConcurrentHashMap<>();
        private volatile boolean running;
        private volatile boolean closedCallbackSent;

        private Server(int port, String hostName, Listener listener) throws IOException {
            this.listener = listener;
            this.hostName = hostName;
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(port));
        }

        public static Server start(int port, String hostName, Listener listener) throws IOException {
            Server server = new Server(port, hostName, listener);
            server.running = true;
            server.workers.execute(server::acceptLoop);
            return server;
        }

        public String getHostId() { return hostId; }

        private void acceptLoop() {
            post(main, () -> listener.onStatus("Room is listening on port " + serverSocket.getLocalPort() + "."));
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    socket.setTcpNoDelay(true);
                    workers.execute(() -> handleSocket(socket));
                } catch (IOException error) {
                    if (running) closeWithReason("Listener stopped: " + error.getMessage());
                }
            }
        }

        private void handleSocket(Socket socket) {
            String id = UUID.randomUUID().toString();
            Peer peer = null;
            try {
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                peer = new Peer(id, socket, reader, writer);
                String first = readPacket(reader);
                if (first == null) return;
                JSONObject request = new JSONObject(first);
                if (!"join_request".equals(request.optString("type"))) {
                    throw new IOException("Expected a join request.");
                }
                String name = request.optString("name", "").trim();
                if (name.isEmpty() || name.length() > 32 || name.indexOf('\n') >= 0) {
                    sendError(writer, "Enter a name between 1 and 32 characters.");
                    return;
                }
                if (peers.size() + pending.size() >= MAX_PARTICIPANTS - 1) {
                    sendError(writer, "Room is full (8 participants maximum, including host).");
                    return;
                }
                if (name.equalsIgnoreCase(hostName) || containsName(name)) {
                    sendError(writer, "That name is already being used in this room.");
                    return;
                }
                peer.requestedName = name;
                pending.put(id, peer);
                AppLogger.info("TCP", "Join request received; awaiting host approval");
                JoinRequest joinRequest = new JoinRequest(id, name);
                post(main, () -> listener.onJoinRequest(joinRequest));
                while (running && !peer.finished) {
                    String line = readPacket(reader);
                    if (line == null) break;
                    JSONObject message = new JSONObject(line);
                    handlePeerPacket(peer, message);
                }
            } catch (JSONException | IOException error) {
                if (running) post(main, () -> listener.onStatus("Connection ended: " + error.getMessage()));
            } finally {
                if (peer != null) removePeer(peer);
                else closeQuietly(socket);
            }
        }

        private void handlePeerPacket(Peer peer, JSONObject message) throws IOException, JSONException {
            String type = message.optString("type");
            if ("leave".equals(type)) {
                peer.finished = true;
            } else if ("signal".equals(type)) {
                String target = message.optString("to");
                Peer destination = "host".equals(target) ? null : peers.get(target);
                if ("host".equals(target)) {
                    JSONObject payload = message.optJSONObject("payload");
                    if (payload != null) post(main, () -> listener.onSignal(peer.id, payload));
                } else if (destination != null) {
                    JSONObject forwarded = packet("signal");
                    forwarded.put("from", peer.id);
                    forwarded.put("payload", message.optJSONObject("payload"));
                    send(destination.writer, forwarded);
                }
            } else if ("ping".equals(type)) {
                send(peer.writer, packet("pong"));
            }
        }

        private boolean containsName(String name) {
            for (Peer peer : peers.values()) if (peer.name.equalsIgnoreCase(name)) return true;
            for (Peer peer : pending.values()) if (peer.name != null && peer.name.equalsIgnoreCase(name)) return true;
            return false;
        }

        public void approve(String requestId) {
            AppLogger.info("TCP", "Processing host approval");
            Peer peer = pending.remove(requestId);
            if (peer == null || !running) return;
            peer.name = peer.requestedName;
            peers.put(peer.id, peer);
            try {
                JSONObject result = packet("join_result");
                result.put("accepted", true);
                result.put("client_id", peer.id);
                result.put("host_name", hostName);
                send(peer.writer, result);
                broadcastRoomState();
            } catch (JSONException | IOException error) {
                removePeer(peer);
                post(main, () -> listener.onStatus("Could not approve participant: " + error.getMessage()));
            }
        }

        public void reject(String requestId, String reason) {
            Peer peer = pending.remove(requestId);
            if (peer == null) return;
            try {
                JSONObject result = packet("join_result");
                result.put("accepted", false);
                result.put("reason", reason == null ? "The host declined the request." : reason);
                send(peer.writer, result);
            } catch (JSONException | IOException ignored) {
            }
            peer.finished = true;
            closeQuietly(peer.socket);
        }

        private void sendError(BufferedWriter writer, String reason) {
            try {
                JSONObject error = packet("error");
                error.put("message", reason);
                send(writer, error);
            } catch (JSONException | IOException ignored) {}
        }

        private void broadcastRoomState() throws JSONException, IOException {
            JSONArray names = new JSONArray();
            names.put(hostName);
            for (Peer peer : peers.values()) names.put(peer.name);
            JSONObject state = packet("room_state");
            state.put("names", names);
            for (Peer peer : peers.values()) send(peer.writer, state);
            List<String> copy = new ArrayList<>();
            for (int i = 0; i < names.length(); i++) copy.add(names.optString(i));
            post(main, () -> listener.onRoomState(Collections.unmodifiableList(copy)));
        }

        private void removePeer(Peer peer) {
            pending.remove(peer.id);
            boolean wasMember = peers.remove(peer.id) != null;
            peer.finished = true;
            closeQuietly(peer.socket);
            if (wasMember && running) {
                try { broadcastRoomState(); } catch (JSONException | IOException ignored) {}
            }
        }

        public void sendSignal(String targetClientId, JSONObject payload) throws IOException, JSONException {
            Peer peer = peers.get(targetClientId);
            if (peer == null) throw new IOException("Participant is no longer connected.");
            JSONObject message = packet("signal");
            message.put("from", hostId);
            message.put("payload", payload);
            send(peer.writer, message);
        }

        private void closeWithReason(String reason) {
            close();
            if (!closedCallbackSent) {
                closedCallbackSent = true;
                post(main, () -> listener.onClosed(reason));
            }
        }

        @Override public void close() {
            if (!running && serverSocket.isClosed()) return;
            running = false;
            closeQuietly(serverSocket);
            for (Peer peer : pending.values()) closeQuietly(peer.socket);
            for (Peer peer : peers.values()) closeQuietly(peer.socket);
            pending.clear();
            peers.clear();
            workers.shutdownNow();
        }
    }

    private static final class Peer {
        final String id;
        final Socket socket;
        final BufferedReader reader;
        final BufferedWriter writer;
        volatile String name;
        volatile String requestedName;
        volatile boolean finished;

        Peer(String id, Socket socket, BufferedReader reader, BufferedWriter writer) {
            this.id = id;
            this.socket = socket;
            this.reader = reader;
            this.writer = writer;
        }
    }

    public static final class Client implements Closeable {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final Listener listener;
        private final String host;
        private final int port;
        private final String name;
        private volatile Socket socket;
        private volatile BufferedWriter writer;
        private volatile boolean closed;
        private volatile boolean joined;
        private volatile String clientId;

        private Client(String host, int port, String name, Listener listener) {
            this.host = host;
            this.port = port;
            this.name = name;
            this.listener = listener;
        }

        public static Client connect(String host, int port, String name, Listener listener) {
            Client client = new Client(host, port, name, listener);
            client.worker.execute(client::connectAndRead);
            return client;
        }

        private void connectAndRead() {
            try {
                post(main, () -> listener.onStatus("Connecting to " + host + ":" + port + "..."));
                socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                AppLogger.info("TCP", "Connected to host signaling endpoint");
                socket.setTcpNoDelay(true);
                writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                JSONObject request = packet("join_request");
                request.put("name", name);
                send(writer, request);
                String line;
                while (!closed && (line = readPacket(reader)) != null) {
                    JSONObject message = new JSONObject(line);
                    String type = message.optString("type");
                    if ("error".equals(type)) {
                        throw new IOException(message.optString("message", "The host rejected the connection."));
                    } else if ("join_result".equals(type)) {
                        if (!message.optBoolean("accepted")) {
                            throw new IOException(message.optString("reason", "The host declined the request."));
                        }
                        joined = true;
                        clientId = message.optString("client_id");
                        String hostName = message.optString("host_name");
                        post(main, () -> listener.onJoined(clientId, hostName));
                    } else if ("room_state".equals(type)) {
                        JSONArray array = message.optJSONArray("names");
                        List<String> names = new ArrayList<>();
                        if (array != null) for (int i = 0; i < array.length(); i++) names.add(array.optString(i));
                        post(main, () -> listener.onRoomState(Collections.unmodifiableList(names)));
                    } else if ("signal".equals(type)) {
                        JSONObject payload = message.optJSONObject("payload");
                        String from = message.optString("from");
                        if (payload != null) post(main, () -> listener.onSignal(from, payload));
                    } else if ("pong".equals(type)) {
                        // Keepalive response; no UI action required.
                    }
                }
                if (!closed) post(main, () -> listener.onClosed("The host disconnected."));
            } catch (IOException | JSONException error) {
                AppLogger.error("TCP", "Client signaling connection failed", error);
                if (!closed) post(main, () -> listener.onClosed(error.getMessage() == null ? "Connection failed." : error.getMessage()));
            } finally {
                closeQuietly(socket);
                worker.shutdown();
            }
        }

        public boolean isJoined() { return joined; }

        public void sendSignal(JSONObject payload) throws IOException, JSONException {
            if (!joined || writer == null) throw new IOException("Not connected to a room.");
            JSONObject message = packet("signal");
            message.put("to", "host");
            message.put("payload", payload);
            send(writer, message);
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            try {
                if (joined && writer != null) send(writer, packet("leave"));
            } catch (IOException | JSONException ignored) {}
            closeQuietly(socket);
            worker.shutdownNow();
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try { closeable.close(); } catch (IOException ignored) {}
    }
}
