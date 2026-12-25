// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The Android side of {@link SignalState}: the main thread, the clock and the items no vendor has to be asked for. */
final class SignalHost implements SignalState.Host {
    /** Settings.Global.ENCODED_SURROUND_OUTPUT: the sound format of the HDMI and ARC outputs (0 auto .. 3 manual). */
    private static final String ENCODED_SURROUND = "encoded_surround_output";

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());

    SignalHost(Context app) { this.app = app; }

    Handler main() { return main; }

    @Override public long now() { return SystemClock.uptimeMillis(); }

    @Override public void post(Runnable r) { main.post(r); }

    @Override public void later(Runnable r, long ms) {
        main.removeCallbacks(r);
        main.postDelayed(r, ms);
    }

    @Override public boolean await(CountDownLatch done, long ms) throws InterruptedException {
        return done.await(ms, TimeUnit.MILLISECONDS);
    }

    @Override public String playback() { return PlaybackEvidence.current(app); }

    @Override public void log(String line) { Log.i(SignalPanel.TAG, line); }

    @Override public void android(Set<SignalItem> items, SignalValues to) {
        for (SignalItem i : items) {
            try {
                switch (i) {
                    case SCREEN: screen(to); break;
                    case AUDIO_OUT: audio(to); break;
                    case SOUND_FORMAT:
                        to.soundFormat = SignalFormat.soundFormatToken(Settings.Global.getInt(app.getContentResolver(),
                                ENCODED_SURROUND, 0));
                        break;
                    default: break;
                }
            } catch (Throwable t) {
                to.failed(i);
                Log.d(SignalPanel.TAG, i + ": " + t);
            }
        }
    }

    private void screen(SignalValues to) {
        Display d = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Display.Mode m = d == null ? null : d.getMode();
        if (m == null) return;
        to.screenWidth = m.getPhysicalWidth();
        to.screenHeight = m.getPhysicalHeight();
        to.screenRate = Rate.centi(Math.round(m.getRefreshRate() * 100f), 0);
    }

    private void audio(SignalValues to) {
        List<AudioDeviceInfo> out = app.getSystemService(AudioManager.class).getAudioDevicesForAttributes(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
        if (out != null && !out.isEmpty()) to.audioOut = token(out.get(0).getType());
    }

    static String token(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return SignalFormat.OUT_SPEAKER;
            case AudioDeviceInfo.TYPE_HDMI_ARC: return SignalFormat.OUT_ARC;
            case AudioDeviceInfo.TYPE_HDMI_EARC: return SignalFormat.OUT_EARC;
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
            case AudioDeviceInfo.TYPE_BLE_BROADCAST: return SignalFormat.OUT_BT;
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY: return SignalFormat.OUT_USB;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
            case AudioDeviceInfo.TYPE_AUX_LINE: return SignalFormat.OUT_WIRED;
            case AudioDeviceInfo.TYPE_HDMI: return SignalFormat.OUT_HDMI;
            default: return SignalFormat.OUT_OTHER;
        }
    }
}
