package io.github.alamingamer15ig.simplemessaging;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** Process-wide mute state shared by the activity and the call overlay service. */
public final class CallAudioState {
    public interface Listener {
        void onMutedChanged(boolean muted);
        void onEndRequested();
    }

    private static volatile boolean muted = true;
    private static final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    private CallAudioState() {}

    public static void addListener(Listener listener) {
        if (listener == null) return;
        listeners.add(listener);
        listener.onMutedChanged(muted);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public static boolean isMuted() {
        return muted;
    }

    public static void setMuted(boolean value) {
        muted = value;
        for (Listener listener : listeners) listener.onMutedChanged(value);
    }

    public static boolean toggleMuted() {
        boolean value = !muted;
        setMuted(value);
        return value;
    }

    public static void requestEnd() {
        setMuted(true);
        for (Listener listener : listeners) listener.onEndRequested();
    }
}
