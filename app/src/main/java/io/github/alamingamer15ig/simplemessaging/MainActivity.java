package io.github.alamingamer15ig.simplemessaging;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.List;

public class MainActivity extends Activity {
    static { System.loadLibrary("simplemessaging"); }

    private View menuScreen, joinScreen, createScreen, roomScreen;
    private EditText joinName, joinIp, joinPort, createName, createPort, messageInput;
    private Switch joinAge, createAge;
    private TextView messageLog, roomStatus, participantList;
    private TcpSignaling.Server server;
    private TcpSignaling.Client client;
    private WebRtcRoom mediaRoom;
    private AudioManagerController audioController;
    private boolean muted = false;
    private boolean speakerEnabled = false;
    private boolean leavingRoom = false;
    private volatile int hostedPort = 0;
    private native boolean nativeUpnpMapTcp(int port);
    private native void nativeUpnpUnmapTcp(int port);
    private native boolean nativeUpnpMapUdpRange(int first, int last);
    private native void nativeUpnpUnmapUdpRange(int first, int last);
    private static final int WEBRTC_MIN_PORT = 40000;
    private static final int WEBRTC_MAX_PORT = 40031;
    private static final int REQUEST_OVERLAY_PERMISSION = 703;

    private final CallAudioState.Listener callAudioListener = new CallAudioState.Listener() {
        @Override public void onMutedChanged(boolean value) {
            runOnUiThread(() -> applyMutedState(value));
        }
        @Override public void onEndRequested() {
            runOnUiThread(() -> leaveRoom());
        }
    };

    private native boolean nativeValidateEndpoint(String ip, int port);
    private native void nativeSetLogPath(String path);\n    private native void nativeSetLogPath(String path);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppLogger.initialize(this);
        String logPath = AppLogger.getLogPath();
        if (logPath != null) nativeSetLogPath(logPath);
        AppLogger.info("APP", "Application started");
        setContentView(R.layout.activity_main);
        bindViews();
        audioController = new AudioManagerController(this);
        CallAudioState.addListener(callAudioListener);
        show(menuScreen);
        findViewById(R.id.open_join).setOnClickListener(v -> show(joinScreen));
        findViewById(R.id.open_create).setOnClickListener(v -> show(createScreen));
        findViewById(R.id.join_cancel).setOnClickListener(v -> { joinAge.setChecked(false); show(menuScreen); });
        findViewById(R.id.create_cancel).setOnClickListener(v -> { createAge.setChecked(false); show(menuScreen); });
        findViewById(R.id.join_submit).setOnClickListener(v -> joinRoom());
        findViewById(R.id.create_submit).setOnClickListener(v -> createRoom());
        findViewById(R.id.leave_room).setOnClickListener(v -> leaveRoom());
        findViewById(R.id.mute_button).setOnClickListener(v -> toggleMute());
        findViewById(R.id.speaker_button).setOnClickListener(v -> toggleSpeaker());
        findViewById(R.id.send_button).setOnClickListener(v -> sendLocalMessage());
    }

    private void bindViews() {
        menuScreen=findViewById(R.id.menu_screen); joinScreen=findViewById(R.id.join_screen);
        createScreen=findViewById(R.id.create_screen); roomScreen=findViewById(R.id.room_screen);
        joinName=findViewById(R.id.join_name); joinIp=findViewById(R.id.join_ip); joinPort=findViewById(R.id.join_port);
        createName=findViewById(R.id.create_name); createPort=findViewById(R.id.create_port);
        joinAge=findViewById(R.id.join_age); createAge=findViewById(R.id.create_age);
        messageLog=findViewById(R.id.message_log); messageInput=findViewById(R.id.message_input);
        roomStatus=findViewById(R.id.room_status); participantList=findViewById(R.id.participant_list);
        joinAge.setOnCheckedChangeListener((b,c)->findViewById(R.id.join_submit).setEnabled(c));
        createAge.setOnCheckedChangeListener((b,c)->findViewById(R.id.create_submit).setEnabled(c));
    }

    private void show(View target) {
        menuScreen.setVisibility(target==menuScreen?View.VISIBLE:View.GONE);
        joinScreen.setVisibility(target==joinScreen?View.VISIBLE:View.GONE);
        createScreen.setVisibility(target==createScreen?View.VISIBLE:View.GONE);
        roomScreen.setVisibility(target==roomScreen?View.VISIBLE:View.GONE);
    }

    private int port(EditText field) {
        try { int p=Integer.parseInt(field.getText().toString().trim()); return p>=1&&p<=65535?p:-1; }
        catch(NumberFormatException e) { return -1; }
    }

    private void joinRoom() {
        AppLogger.info("ROOM", "Join requested");\n        AppLogger.info("ROOM", "Join requested");
        String name=joinName.getText().toString().trim(), ip=joinIp.getText().toString().trim();
        int p=port(joinPort);
        if(!joinAge.isChecked()) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 701);
            toast("Allow microphone access, then press Join again.");
            return;
        }
        if(name.isEmpty() || name.length()>32 || p<1 || !nativeValidateEndpoint(ip,p)) {
            toast("Enter a name (max 32 characters), IP address, and valid port.");
            return;
        }
        findViewById(R.id.join_submit).setEnabled(false);
        client = TcpSignaling.Client.connect(ip,p,name,new TcpSignaling.Listener() {
            @Override public void onStatus(String message) { runOnUiThread(() -> roomStatus.setText(message)); }
            @Override public void onJoined(String clientId, String hostName) {
                runOnUiThread(() -> {
                    audioController.start();
                    CallAudioState.setMuted(false);
                    show(roomScreen);
                    roomStatus.setText("Connected to " + hostName + ". Starting WebRTC...");
                    messageLog.setText("Connected. Starting encrypted WebRTC media...");
                    mediaRoom = WebRtcRoom.createClient(MainActivity.this,
                        (peerId, packet) -> { if (client != null) client.sendSignal(packet); },
                        new WebRtcRoom.Listener() {
                            @Override public void onState(String state) { runOnUiThread(() -> roomStatus.setText(state)); }
                            @Override public void onChat(String from, String message) { runOnUiThread(() -> messageLog.append("\n" + ("You".equals(from) ? "You" : from) + ": " + message)); }
                            @Override public void onError(String error) { runOnUiThread(() -> toast(error)); }
                        });
                    mediaRoom.setMuted(muted);
                    startCallOverlayService();
                    mediaRoom.connectToHost();
                });
            }
            @Override public void onRoomState(List<String> names) { runOnUiThread(() -> updateParticipants(names)); }
            @Override public void onSignal(String fromClientId, org.json.JSONObject payload) {
                WebRtcRoom room = mediaRoom;
                if (room != null) room.handleSignal(fromClientId, payload);
            }
            @Override public void onClosed(String reason) {
                runOnUiThread(() -> {
                    if (!leavingRoom) {
                        client = null;
                        closeMediaRoom();
                        show(menuScreen);
                        toast(reason);
                    }
                    findViewById(R.id.join_submit).setEnabled(joinAge.isChecked());
                });
            }
        });
        roomStatus.setText("Connecting...");
        show(roomScreen);
    }

    private void createRoom() {
        AppLogger.info("ROOM", "Host room requested");\n        AppLogger.info("ROOM", "Host room requested");
        String name=createName.getText().toString().trim();
        int p=port(createPort);
        if(!createAge.isChecked()) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 702);
            toast("Allow microphone access, then press Create again.");
            return;
        }
        if(name.isEmpty() || name.length()>32 || p<1) {
            toast("Enter a name (max 32 characters) and valid port.");
            return;
        }
        try {
            server = TcpSignaling.Server.start(p,name,new TcpSignaling.Listener() {
                @Override public void onStatus(String message) { runOnUiThread(() -> roomStatus.setText(message)); }
                @Override public void onJoinRequest(TcpSignaling.JoinRequest request) { runOnUiThread(() -> askHostApproval(request)); }
                @Override public void onRoomState(List<String> names) { runOnUiThread(() -> updateParticipants(names)); }
                @Override public void onSignal(String fromClientId, org.json.JSONObject payload) {
                    WebRtcRoom room = mediaRoom;
                    if (room != null) room.handleSignal(fromClientId, payload);
                }
                @Override public void onClosed(String reason) {
                    runOnUiThread(() -> {
                        if (!leavingRoom) {
                            server = null;
                            closeMediaRoom();
                            show(menuScreen);
                            toast(reason);
                        }
                    });
                }
            });
            hostedPort = p;
            AppLogger.info("TCP", "Host listener started on port " + p);
            startUpnpMapping(p);
            audioController.start();
            CallAudioState.setMuted(false);
            mediaRoom = WebRtcRoom.createHost(this,
                (peerId, packet) -> { if (server != null) server.sendSignal(peerId, packet); },
                new WebRtcRoom.Listener() {
                    @Override public void onState(String state) { runOnUiThread(() -> roomStatus.setText(state)); }
                    @Override public void onChat(String from, String message) { runOnUiThread(() -> messageLog.append("\n" + ("You".equals(from) ? "You" : from) + ": " + message)); }
                    @Override public void onError(String error) { runOnUiThread(() -> toast(error)); }
                });
            mediaRoom.setMuted(muted);
            startCallOverlayService();
            show(roomScreen);
            roomStatus.setText("Room hosted. Waiting for participants...");
            messageLog.setText("Room created. Incoming participants require your approval.");
            updateParticipants(java.util.Collections.singletonList(name));
        } catch (IOException error) {
            closeMediaRoom();
            if (server != null) { server.close(); server = null; }
            AppLogger.error("ROOM", "Room creation failed", error);\n            AppLogger.error("ROOM", "Room creation failed", error);
            toast("Could not host on that port: " + error.getMessage());
        } catch (RuntimeException error) {
            closeMediaRoom();
            if (server != null) { server.close(); server = null; }
            AppLogger.error("RTC", "Voice initialization failed", error);\n            AppLogger.error("RTC", "Voice initialization failed", error);
            toast("Could not initialize voice: " + error.getMessage());
        }
    }

    private boolean runUpnpWithMulticastLock(int port, boolean add) {
        android.net.wifi.WifiManager wifi = (android.net.wifi.WifiManager)
                getApplicationContext().getSystemService(WIFI_SERVICE);
        android.net.wifi.WifiManager.MulticastLock lock = null;
        try {
            if (wifi != null) {
                lock = wifi.createMulticastLock("SimpleMessaging-UPnP-SSDP");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            if (add) {
                if (!nativeUpnpMapTcp(port)) return false;
                if (!nativeUpnpMapUdpRange(WEBRTC_MIN_PORT, WEBRTC_MAX_PORT)) {
                    nativeUpnpUnmapTcp(port);
                    return false;
                }
                return true;
            }
            nativeUpnpUnmapUdpRange(WEBRTC_MIN_PORT, WEBRTC_MAX_PORT);
            nativeUpnpUnmapTcp(port);
            return true;
        } catch (RuntimeException error) {
            return false;
        } finally {
            if (lock != null && lock.isHeld()) lock.release();
        }
    }
    private void startUpnpMapping(int port) {
        new Thread(() -> {
            boolean mapped = runUpnpWithMulticastLock(port, true);
            if (hostedPort != port) {
                if (mapped) runUpnpWithMulticastLock(port, false);
                return;
            }
            runOnUiThread(() -> {
                if (hostedPort != port) return;
                if (mapped) {
                    toast("UPnP mapped TCP " + port + " and UDP " + WEBRTC_MIN_PORT + "–" + WEBRTC_MAX_PORT + ".");
                } else {
                    toast("UPnP mapping unavailable. Manually forward TCP " + port + " and UDP "
                            + WEBRTC_MIN_PORT + "–" + WEBRTC_MAX_PORT + " on your router.");
                }
            });
        }, "upnp-port-mapping").start();
    }
    private void askHostApproval(TcpSignaling.JoinRequest request) {
        new AlertDialog.Builder(this)
            .setTitle("Join request")
            .setMessage(request.name + " wants to join your room.")
            .setPositiveButton("Approve", (dialog, which) -> { AppLogger.info("ROOM", "Host approved a join request"); if (server != null) server.approve(request.id); })
            .setNegativeButton("Reject", (dialog, which) -> { AppLogger.info("ROOM", "Host rejected a join request"); if (server != null) server.reject(request.id,"The host declined your request."); })
            .setOnCancelListener(dialog -> { if (server != null) server.reject(request.id,"The host did not approve the request."); })
            .show();
    }

    private void updateParticipants(List<String> names) {
        StringBuilder text = new StringBuilder("Participants (" + names.size() + "/8):");
        for (String name : names) text.append("\n• ").append(name);
        participantList.setText(text.toString());
        roomStatus.setText("Connected · " + names.size() + "/8 participants");
    }

    private void toggleMute() {
        CallAudioState.toggleMuted();
    }

    private void applyMutedState(boolean value) {
        muted = value;
        if (mediaRoom != null) {
            mediaRoom.setMuted(value);
        }
        View muteButton = findViewById(R.id.mute_button);
        if (muteButton instanceof Button) {
            ((Button) muteButton).setText(value ? "Unmute microphone" : "Mute microphone");
        }
    }

    private void startCallOverlayService() {
        android.content.Intent intent = new android.content.Intent(this, CallOverlayService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }

        if (!android.provider.Settings.canDrawOverlays(this)) {
            new AlertDialog.Builder(this)
                .setTitle("Floating microphone button")
                .setMessage("Allow Simple Messaging to display the mute button over other apps? The notification mute action will still work if you skip this.")
                .setPositiveButton("Open settings", (dialog, which) -> {
                    android.content.Intent settings = new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName()));
                    startActivityForResult(settings, REQUEST_OVERLAY_PERMISSION);
                })
                .setNegativeButton("Not now", null)
                .show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY_PERMISSION &&
                android.provider.Settings.canDrawOverlays(this) && mediaRoom != null) {
            android.content.Intent showOverlay = new android.content.Intent(this, CallOverlayService.class)
                .setAction(CallOverlayService.SHOW_OVERLAY);
            startService(showOverlay);
        }
    }

    private void toggleSpeaker() {
        boolean requested = !speakerEnabled;
        if (audioController != null && audioController.setSpeakerEnabled(requested)) {
            speakerEnabled = requested;
            ((Button)findViewById(R.id.speaker_button)).setText(speakerEnabled ? "Use earpiece / headset" : "Use speaker");
        } else {
            toast("That audio route is not available.");
        }
    }

    private void sendLocalMessage() {
        String message = messageInput.getText().toString().trim();
        if (message.isEmpty()) return;
        messageInput.setText("");
        if (mediaRoom == null) { toast("WebRTC is not ready yet."); return; }
        mediaRoom.sendChat(message);
    }

    private void leaveRoom() {
        AppLogger.info("ROOM", "Leaving room");\n        AppLogger.info("ROOM", "Leaving room");
        leavingRoom = true;
        closeMediaRoom();
        if (client != null) { client.close(); client = null; }
        if (server != null) { server.close(); server = null; }
        CallAudioState.setMuted(true);
        speakerEnabled = false;
        ((Button)findViewById(R.id.mute_button)).setText("Unmute microphone");
        ((Button)findViewById(R.id.speaker_button)).setText("Use speaker");
        leavingRoom = false;
        joinAge.setChecked(false);
        createAge.setChecked(false);
        show(menuScreen);
    }

    private void closeMediaRoom() {
        AppLogger.info("RTC", "Closing media room");\n        AppLogger.info("RTC", "Closing media room");
        int mappedPort = hostedPort;
        hostedPort = 0;
        if (mappedPort > 0) {
            new Thread(() -> runUpnpWithMulticastLock(mappedPort, false), "upnp-port-unmapping").start();
        }
        CallAudioState.setMuted(true);
        stopService(new android.content.Intent(this, CallOverlayService.class));
        if (mediaRoom != null) { mediaRoom.close(); mediaRoom = null; }
        if (audioController != null) audioController.restore();
        speakerEnabled = false;
    }

    @Override protected void onDestroy() {
        closeMediaRoom();
        CallAudioState.removeListener(callAudioListener);
        if (client != null) client.close();
        if (server != null) server.close();
        AppLogger.info("APP", "Application activity destroyed");\n        AppLogger.info("APP", "Application activity destroyed");
        super.onDestroy();
    }

    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
}
