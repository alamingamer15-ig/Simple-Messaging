package io.github.alamingamer15ig.simplemessaging;

/** Process-wide mute state shared by the activity and the call overlay service. */
public final class CallAudioState {
    public interface Listener {
        void onMutedChanged(boolean muted);
        void onEndRequested();
    }

    private static volatile boolean muted = true;
    private static Listener listener;

    private CallAudioState() {}

    public static synchronized void register(Listener value) {
        listener = value;
        if (value != null) value.onMutedChanged(muted);
    }

    public static synchronized void unregister(Listener value) {
        if (listener == value) listener = null;
    }

    public static boolean isMuted() {
        return muted;
    }

    public static void setMuted(boolean value) {
        Listener target;
        synchronized (CallAudioState.class) {
            muted = value;
            target = listener;
        }
        if (target != null) target.onMutedChanged(value);
    }

    public static boolean toggleMuted() {
        boolean value;
        Listener target;
        synchronized (CallAudioState.class) {
            muted = !muted;
            value = muted;
            target = listener;
        }
        if (target != null) target.onMutedChanged(value);
        return value;
    }

    public static void requestEnd() {
        Listener target;
        synchronized (CallAudioState.class) {
            muted = true;
            target = listener;
        }
        if (target != null) {
            target.onMutedChanged(true);
            target.onEndRequested();
        }
    }
}
