package io.github.alamingamer15ig.simplemessaging;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.Button;

public class CallOverlayService extends Service {
    public static final String TOGGLE="io.github.alamingamer15ig.simplemessaging.TOGGLE";
    public static final String END="io.github.alamingamer15ig.simplemessaging.END";
    public static final String SHOW_OVERLAY="io.github.alamingamer15ig.simplemessaging.SHOW_OVERLAY";
    public static final String HIDE_OVERLAY="io.github.alamingamer15ig.simplemessaging.HIDE_OVERLAY";
    private static final String CHANNEL="active_call";
    // Requested geometry is a 160px diameter (80px radius), in physical pixels.
    private static final int OVERLAY_DIAMETER_PX=160;
    private static final int OVERLAY_BACKGROUND=Color.rgb(5,5,5);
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
        refreshControls();
        CallAudioState.addListener(audioStateListener);
    }

    @Override public int onStartCommand(Intent i,int flags,int id) {
        if(i!=null&&TOGGLE.equals(i.getAction())) toggle();
        if(i!=null&&SHOW_OVERLAY.equals(i.getAction())&&Settings.canDrawOverlays(this)&&bubble==null) {
            addBubble();
            refreshControls();
        }
        if(i!=null&&HIDE_OVERLAY.equals(i.getAction())) {
            removeBubble();
            refreshControls();
        }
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
        PendingIntent visibility=PendingIntent.getService(this,4,new Intent(this,CallOverlayService.class)
            .setAction(bubble==null?SHOW_OVERLAY:HIDE_OVERLAY),PendingIntent.FLAG_UPDATE_CURRENT|immutable());
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("Simple Messaging")
            .setContentText(muted?"Microphone muted":"Microphone unmuted").setContentIntent(open).setOngoing(true)
            .addAction(android.R.drawable.ic_btn_speak_now,muted?"Unmute":"Mute",mute)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"End call",end).build();
    }

    private void addBubble() {
        Button b=new Button(this);
        b.setText(muted?"🔇":"🎙");
        b.setTextSize(28);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setPadding(0,0,0,0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setBackground(circleBackground());
        if(Build.VERSION.SDK_INT>=21)b.setBackgroundTintList(null);

        WindowManager.LayoutParams p=new WindowManager.LayoutParams(
            OVERLAY_DIAMETER_PX,OVERLAY_DIAMETER_PX,
            Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.START;
        p.x=12;
        p.y=150;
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

    private GradientDrawable circleBackground() {
        GradientDrawable shape=new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(OVERLAY_BACKGROUND);
        return shape;
    }

    private void clamp(WindowManager.LayoutParams p){
        android.util.DisplayMetrics d=getResources().getDisplayMetrics();
        p.x=Math.max(0,Math.min(p.x,d.widthPixels-OVERLAY_DIAMETER_PX));
        p.y=Math.max(0,Math.min(p.y,d.heightPixels-OVERLAY_DIAMETER_PX));
    }

    private void removeBubble() {
        if(bubble==null)return;
        View current=bubble;
        bubble=null;
        try { wm.removeView(current); }
        catch(IllegalArgumentException ignored) { }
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
        removeBubble();
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i){return null;}
}
