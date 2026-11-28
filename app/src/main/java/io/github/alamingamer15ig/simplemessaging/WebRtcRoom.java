package io.github.alamingamer15ig.simplemessaging;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Audio + text WebRTC room transport. The host is the hub: clients connect
 * only to the host, and the host relays chat DataChannel messages.
 *
 * No STUN/TURN servers are configured. This supports networks where the
 * peers' UDP host candidates are mutually reachable (typically the same LAN).
 */
public final class WebRtcRoom {
    private static final String TAG = "WebRtcRoom";
    private static final String AUDIO_TRACK_ID = "simple-messaging-audio";
    private static final String DATA_LABEL = "simple-messaging-chat";

    public interface Signaler {
        void send(String peerId, JSONObject packet) throws Exception;
    }

    public interface Listener {
        void onState(String state);
        void onChat(String fromId, String message);
        void onError(String message);
    }

    private final Context context;
    private final Listener listener;
    private final Signaler signaler;
    private final boolean host;
    private final PeerConnectionFactory factory;
    private final AudioSource audioSource;
    private final Map<String, PeerLink> links = new ConcurrentHashMap<>();
    private volatile boolean closed;
    private PeerLink clientLink;
    private final long nativeSession;
    // Serialize PeerConnection operations away from Android's UI thread.
    // libwebrtc also owns its internal network, worker and signaling threads.
    private final ExecutorService rtcExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "simple-messaging-rtc");
        thread.setPriority(Thread.NORM_PRIORITY);
        return thread;
    });

    private WebRtcRoom(Context context, boolean host, Signaler signaler, Listener listener) {
        this.context = context.getApplicationContext();
        this.host = host;
        this.signaler = signaler;
        this.listener = listener;
        AppLogger.info("RTC", host ? "Creating host WebRTC room" : "Creating client WebRTC room");
        nativeSession = nativeCreateSession(host);
        if (nativeSession == 0) throw new IllegalStateException("Could not create native RTC session.");

        PeerConnectionFactory.InitializationOptions options =
                PeerConnectionFactory.InitializationOptions.builder(this.context)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions();
        PeerConnectionFactory.initialize(options);
        PeerConnectionFactory.Options factoryOptions = new PeerConnectionFactory.Options();
        factory = PeerConnectionFactory.builder()
                .setOptions(factoryOptions)
                .createPeerConnectionFactory();

        audioSource = factory.createAudioSource(new MediaConstraints());
    }

    public static WebRtcRoom createHost(Context context, Signaler signaler, Listener listener) {
        return new WebRtcRoom(context, true, signaler, listener);
    }

    public static WebRtcRoom createClient(Context context, Signaler signaler, Listener listener) {
        return new WebRtcRoom(context, false, signaler, listener);
    }

    private native long nativeCreateSession(boolean host);
    private native boolean nativeRegisterPeer(long session, String peerId);
    private native void nativeRemovePeer(long session, String peerId);
    private native boolean nativeAcceptSignal(long session, String peerId, String type, String payload);
    private native boolean nativeShouldRelay(long session, String fromId, String toId);
    private native void nativeSetRtcMuted(long session, boolean muted);
    private native void nativeCloseSession(long session);

    /** Client starts one offer after the TCP host has approved its join. */
    public void connectToHost() {
        executeRtc(this::connectToHostInternal);
    }

    private void connectToHostInternal() {
        if (host || closed || clientLink != null) return;
        if (!nativeRegisterPeer(nativeSession, "host")) {
            listener.onError("Native RTC rejected host peer.");
            return;
        }
        try {
            PeerLink link = new PeerLink("host", true);
            clientLink = link;
            links.put("host", link);
            link.createOffer();
        } catch (RuntimeException error) {
            nativeRemovePeer(nativeSession, "host");
            listener.onError("Could not start WebRTC connection: " + error.getMessage());
        }
    }

    /** Queue signaling packets so peer creation and SDP/ICE changes are serialized. */
    public void handleSignal(String fromId, JSONObject payload) {
        if (fromId == null || fromId.isEmpty() || payload == null) return;
        executeRtc(() -> handleSignalInternal(fromId, payload));
    }

    private void handleSignalInternal(String fromId, JSONObject payload) {
        if (closed) return;
        String type = payload.optString("type");
        if (!nativeAcceptSignal(nativeSession, fromId, type, payload.toString())) {
            listener.onError("Native RTC rejected an invalid or unexpected signal.");
            return;
        }
        PeerLink link = null;
        try {
            if (host && ("offer".equals(type) || "ice".equals(type))) {
                link = links.get(fromId);
                if (link == null) {
                    link = new PeerLink(fromId, false);
                    links.put(fromId, link);
                }
                if ("offer".equals(type)) link.setRemoteDescription(payload);
                else link.addIce(payload);
            } else {
                link = host ? links.get(fromId) : clientLink;
                if (link == null) {
                    listener.onError("Received WebRTC signaling before peer setup.");
                    return;
                }
                if ("answer".equals(type)) link.setRemoteDescription(payload);
                else if ("ice".equals(type)) link.addIce(payload);
            }
        } catch (RuntimeException error) {
            if (link != null) {
                links.remove(fromId, link);
                if (clientLink == link) clientLink = null;
                try { link.close(); } catch (RuntimeException ignored) {}
            }
            nativeRemovePeer(nativeSession, fromId);
            listener.onError("WebRTC peer setup failed for " + fromId + ": " + error.getMessage());
        }
    }

    public void sendChat(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String clean = message.trim();
        executeRtc(() -> sendChatInternal(clean));
    }

    private void sendChatInternal(String clean) {
        if (closed) return;
        if (host) {
            for (PeerLink link : links.values()) {
                if (link.dataChannel != null) link.sendData(clean);
            }
            listener.onChat("You", clean);
        } else if (clientLink != null && clientLink.dataChannel != null) {
            clientLink.sendData(clean);
            listener.onChat("You", clean);
        } else {
            listener.onError("Chat channel is not connected yet.");
        }
    }

    private void relayChat(String fromId, String message) {
        executeRtc(() -> {
            if (!host || closed) return;
            for (Map.Entry<String, PeerLink> entry : links.entrySet()) {
                if (nativeShouldRelay(nativeSession, fromId, entry.getKey())) {
                    entry.getValue().sendData(message);
                }
            }
            listener.onChat(fromId, message);
        });
    }

    private void executeRtc(Runnable operation) {
        if (closed) return;
        try {
            rtcExecutor.execute(() -> {
                if (!closed) {
                    try {
                        operation.run();
                    } catch (RuntimeException error) {
                        AppLogger.error("RTC", "RTC worker error", error);
                        listener.onError("RTC worker error: " + error.getMessage());
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Room is already shutting down.
        }
    }

    private JSONObject signal(String type) throws JSONException {
        JSONObject packet = new JSONObject();
        packet.put("type", type);
        return packet;
    }

    private void emit(String peerId, JSONObject packet) {
        try { signaler.send(peerId, packet); }
        catch (Exception error) { AppLogger.error("RTC", "Could not send signaling packet", error); listener.onError("Signaling failed: " + error.getMessage()); }
    }

    private final class PeerLink {
        final String id;
        final PeerConnection pc;
        final AudioTrack localAudioTrack;
        volatile DataChannel dataChannel;
        volatile boolean gotRemoteDataChannel;
        volatile boolean linkClosed;

        PeerLink(String id, boolean createDataChannel) {
            this.id = id;
            PeerConnection.RTCConfiguration config =
                    new PeerConnection.RTCConfiguration(Collections.emptyList());
            config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            config.portAllocatorMinPort = 40000;
            config.portAllocatorMaxPort = 40031;
            PeerConnection created;
            try {
                created = factory.createPeerConnection(config, new PeerConnection.Observer() {
                @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
                @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
                    AppLogger.info("RTC", "Peer " + id + " ICE state: " + state.name());
                    listener.onState("WebRTC " + id + ": " + state.name());
                    if (state == PeerConnection.IceConnectionState.FAILED ||
                            state == PeerConnection.IceConnectionState.CLOSED) {
                        executeRtc(() -> {
                            if (host && links.remove(id) != null) {
                                nativeRemovePeer(nativeSession, id);
                            }
                        });
                    }
                }
                @Override public void onIceConnectionReceivingChange(boolean receiving) {}
                @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
                @Override public void onIceCandidate(IceCandidate candidate) {
                    try {
                        JSONObject packet = signal("ice");
                        packet.put("sdp_mid", candidate.sdpMid);
                        packet.put("sdp_mline_index", candidate.sdpMLineIndex);
                        packet.put("candidate", candidate.sdp);
                        emit(id, packet);
                    } catch (JSONException error) { listener.onError(error.getMessage()); }
                }
                @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
                @Override public void onAddStream(org.webrtc.MediaStream stream) {}
                @Override public void onRemoveStream(org.webrtc.MediaStream stream) {}
                @Override public void onDataChannel(DataChannel channel) {
                    attachDataChannel(channel);
                }
                @Override public void onRenegotiationNeeded() {}
                @Override public void onAddTrack(RtpReceiver receiver, org.webrtc.MediaStream[] streams) {}
                @Override public void onTrack(org.webrtc.RtpTransceiver transceiver) {}
                });
            } catch (RuntimeException error) {
                throw new IllegalStateException("WebRTC peer creation failed for " + id + ": " + error.getMessage(), error);
            }
            if (created == null) {
                throw new IllegalStateException("Could not create a WebRTC peer connection for " + id + ".");
            }
            pc = created;
            AudioTrack track;
            try {
                track = factory.createAudioTrack(AUDIO_TRACK_ID + "-" + id, audioSource);
                if (track == null) throw new IllegalStateException("Could not create local audio track.");
                track.setEnabled(true);
                pc.addTrack(track, Collections.singletonList("simple-messaging-stream"));
                if (createDataChannel) {
                    DataChannel.Init init = new DataChannel.Init();
                    init.ordered = true;
                    attachDataChannel(pc.createDataChannel(DATA_LABEL, init));
                }
            } catch (RuntimeException error) {
                try { pc.close(); } catch (RuntimeException ignored) {}
                try { pc.dispose(); } catch (RuntimeException ignored) {}
                throw new IllegalStateException("Could not initialize WebRTC media for " + id + ": " + error.getMessage(), error);
            }
            localAudioTrack = track;
        }

        void attachDataChannel(DataChannel channel) {
            if (channel == null) return;
            dataChannel = channel;
            channel.registerObserver(new DataChannel.Observer() {
                @Override public void onBufferedAmountChange(long previousAmount) {}
                @Override public void onStateChange() {
                    listener.onState("Chat channel " + id + ": " + channel.state().name());
                }
                @Override public void onMessage(DataChannel.Buffer buffer) {
                    if (buffer.binary) return;
                    ByteBuffer data = buffer.data.slice();
                    byte[] bytes = new byte[data.remaining()];
                    data.get(bytes);
                    String message = new String(bytes, StandardCharsets.UTF_8);
                    if (host) relayChat(id, message);
                    else listener.onChat(id, message);
                }
            });
        }

        void sendData(String message) {
            DataChannel channel = dataChannel;
            if (channel == null || channel.state() != DataChannel.State.OPEN) return;
            ByteBuffer data = ByteBuffer.wrap(message.getBytes(StandardCharsets.UTF_8));
            channel.send(new DataChannel.Buffer(data, false));
        }

        void createOffer() {
            pc.createOffer(new SdpObserver() {
                @Override public void onCreateSuccess(SessionDescription description) {
                    pc.setLocalDescription(new SdpObserver() {
                        @Override public void onSetSuccess() {
                            try {
                                JSONObject packet = signal("offer");
                                packet.put("sdp", description.description);
                                emit(id, packet);
                            } catch (JSONException error) { listener.onError(error.getMessage()); }
                        }
                        @Override public void onSetFailure(String error) { listener.onError(error); }
                        @Override public void onCreateSuccess(SessionDescription s) {}
                        @Override public void onCreateFailure(String error) {}
                    }, description);
                }
                @Override public void onSetSuccess() {}
                @Override public void onCreateFailure(String error) { listener.onError(error); }
                @Override public void onSetFailure(String error) { listener.onError(error); }
            }, new MediaConstraints());
        }

        void setRemoteDescription(JSONObject packet) {
            String type = packet.optString("type");
            String sdp = packet.optString("sdp");
            SessionDescription.Type sdpType = "offer".equals(type)
                    ? SessionDescription.Type.OFFER : SessionDescription.Type.ANSWER;
            pc.setRemoteDescription(new SdpObserver() {
                @Override public void onSetSuccess() {
                    remoteDescriptionSet = true;
                    for (IceCandidate ice : pendingIce) pc.addIceCandidate(ice);
                    pendingIce.clear();
                    if (sdpType == SessionDescription.Type.OFFER) createAnswer();
                }
                @Override public void onSetFailure(String error) { listener.onError(error); }
                @Override public void onCreateSuccess(SessionDescription s) {}
                @Override public void onCreateFailure(String error) {}
            }, new SessionDescription(sdpType, sdp));
        }

        void createAnswer() {
            pc.createAnswer(new SdpObserver() {
                @Override public void onCreateSuccess(SessionDescription description) {
                    pc.setLocalDescription(new SdpObserver() {
                        @Override public void onSetSuccess() {
                            try {
                                JSONObject packet = signal("answer");
                                packet.put("sdp", description.description);
                                emit(id, packet);
                            } catch (JSONException error) { listener.onError(error.getMessage()); }
                        }
                        @Override public void onSetFailure(String error) { listener.onError(error); }
                        @Override public void onCreateSuccess(SessionDescription s) {}
                        @Override public void onCreateFailure(String error) {}
                    }, description);
                }
                @Override public void onSetSuccess() {}
                @Override public void onCreateFailure(String error) { listener.onError(error); }
                @Override public void onSetFailure(String error) { listener.onError(error); }
            }, new MediaConstraints());
        }

        final java.util.List<IceCandidate> pendingIce = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean remoteDescriptionSet;

        void addIce(JSONObject packet) {
            String mid = packet.optString("sdp_mid", null);
            int line = packet.optInt("sdp_mline_index", 0);
            String candidate = packet.optString("candidate", "");
            if (!candidate.isEmpty()) {
                IceCandidate ice = new IceCandidate(mid, line, candidate);
                if (remoteDescriptionSet) pc.addIceCandidate(ice); else pendingIce.add(ice);
            }
        }

        void close() {
            if (linkClosed) return;
            linkClosed = true;
            nativeRemovePeer(nativeSession, id);
            if (dataChannel != null) {
                dataChannel.unregisterObserver();
                dataChannel.close();
                dataChannel.dispose();
                dataChannel = null;
            }
            try { localAudioTrack.dispose(); } catch (RuntimeException ignored) {}
            try { pc.close(); } catch (RuntimeException ignored) {}
            try { pc.dispose(); } catch (RuntimeException ignored) {}
        }
    }

    public void setMuted(boolean muted) {
        executeRtc(() -> {
            nativeSetRtcMuted(nativeSession, muted);
            for (PeerLink link : links.values()) {
                if (!link.linkClosed) {
                    try { link.localAudioTrack.setEnabled(!muted); }
                    catch (RuntimeException error) {
                        listener.onError("Could not update microphone state for " + link.id + ": " + error.getMessage());
                    }
                }
            }
        });
    }

    public void close() {
        if (closed) return;
        AppLogger.info("RTC", "WebRTC room close requested");
        closed = true;
        try {
            rtcExecutor.execute(() -> {
                for (PeerLink link : links.values()) {
                    try { link.close(); } catch (RuntimeException ignored) {}
                }
                links.clear();
                try { audioSource.dispose(); } catch (RuntimeException ignored) {}
                try { factory.dispose(); } catch (RuntimeException ignored) {}
                nativeCloseSession(nativeSession);
                rtcExecutor.shutdown();
            });
        } catch (RejectedExecutionException ignored) {
            rtcExecutor.shutdown();
        }
    }
}
