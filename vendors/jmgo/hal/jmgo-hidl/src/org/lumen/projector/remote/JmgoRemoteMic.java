// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import android.content.Context;
import android.hardware.input.InputManager;
import android.media.AudioDeviceAttributes;
import android.media.AudioManager;
import android.media.AudioSystem;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.InputDevice;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The microphone of JMGO's Bluetooth remotes, connected as the stock connects it (hippo RemoteControlService and RemoteControlRepo, 1.1.52.6): the audio module
 * "jmgo" of the vendor reads the sound of the remote from the kernel, and it asks the remote for it when somebody records. For that Android has to hear that this
 * input is there. It is the back microphone, and its address names the maker of the remote, by whom the module knows how to read it.
 *
 * <p>The stock's Android takes this input for speech. Ours would take the microphones of the projector, so it is told which one to prefer. Without a remote the
 * preferred one is not there, and the choice is Android's own again.
 */
public final class JmgoRemoteMic implements InputManager.InputDeviceListener {
    private static final String TAG = "LumenJmgoMic";
    /** The name that the stock gives the input. */
    private static final String NAME = "HidAudio";
    /** The remotes of the stock, vendor and product id in one number, and the maker of each in the words of the module. */
    private static final Map<Integer, String> MAKERS = Map.of(id(0x2b54, 0x1600), "xhy", id(0x1d5a, 0xc081), "cy", id(0x1d5a, 0xe081), "cy", id(0x005d, 0x0001), "rtk",
            id(0x0508, 0x0111), "hy", id(0x0525, 0x0001), "nano", id(0x30ae, 0xc081), "dusun", id(0x3000, 0x0001), "hysk");

    private final InputManager inputs;
    private final AudioManager audio;
    /** The input that Android has from us, null for none. On the thread of the listener. */
    private AudioDeviceAttributes there;

    JmgoRemoteMic(Context app) {
        inputs = app.getSystemService(InputManager.class);
        audio = app.getSystemService(AudioManager.class);
    }

    /** Process start. */
    public static void install(Context app) {
        HandlerThread t = new HandlerThread("lumen-mic");
        t.start();
        Handler h = new Handler(t.getLooper());
        JmgoRemoteMic mic = new JmgoRemoteMic(app);
        mic.inputs.registerInputDeviceListener(mic, h);
        h.post(mic::look);
    }

    static int id(int vendor, int product) { return vendor << 16 | product; }

    @Override public void onInputDeviceAdded(int device) { look(); }

    @Override public void onInputDeviceRemoved(int device) { look(); }

    @Override public void onInputDeviceChanged(int device) {}

    private void look() {
        List<Integer> remotes = new ArrayList<>();
        for (int i : inputs.getInputDeviceIds()) {
            InputDevice d = inputs.getInputDevice(i);
            if (d != null) remotes.add(id(d.getVendorId(), d.getProductId()));
        }
        look(remotes);
    }

    /** {@code connected}: every input device of now. The first remote that the stock knows has the microphone. */
    void look(List<Integer> connected) {
        AudioDeviceAttributes now = null;
        for (int c : connected) {
            String maker = MAKERS.get(c);
            if (maker == null) continue;
            now = new AudioDeviceAttributes(AudioSystem.DEVICE_IN_BACK_MIC, "vendor=" + maker, NAME);
            break;
        }
        if (Objects.equals(address(now), address(there))) return;
        try {
            if (there != null) audio.setWiredDeviceConnectionState(there, 0);
            there = null;
            if (now != null) {
                audio.setWiredDeviceConnectionState(now, 1);
                there = now;
                boolean preferred = audio.setPreferredDeviceForCapturePreset(MediaRecorder.AudioSource.VOICE_RECOGNITION, now);
                if (!preferred) Log.w(TAG, "Android does not take the microphone of the remote for speech");
            }
            Log.i(TAG, "microphone of the remote: " + (there == null ? "none" : address(there)));
        } catch (RuntimeException e) {
            Log.w(TAG, "microphone of the remote: " + e);              // the next remote that comes or goes asks again
        }
    }

    private static String address(AudioDeviceAttributes a) { return a == null ? null : a.getAddress(); }
}
