package io.github.alamingamer15ig.simplemessaging;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

/**
 * Owns Android's voice-call audio mode and focus for one active room.
 * Default routing is left to Android so wired and Bluetooth headsets work.
 */
public final class AudioManagerController {
    private final AudioManager audio;
    private int previousMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerphone;
    private AudioDeviceInfo previousCommunicationDevice;
    private AudioFocusRequest focusRequest;
    private boolean active;
    private boolean speakerEnabled;

    public AudioManagerController(Context context) {
        audio = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    public synchronized void start() {
        if (active || audio == null) return;
        previousMode = audio.getMode();
        previousSpeakerphone = audio.isSpeakerphoneOn();
        if (Build.VERSION.SDK_INT >= 31) {
            previousCommunicationDevice = audio.getCommunicationDevice();
        }
        requestFocus();
        audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
        active = true;
    }

    private void requestFocus() {
        if (Build.VERSION.SDK_INT >= 26) {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .build();
            audio.requestAudioFocus(focusRequest);
        } else {
            audio.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        }
    }

    public synchronized boolean setSpeakerEnabled(boolean enabled) {
        if (!active || audio == null) return false;
        boolean changed;
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo target = findDevice(enabled
                    ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    : AudioDeviceInfo.TYPE_BUILTIN_EARPIECE);
            if (enabled && target == null) return false;
            if (!enabled) {
                audio.clearCommunicationDevice();
                changed = true;
            } else {
                changed = audio.setCommunicationDevice(target);
            }
        } else {
            audio.setSpeakerphoneOn(enabled);
            changed = true;
        }
        if (changed) speakerEnabled = enabled;
        return changed;
    }

    private AudioDeviceInfo findDevice(int type) {
        for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
            if (device.getType() == type) return device;
        }
        return null;
    }

    public synchronized boolean isSpeakerEnabled() {
        return speakerEnabled;
    }

    public synchronized void restore() {
        if (!active || audio == null) return;
        if (Build.VERSION.SDK_INT >= 31) {
            if (previousCommunicationDevice != null) {
                audio.setCommunicationDevice(previousCommunicationDevice);
            } else {
                audio.clearCommunicationDevice();
            }
        }
        audio.setSpeakerphoneOn(previousSpeakerphone);
        audio.setMode(previousMode);
        if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
            audio.abandonAudioFocusRequest(focusRequest);
            focusRequest = null;
        } else {
            audio.abandonAudioFocus(null);
        }
        speakerEnabled = false;
        active = false;
    }
}
