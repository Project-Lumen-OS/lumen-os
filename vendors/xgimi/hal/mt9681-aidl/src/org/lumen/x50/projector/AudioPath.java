// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.os.Handler;

import org.lumen.audio.PathSwitch;
import org.lumen.audio.VendorAudio;
import org.lumen.audio.VendorCall;
import org.lumen.audio.VendorOutput;

/**
 * The X50 family side of the shared vendor audio path switch and volume split (apps/core/lumen-audio PathSwitch,
 * StockVolume; the model data is devices/&lt;code&gt;/audio/chip_volume.tsv of each X50 family model). Only how this
 * model reaches its vendor: AIDL IGmAudioManager 2 setAudioOutput / 3 getAudioOutput on the "lumen-hal" thread
 * (HalThread), the stored digital output format again with every switch (AudioOutput.resendFormat). Stock X50
 * (system/lib64/libxgimiaudiopolicy.so) sends the same switch as the Z9X and the HB; Lumen's AOSP audio server none.
 */
public final class AudioPath implements VendorAudio {
    private static final AudioPath VENDOR = new AudioPath();

    private AudioPath() {}

    /** App.onCreate (X50 only). No HAL call here. */
    static void install(Context ctx) {
        PathSwitch.install(ctx, VENDOR);
    }

    /** BootReceiver. */
    static void onBootCompleted(Context ctx) {
        PathSwitch.onBootCompleted(ctx, VENDOR);
    }

    /** App SCREEN_ON: check again (the vendor resets the path at standby). */
    static void onScreenOn() {
        PathSwitch.onScreenOn();
    }

    /**
     * cec.EarcLink through Family.earcFormatAgain: the eARC link came up or ended. The vendor resets its audio output on
     * that change (stock X50 1.3.38 mik.ko: bIsEArcConnect, _MI_AOUT_RestoreArcDefaultOutputDeviceCapability) and the
     * stock audio server sends the stored format with the path switch that follows (libxgimiaudiopolicy.so
     * Egn_getDeviceForMedia -> setXgimiPathForDeviceDelay: digital_output_format from
     * vendor.xgimi.system.audio.digital_output_format on HDMI ARC / SPDIF), so the same resend as a path switch.
     */
    public static void earcFormatAgain(String why) {
        VENDOR.formatAgain(why);
    }

    @Override public boolean post(String what, VendorCall call, Runnable onSkipped) {
        HalThread.post(what, g -> call.run(new HalOutput(g)));
        return true;
    }

    @Override public boolean ready() {
        return true;
    }

    @Override public void onConnected(Runnable r) {}

    @Override public void registerDevices(Context app, AudioDeviceCallback cb, Handler h) {
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null) am.registerAudioDeviceCallback(cb, h);
    }

    @Override public void formatAgain(String why) {
        AudioOutput.resendFormat(why);
    }
}
