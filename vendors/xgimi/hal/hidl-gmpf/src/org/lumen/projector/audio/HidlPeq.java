// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.Ui;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.SoundEffect;
import org.lumen.projector.panel.SoundState;

/**
 * The equalizer of the Z9X and the RS 20 line: a curve for every sound mode, the user may draw one. It works in the
 * Harman Kardon process only (26 is 2 and 43 is off): in DTS Virtual:X the vendor loads its own tuning into the same
 * bands.
 *
 * <p>The first band, 60 Hz, goes up to +3 dB only: every amplifier table of these projectors cuts 60 Hz by 13 to 21 dB,
 * and more would only eat the headroom.
 *
 * <p>The vendor restores its sound at a start, at a wake and when the sound comes back to the speaker. VendorSoundWatch
 * sees that restore; where it cannot, the curve is written at the times when the restore has run by experience.
 */
public final class HidlPeq implements PeqEngine.Vendor {
    static final PeqProfile PROFILE = new PeqProfile("lumen_eq", new int[] {60, 150, 400, 1_000, 2_400, 6_000, 15_000}, new int[][] {
            {0, 0, 0, 0, 0, 0, 0},
            {4, 9, 3, 0, 0, 0, 1},
            {-4, -4, -1, 3, 6, 3, 0},
            {-8, -6, -2, 0, 3, 2, 0},
    }, new int[] {SoundEffect.AI.wire, SoundEffect.MOVIE.wire, SoundEffect.MUSIC.wire, SoundEffect.SPORTS.wire, SoundEffect.KARAOKE.wire},
            new int[] {6, 12, 12, 12, 12, 12, 12});

    /** Set once the vendor has restored the sound after a start. */
    private static final String RESTORED = "vendor.xgimi.audio.current.effect_process";
    private static final long LOOK_MS = 1_000, LOOK_FOR_MS = 180_000, SETTLE_MS = 3_000;
    /** After the start, in case the restore was not seen. */
    private static final long[] AFTER_BOOT_MS = {20_000, 130_000, 180_000};
    private static final long AFTER_OUTPUT_MS = 600;
    private static final long[] AFTER_RECONNECT_MS = {3_000};

    private HidlPeq() {}

    /** At the start of the app, after AudioPathReporter; no vendor call. */
    public static void install(Context app) {
        PeqEngine eq = PeqEngine.install(app, PROFILE, new HidlPeq());
        AudioPathReporter.addPathListener(path -> eq.again("output " + path + " confirmed", AFTER_OUTPUT_MS));
        VendorSoundWatch.addListener(why -> eq.again(why, 0));
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { booted(eq); }
        }, new IntentFilter(Intent.ACTION_BOOT_COMPLETED), Context.RECEIVER_EXPORTED);
        if ("1".equals(SystemProperties.get("sys.boot_completed", ""))) booted(eq);     // the process started again
    }

    private static void booted(PeqEngine eq) {
        long since = SystemClock.elapsedRealtime();
        Ui.main().post(new Runnable() {
            @Override public void run() {
                if (!SystemProperties.get(RESTORED, "").isEmpty()) eq.again("the vendor restored the sound", SETTLE_MS);
                else if (SystemClock.elapsedRealtime() - since < LOOK_FOR_MS) Ui.main().postDelayed(this, LOOK_MS);
            }
        });
        for (long ms : AFTER_BOOT_MS) eq.again("boot +" + ms / 1_000 + " s", ms);
    }

    @Override public PeqEngine.Gate gate(GmpfBase<?> g, boolean user, String why) {
        if (!user && WakeReapply.skipOutput(AudioPathReporter.confirmedPath())) return PeqEngine.Gate.OTHER_OUTPUT;
        Boolean dts = null;
        Integer process = null;
        try { dts = g.getDtsEffects(); } catch (Exception e) { Log.w(PeqEngine.TAG, why + ": 43 " + e); }
        try { process = g.getSoundProcessRaw(); } catch (Exception e) { Log.w(PeqEngine.TAG, why + ": 26 " + e); }
        if (SoundState.eqUsable(process, dts)) return PeqEngine.Gate.LUMEN;
        Log.i(PeqEngine.TAG, why + ": not the Harman Kardon process (26=" + process + " 43=" + dts + "), nothing sent");
        return PeqEngine.Gate.VENDOR;
    }

    @Override public int mode(GmpfBase<?> g, String why) {
        try {
            return g.getSoundEffectRaw();
        } catch (Exception e) {
            Log.w(PeqEngine.TAG, why + ": 62 " + e);
            return -1;
        }
    }

    @Override public long[] afterConnect(boolean first) { return first ? new long[0] : AFTER_RECONNECT_MS.clone(); }

    @Override public long[] afterWake() { return WakeReapply.screenOn(VendorSoundWatch.watching()); }
}
