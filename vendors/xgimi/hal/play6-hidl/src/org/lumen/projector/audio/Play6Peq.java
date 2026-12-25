// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.hal.AudioPath;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.panel.SoundState;

/**
 * The equalizer of the Play 6: four presets, the same for every sound mode. Its amplifier tables already cut below 90 Hz
 * and lift 150 Hz by about 10 dB, so its bands start at 100 Hz and lift no more than +3 dB below 200 Hz.
 *
 * <p>This projector always runs the amplifier process (26 is 2, 43 is off), which leaves the bands alone in every sound
 * mode. The output is asked before every write (60): it has no listener of its own here.
 */
public final class Play6Peq implements PeqEngine.Vendor {
    static final PeqProfile PROFILE = new PeqProfile("p6_eq", new int[] {100, 150, 400, 1_000, 2_400, 6_000, 12_000}, new int[][] {
            {0, 0, 0, 0, 0, 0, 0},
            {6, 3, 0, 0, 0, 0, 0},
            {-4, -3, -1, 3, 6, 3, 0},
            {-8, -6, -2, 0, 3, 2, 0},
    }, new int[0], null);

    private static final long[] AFTER_CONNECT_MS = {5_000, 30_000, 130_000};
    private static final long AFTER_SOUND_MODE_MS = 600;

    private static final Play6Peq VENDOR = new Play6Peq();

    private Play6Peq() {}

    /** At the start gate, before the connection to the vendor; no vendor call. */
    public static void install(Context app) { PeqEngine.install(app, PROFILE, VENDOR); }

    /** HAL thread: the equalizer can work now. */
    public static boolean usable(GmpfBase<?> g) { return VENDOR.gate(g, true, "menu") == PeqEngine.Gate.LUMEN; }

    /** After a change of the sound mode: the curve once more, when the vendor has switched. */
    public static void afterSoundMode() {
        PeqEngine eq = PeqEngine.get();
        if (eq != null) eq.again("sound mode", AFTER_SOUND_MODE_MS);
    }

    @Override public PeqEngine.Gate gate(GmpfBase<?> g, boolean user, String why) {
        try {
            int process = g.getSoundProcessRaw();
            boolean dts = g.getDtsEffects();
            int output = g.getAudioOutputRaw();
            if (SoundState.eqUsable(process, dts) && output == AudioPath.SPEAKER.wire) return PeqEngine.Gate.LUMEN;
            Log.i(PeqEngine.TAG, why + ": not usable now, process " + process + ", dts " + dts + ", output " + output);
        } catch (Exception e) {
            Log.w(PeqEngine.TAG, why + ": " + e);
        }
        return PeqEngine.Gate.OTHER_OUTPUT;
    }

    @Override public int mode(GmpfBase<?> g, String why) { return PeqProfile.ANY_MODE; }

    @Override public long[] afterConnect(boolean first) { return AFTER_CONNECT_MS.clone(); }

    @Override public long[] afterWake() { return WakeReapply.screenOn(false); }
}
