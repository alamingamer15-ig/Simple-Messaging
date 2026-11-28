package io.github.alamingamer15ig.simplemessaging;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static { System.loadLibrary("simplemessaging"); }
    private View menuScreen, joinScreen, createScreen, roomScreen;
    private EditText joinName, joinIp, joinPort, createName, createPort, messageInput;
    private Switch joinAge, createAge;
    private TextView messageLog;
    private boolean muted = false;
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
        findViewById(R.id.mute_button).setOnClickListener(v -> toggleMute());
        findViewById(R.id.send_button).setOnClickListener(v -> sendLocalMessage());
    }
    private void bindViews() {
        menuScreen=findViewById(R.id.menu_screen); joinScreen=findViewById(R.id.join_screen);
        createScreen=findViewById(R.id.create_screen); roomScreen=findViewById(R.id.room_screen);
        joinName=findViewById(R.id.join_name); joinIp=findViewById(R.id.join_ip); joinPort=findViewById(R.id.join_port);
        createName=findViewById(R.id.create_name); createPort=findViewById(R.id.create_port);
        joinAge=findViewById(R.id.join_age); createAge=findViewById(R.id.create_age);
        messageLog=findViewById(R.id.message_log); messageInput=findViewById(R.id.message_input);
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
        if(name.isEmpty()||p<1||!nativeValidateEndpoint(ip,p)) { toast("Enter a name, IP address, and valid port."); return; }
        toast("Networking is not connected yet.");
    }
    private void createRoom() {
        if(!createAge.isChecked()) return;
        if(createName.getText().toString().trim().isEmpty()||port(createPort)<1) { toast("Enter a name and valid port."); return; }
        toast("Room hosting is not connected yet.");
    }
    private void toggleMute() {
        muted=!muted; nativeSetMuted(muted);
        ((Button)findViewById(R.id.mute_button)).setText(muted?"Unmute microphone":"Mute microphone");
    }
    private void sendLocalMessage() {
        String s=messageInput.getText().toString().trim(); if(s.isEmpty()) return;
        messageLog.append("\nYou: "+s); messageInput.setText("");
        toast("Local preview only; chat transport is not connected.");
    }
    private void leaveRoom() {
        muted=true; nativeSetMuted(true);
        stopService(new android.content.Intent(this,CallOverlayService.class)); show(menuScreen);
    }
    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
}
