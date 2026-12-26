// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.os.Handler;

import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.audio.VendorAudio;
import org.lumen.xgimi.audio.VendorCall;
import org.lumen.xgimi.audio.VendorOutput;

/**
 * How the shared switch of the vendor's audio path and the split of the volume (vendors/xgimi/modules/xgimi-audio PathSwitch, StockVolume) reach this vendor: IGmAudioManager 2
 * setAudioOutput and 3 getAudioOutput on "lumen-hal". The volume steps of a model are its audio/chip_volume.tsv. The stock's libxgimiaudiopolicy.so sends the same
 * switch, the audio server of AOSP none.
 */
public final class Mt9681AudioPath implements VendorAudio {
    private static final Mt9681AudioPath VENDOR = new Mt9681AudioPath();

    private Mt9681AudioPath() {}

    /** Process start. No HAL call here. */
    public static void install(Context ctx) {
        PathSwitch.install(ctx, VENDOR);
    }

    /** BOOT_COMPLETED. */
    public static void onBootCompleted(Context ctx) {
        PathSwitch.onBootCompleted(ctx, VENDOR);
    }

    /** SCREEN_ON: check again (the vendor resets the path at standby). */
    public static void onScreenOn() {
        PathSwitch.onScreenOn();
    }

    @Override public boolean post(String what, VendorCall call, Runnable onSkipped) {
        HalThread.post(what, g -> call.run(new HalOutput(g.sound)));
        return true;
    }

    @Override public boolean ready() {
        return true;
    }

    @Override public void onConnected(Runnable r) { VendorEvents.whenConnected(loaded -> r.run()); }

    @Override public void registerDevices(Context app, AudioDeviceCallback cb, Handler h) {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null) am.registerAudioDeviceCallback(cb, h);
    }
}
