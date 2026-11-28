package io.github.alamingamer15ig.simplemessaging;

import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.Button;

public class CallOverlayService extends Service {
    public static final String TOGGLE="io.github.alamingamer15ig.simplemessaging.TOGGLE";
    public static final String END="io.github.alamingamer15ig.simplemessaging.END";
    public static final String SHOW_OVERLAY="io.github.alamingamer15ig.simplemessaging.SHOW_OVERLAY";
    private static final String CHANNEL="active_call";
    private WindowManager wm;
    private View bubble;
    private boolean muted;
    private int downX,downY,originX,originY;
    private boolean moved;
    private final CallAudioState.Listener audioStateListener = new CallAudioState.Listener() {
        @Override public void onMutedChanged(boolean value) {
            muted=value;
            refreshControls();
        }
        @Override public void onEndRequested() {}
    };

    @Override public void onCreate() {
        super.onCreate();
        wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        muted=CallAudioState.isMuted();
        createChannel();
        startForeground(41,notification());
        if(Settings.canDrawOverlays(this)) addBubble();
        CallAudioState.addListener(audioStateListener);
    }

    @Override public int onStartCommand(Intent i,int flags,int id) {
        if(i!=null&&TOGGLE.equals(i.getAction())) toggle();
        if(i!=null&&SHOW_OVERLAY.equals(i.getAction())&&Settings.canDrawOverlays(this)&&bubble==null) addBubble();
        if(i!=null&&END.equals(i.getAction())) {
            CallAudioState.requestEnd();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void createChannel() {
        if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Active call",NotificationManager.IMPORTANCE_LOW));
    }

    private int immutable(){return Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0;}

    private Notification notification() {
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|immutable());
        PendingIntent mute=PendingIntent.getService(this,2,new Intent(this,CallOverlayService.class).setAction(TOGGLE),PendingIntent.FLAG_UPDATE_CURRENT|immutable());
        PendingIntent end=PendingIntent.getService(this,3,new Intent(this,CallOverlayService.class).setAction(END),PendingIntent.FLAG_UPDATE_CURRENT|immutable());
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("Simple Messaging")
            .setContentText(muted?"Microphone muted":"Microphone unmuted").setContentIntent(open).setOngoing(true)
            .addAction(android.R.drawable.ic_btn_speak_now,muted?"Unmute":"Mute",mute)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"End call",end).build();
    }

    private void addBubble() {
        Button b=new Button(this);
        b.setText(muted?"🔇":"🎙");
        b.setTextSize(20);
        b.setAllCaps(false);
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(dp(64),dp(64),
            Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.START;
        p.x=dp(12);
        p.y=dp(150);
        b.setOnTouchListener((v,e)->{
            if(e.getAction()==MotionEvent.ACTION_DOWN){downX=(int)e.getRawX();downY=(int)e.getRawY();originX=p.x;originY=p.y;moved=false;return true;}
            if(e.getAction()==MotionEvent.ACTION_MOVE){
                int dx=(int)e.getRawX()-downX,dy=(int)e.getRawY()-downY;
                if(Math.abs(dx)+Math.abs(dy)>6)moved=true;
                if(moved){p.x=originX+dx;p.y=originY+dy;clamp(p);wm.updateViewLayout(b,p);}
                return true;
            }
            if(e.getAction()==MotionEvent.ACTION_UP){if(!moved)toggle();return true;}
            return true;
        });
        bubble=b;
        wm.addView(bubble,p);
    }

    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}

    private void clamp(WindowManager.LayoutParams p){
        android.util.DisplayMetrics d=getResources().getDisplayMetrics();
        p.x=Math.max(0,Math.min(p.x,d.widthPixels-dp(64)));
        p.y=Math.max(0,Math.min(p.y,d.heightPixels-dp(64)));
    }

    private void toggle() {
        CallAudioState.toggleMuted();
    }

    private void refreshControls() {
        if(bubble instanceof Button)((Button)bubble).setText(muted?"🔇":"🎙");
        NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(manager!=null)manager.notify(41,notification());
    }

    @Override public void onDestroy(){
        CallAudioState.removeListener(audioStateListener);
        if(bubble!=null){wm.removeView(bubble);bubble=null;}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i){return null;}
}
