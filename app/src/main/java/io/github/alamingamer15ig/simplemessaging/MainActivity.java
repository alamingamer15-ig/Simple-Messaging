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
    private boolean muted = false;\n    private AudioManagerController audioController;\n    private boolean speakerEnabled = false;
    private boolean leavingRoom = false;

    private native boolean nativeValidateEndpoint(String ip, int port);
    private native void nativeSetMuted(boolean value);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        bindViews();
        show(menuScreen);
        findViewById(R.id.open_join).setOnClickListener(v -> show(joinScreen));
        findViewById(R.id.open_create).setOnClickListener(v -> show(createScreen));
        findViewById(R.id.join_cancel).setOnClickListener(v -> { joinAge.setChecked(false); show(menuScreen); });
        findViewById(R.id.create_cancel).setOnClickListener(v -> { createAge.setChecked(false); show(menuScreen); });
        findViewById(R.id.join_submit).setOnClickListener(v -> joinRoom());
        findViewById(R.id.create_submit).setOnClickListener(v -> createRoom());
        findViewById(R.id.leave_room).setOnClickListener(v -> leaveRoom());
        findViewById(R.id.mute_button).setOnClickListener(v -> toggleMute());\n        findViewById(R.id.speaker_button).setOnClickListener(v -> toggleSpeaker());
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
        String name=joinName.getText().toString().trim(), ip=joinIp.getText().toString().trim();
        int p=port(joinPort);
        if(!joinAge.isChecked()) return;
        if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
            @Override public void onStatus(String message) { roomStatus.setText(message); }
            @Override public void onJoined(String clientId, String hostName) {
                show(roomScreen);
                roomStatus.setText("Connected to " + hostName + ". Waiting for room details...");
                messageLog.setText("Connected. Starting encrypted WebRTC media...");
                mediaRoom = WebRtcRoom.createClient(MainActivity.this,
                    (peerId, packet) -> { if (client != null) client.sendSignal(packet); },
                    new WebRtcRoom.Listener() {
                        @Override public void onState(String state) { runOnUiThread(() -> roomStatus.setText(state)); }
                        @Override public void onChat(String from, String message) { runOnUiThread(() -> messageLog.append("\\n" + ("You".equals(from) ? "You" : from) + ": " + message)); }
                        @Override public void onError(String error) { runOnUiThread(() -> toast(error)); }
                    });
                mediaRoom.setMuted(muted);\n                mediaRoom.connectToHost();
            }
            @Override public void onRoomState(List<String> names) { updateParticipants(names); }
            @Override public void onSignal(String fromClientId, org.json.JSONObject payload) {
                if (mediaRoom != null) mediaRoom.handleSignal(fromClientId, payload);
            }
            @Override public void onClosed(String reason) {
                if (!leavingRoom) {
                    client = null;
                    closeMediaRoom();
                    show(menuScreen);
                    toast(reason);
                }
                findViewById(R.id.join_submit).setEnabled(joinAge.isChecked());
            }
        });
        roomStatus.setText("Connecting...");
        show(roomScreen);
    }

    private void createRoom() {
        String name=createName.getText().toString().trim();
        int p=port(createPort);
        if(!createAge.isChecked()) return;
        if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
                @Override public void onStatus(String message) { roomStatus.setText(message); }
                @Override public void onJoinRequest(TcpSignaling.JoinRequest request) { askHostApproval(request); }
                @Override public void onRoomState(List<String> names) { updateParticipants(names); }
                @Override public void onSignal(String fromClientId, org.json.JSONObject payload) {
                    if (mediaRoom != null) mediaRoom.handleSignal(fromClientId, payload);
                }
                @Override public void onClosed(String reason) {
                    if (!leavingRoom) {
                        server = null;
                        closeMediaRoom();
                        show(menuScreen);
                        toast(reason);
                    }
                }
            });
            audioController.start();\n            mediaRoom = WebRtcRoom.createHost(this,
                (peerId, packet) -> { if (server != null) server.sendSignal(peerId, packet); },
                new WebRtcRoom.Listener() {
                    @Override public void onState(String state) { runOnUiThread(() -> roomStatus.setText(state)); }
                    @Override public void onChat(String from, String message) { runOnUiThread(() -> messageLog.append("\\n" + ("You".equals(from) ? "You" : from) + ": " + message)); }
                    @Override public void onError(String error) { runOnUiThread(() -> toast(error)); }
                });
            show(roomScreen);
            roomStatus.setText("Room hosted. Waiting for participants...");
            messageLog.setText("Room created. Incoming participants require your approval.");
            updateParticipants(java.util.Collections.singletonList(name));
        } catch (IOException error) {
            toast("Could not host on that port: " + error.getMessage());
        }
    }

    private void askHostApproval(TcpSignaling.JoinRequest request) {
        new AlertDialog.Builder(this)
            .setTitle("Join request")
            .setMessage(request.name + " wants to join your room.")
            .setPositiveButton("Approve", (dialog, which) -> {
                if (server != null) server.approve(request.id);
            })
            .setNegativeButton("Reject", (dialog, which) -> {
                if (server != null) server.reject(request.id,"The host declined your request.");
            })
            .setOnCancelListener(dialog -> {
                if (server != null) server.reject(request.id,"The host did not approve the request.");
            })
            .show();
    }

    private void updateParticipants(List<String> names) {
        StringBuilder text = new StringBuilder("Participants (" + names.size() + "/8):");
        for (String name : names) text.append("\n• ").append(name);
        participantList.setText(text.toString());
        roomStatus.setText("Connected · " + names.size() + "/8 participants");
    }

    private void toggleMute() {
        muted=!muted; nativeSetMuted(muted);
        if (mediaRoom != null) mediaRoom.setMuted(muted);
        ((Button)findViewById(R.id.mute_button)).setText(muted?"Unmute microphone":"Mute microphone");
    }

    private void toggleSpeaker() {\n        speakerEnabled = !speakerEnabled;\n        if (audioController != null && audioController.setSpeakerEnabled(speakerEnabled)) {\n            ((Button)findViewById(R.id.speaker_button)).setText(speakerEnabled ? "Use earpiece / headset" : "Use speaker");\n        } else {\n            speakerEnabled = false;\n            toast("That audio route is not available.");\n        }\n    }\n\n    private void sendLocalMessage() {
        String message = messageInput.getText().toString().trim();
        if (message.isEmpty()) return;
        messageInput.setText("");
        if (mediaRoom == null) {
            toast("WebRTC is not ready yet.");
            return;
        }
        mediaRoom.sendChat(message);
    }

    private void leaveRoom() {
        leavingRoom = true;
        closeMediaRoom();
        if (client != null) { client.close(); client = null; }
        if (server != null) { server.close(); server = null; }
        muted=true;\n        speakerEnabled=false;\n        ((Button)findViewById(R.id.mute_button)).setText("Unmute microphone");\n        ((Button)findViewById(R.id.speaker_button)).setText("Use speaker");
        stopService(new android.content.Intent(this,CallOverlayService.class));
        leavingRoom = false;
        joinAge.setChecked(false);
        createAge.setChecked(false);
        show(menuScreen);
    }

    private void closeMediaRoom() {
        if (mediaRoom != null) { mediaRoom.close(); mediaRoom = null; }
    }

    @Override protected void onDestroy() {
        closeMediaRoom();
        if (client != null) client.close();
        if (server != null) server.close();
        super.onDestroy();
    }

    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
}
