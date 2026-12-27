// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.DynamicsProcessing.Eq;
import android.media.audiofx.DynamicsProcessing.EqBand;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.projector.Ui;

import java.util.function.Consumer;

/**
 * The equalizer of a JMGO projector over Android's own effect, which its vendor brings (dynamics_processing in the audio_effects.xml of the vendor): the
 * stock has no equalizer for the user, and what it tells the amplifier belongs to its sound modes. Of the effect only the equalizer is in use, one step
 * for each band. The sound goes in lowered by what the curve lifts most, so nothing is louder than without it and nothing is cut off.
 *
 * <p>It lies on everything that Android mixes and not on the speaker, so it goes away while the sound goes elsewhere. A flat curve has no effect at all.
 */
public final class JmgoPeq implements PeqEngine.Vendor {
    private static final PeqProfile PROFILE = PeqProfile.drawn("jmgo_eq");
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
    /** The mix of all apps. */
    private static final int EVERYTHING = 0;
    private static final float TOP_HZ = 20_000;
    private static final long AFTER_START_MS = 2_000;

    private static JmgoPeq sVendor;

    private final AudioManager audio;
    private final Handler worker;
    /** The bands as the engine has set them last, worker thread. */
    private final int[] hz = new int[PROFILE.bands()];
    private final float[] db = new float[PROFILE.bands()];
    /** Null while there is no curve. Worker thread. */
    private DynamicsProcessing effect;

    private JmgoPeq(Context app) {
        audio = app.getSystemService(AudioManager.class);
        HandlerThread t = new HandlerThread("lumen-eq");
        t.start();
        worker = new Handler(t.getLooper());
    }

    /** Process start. Nothing on a unit whose vendor does not have the effect: then no row of the menu names it. */
    public static synchronized void install(Context app) {
        if (sVendor != null || !there()) return;
        sVendor = new JmgoPeq(app);
        PeqEngine engine = PeqEngine.install(app, PROFILE, sVendor);
        sVendor.audio.addOnDevicesForAttributesChangedListener(MEDIA, sVendor.worker::post, (what, devices) -> engine.again("another output", 0));
    }

    private static boolean there() {
        for (AudioEffect.Descriptor d : AudioEffect.queryEffects()) if (AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.equals(d.type)) return true;
        Log.i(PeqEngine.TAG, "no effect of Android for an equalizer on this projector");
        return false;
    }

    /** The projector has an equalizer and the sound goes to its speaker. Not on the main thread. */
    public static boolean usable() {
        JmgoPeq v = vendor();
        return v != null && v.speaker();
    }

    /** The same for the main thread, answered there. */
    public static void ask(Consumer<Boolean> cb) {
        JmgoPeq v = vendor();
        if (v == null) cb.accept(false);
        else v.worker.post(() -> {
            boolean works = v.speaker();
            Ui.main().post(() -> cb.accept(works));
        });
    }

    private static synchronized JmgoPeq vendor() { return sVendor; }

    private boolean speaker() {
        try {
            for (AudioDeviceAttributes d : audio.getDevicesForAttributes(MEDIA)) if (d.getType() != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return false;
            return true;
        } catch (RuntimeException e) {
            Log.w(PeqEngine.TAG, "where the sound goes: " + e);
            return false;                              // the next change of the output or the next wake asks again
        }
    }

    // ------------------------------------------------------------------ the engine
    @Override public void post(Consumer<PeqEngine.Calls> job, long ms) { worker.postDelayed(() -> job.accept(calls), ms); }

    @Override public boolean ready() { return true; }

    /** Android's sound is there before every app. */
    @Override public void onConnected(Runnable r) { worker.post(r); }

    @Override public long[] afterConnect(boolean first) { return new long[] {AFTER_START_MS}; }

    @Override public long[] afterWake() { return WakeReapply.screenOn(false); }

    private final PeqEngine.Calls calls = new PeqEngine.Calls() {
        @Override public int band(int band, int gainTenthDb, int centre, int qTenth) {
            if (band <= hz.length) {
                hz[band - 1] = centre;
                db[band - 1] = gainTenthDb / 10f;
            }
            return 1;
        }

        @Override public int enable(boolean on) {
            if (on && curve()) return 1;
            release();
            return !on || curve() ? 1 : 0;             // the one of before may be dead: a new one
        }

        @Override public PeqEngine.Gate gate(boolean user, String why) {
            if (speaker()) return PeqEngine.Gate.LUMEN;
            release();
            return PeqEngine.Gate.VENDOR;
        }

        @Override public int mode(String why) { return PeqProfile.ANY_MODE; }
    };

    /** False when Android did not take it: its sound service has started again, or another app has the effect. */
    private boolean curve() {
        try {
            if (effect == null) {
                effect = new DynamicsProcessing(0, EVERYTHING, new DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 1,
                        true, hz.length, false, 0, false, 0, false).build());
            }
            float most = 0;
            Eq eq = new Eq(true, true, hz.length);
            for (int i = 0; i < hz.length; i++) {
                most = Math.max(most, db[i]);
                eq.setBand(i, new EqBand(true, i + 1 < hz.length ? (float) Math.sqrt((double) hz[i] * hz[i + 1]) : TOP_HZ, db[i]));
            }
            effect.setInputGainAllChannelsTo(-most);
            effect.setPreEqAllChannelsTo(eq);
            return effect.setEnabled(true) == AudioEffect.SUCCESS;
        } catch (RuntimeException e) {
            Log.w(PeqEngine.TAG, "effect: " + e);
            return false;
        }
    }

    private void release() {
        if (effect != null) effect.release();
        effect = null;
    }
}
