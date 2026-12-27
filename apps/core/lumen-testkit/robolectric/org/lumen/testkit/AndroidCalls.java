// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowPowerManager;

/**
 * What an app asks of Android's power and sound in a Robolectric test, in its order and with the time since {@link #began}:
 * wake locks, sleep, shutdown and restart, mute, audio focus and media keys, and the broadcasts and windows of an app that
 * runs on {@link App}. Use it with {@code @Config(shadows = {AndroidCalls.Power.class, AndroidCalls.Lock.class, AndroidCalls.Sound.class})}.
 */
public final class AndroidCalls {
    private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
    private static volatile long began;
    /** Android refuses a shutdown. */
    public static volatile boolean shutdownFails;
    /** Android's sound service takes no mute and no unmute. */
    public static volatile boolean soundFails;
    private static volatile boolean masterMuted;
    private static volatile PowerManager.OnThermalStatusChangedListener thermal;

    private AndroidCalls() {}

    /** Nothing has been asked yet, and Android is as after a start. */
    public static void reset() {
        CALLS.clear();
        shutdownFails = soundFails = masterMuted = false;
        thermal = null;
        began();
    }

    /** The times count from now. */
    public static void began() { began = SystemClock.uptimeMillis(); }

    public static void add(String what) { CALLS.add((SystemClock.uptimeMillis() - began) + " " + what); }

    /** What came since the last look: "150 mute". */
    public static List<String> calls() {
        synchronized (CALLS) {
            List<String> out = new ArrayList<>(CALLS);
            CALLS.clear();
            return out;
        }
    }

    public static boolean masterMuted() { return masterMuted; }

    /** The thermal status changes, for who listens. */
    public static void thermal(int status) {
        if (thermal != null) thermal.onThermalStatusChanged(status);
    }

    public static boolean thermalWatched() { return thermal != null; }

    /** The app's context: broadcasts under a permission and started activities are written down and go no further. */
    public static class App extends ContextWrapper {
        public App(Context base) { super(base); }

        @Override public Context getApplicationContext() { return this; }

        @Override public void sendBroadcast(Intent i, String permission) {
            String action = i.getAction();
            StringBuilder s = new StringBuilder("broadcast ").append(action.substring(action.lastIndexOf('.') + 1));
            if (i.getExtras() != null) for (String k : i.getExtras().keySet()) s.append(' ').append(k).append('=').append(i.getExtras().get(k));
            add(s.toString());
        }

        @Override public void startActivity(Intent i) { add("window " + i.getComponent().getClassName().replaceAll(".*\\.", "")); }
    }

    @Implements(PowerManager.class)
    public static class Power extends ShadowPowerManager {
        @Implementation protected void userActivity(long when, int event, int flags) { add("user activity"); }

        @Implementation protected void goToSleep(long time, int reason, int flags) { add("sleep " + reason + " " + flags); }

        @Implementation protected void shutdown(boolean confirm, String reason, boolean wait) {
            add("shutdown " + reason + (shutdownFails ? " refused" : ""));
            if (shutdownFails) throw new IllegalStateException("refused");
        }

        @Implementation @Override protected void reboot(String reason) { add("reboot " + reason); }

        @Implementation protected void addThermalStatusListener(Executor on, PowerManager.OnThermalStatusChangedListener l) { thermal = l; }

        @Implementation protected void removeThermalStatusListener(PowerManager.OnThermalStatusChangedListener l) { thermal = null; }
    }

    @Implements(PowerManager.WakeLock.class)
    public static class Lock extends ShadowPowerManager.ShadowWakeLock {
        @Implementation @Override protected void acquire() {
            add("hold " + getTag());
            super.acquire();
        }

        @Implementation @Override protected synchronized void acquire(long ms) {
            add("hold " + getTag() + " for " + ms);
            super.acquire(ms);
        }

        @Implementation @Override protected synchronized void release(int flags) {
            add("let go " + getTag());
            super.release(flags);
        }
    }

    @Implements(AudioManager.class)
    public static class Sound extends ShadowAudioManager {
        @Implementation @Override protected void adjustStreamVolume(int stream, int direction, int flags) {
            add((direction == AudioManager.ADJUST_MUTE ? "mute" : direction == AudioManager.ADJUST_UNMUTE ? "unmute" : "volume " + direction)
                    + (stream == AudioManager.STREAM_MUSIC ? "" : " of stream " + stream) + (soundFails ? " refused" : ""));
            if (soundFails) throw new IllegalStateException("refused");
            super.adjustStreamVolume(stream, direction, flags);
        }

        @Implementation protected void setMasterMute(boolean on, int flags) {
            add("master mute " + (on ? "on" : "off") + (soundFails ? " refused" : ""));
            if (soundFails) throw new IllegalStateException("refused");
            masterMuted = on;
        }

        @Implementation protected boolean isMasterMute() { return masterMuted; }

        @Implementation @Override protected int requestAudioFocus(android.media.AudioFocusRequest r) {
            int answer = super.requestAudioFocus(r);
            add("focus" + (answer == AudioManager.AUDIOFOCUS_REQUEST_FAILED ? " refused" : ""));
            return answer;
        }

        @Implementation @Override protected int abandonAudioFocusRequest(android.media.AudioFocusRequest r) {
            add("focus back");
            return super.abandonAudioFocusRequest(r);
        }

        @Implementation @Override protected void dispatchMediaKeyEvent(KeyEvent ev) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) add("media key " + KeyEvent.keyCodeToString(ev.getKeyCode()));
            super.dispatchMediaKeyEvent(ev);
        }
    }
}
