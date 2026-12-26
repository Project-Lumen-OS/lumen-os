// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.hal.HalThread;
import org.lumen.projector.panel.SoundState;
import org.lumen.xgimi.audio.MediaPath;
import org.lumen.xgimi.audio.PathSwitch;
import org.lumen.xgimi.audio.VendorAudioEvents;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The equalizer of the MT9681 projectors: GmAudioManager 16 sets one of the 13 filters, 15 turns them on, a curve for every sound mode.
 * It works in the Harman Kardon process only (40 is 2 and 23 is off): in DTS Virtual:X the vendor loads its own tuning of the speaker
 * into the same filters.
 *
 * <p>The vendor turns them off with every change of its sound: another mode or process, the volume balance, its own restore after a start
 * and a wake, the sound that comes back to the speaker. It says so before each of them (audio event 6), and the curve follows when it has
 * had time to end. The timers are for a change that came before anybody heard the events.
 */
public final class Mt9681Peq implements PeqEngine.Vendor {
    static final PeqProfile PROFILE = PeqProfile.drawn("lumen_eq", SoundSequences.SOUND_MODES);

    private static final long SETTLE_MS = 1_000, ECHO_MS = 300, AFTER_OUTPUT_MS = 600, AFTER_ROW_MS = 2_500;
    private static final long[] AFTER_START_MS = {5_000, 30_000, 130_000}, AFTER_RECONNECT_MS = {3_000};
    /** The newest change of the vendor: only that one is answered. */
    private static final AtomicInteger CHANGES = new AtomicInteger();
    /** When Lumen itself turned the filters on or off. */
    private static volatile long sWroteAt = -ECHO_MS;
    private static volatile Runnable sConnected = () -> { };

    private Mt9681Peq() {}

    /** At the start of the app, after Mt9681AudioPath; no vendor call. */
    public static void install(Context app) {
        PeqEngine eq = PeqEngine.install(app, PROFILE, new Mt9681Peq());
        PathSwitch.addConfirmedListener(path -> eq.again("output " + path + " confirmed", AFTER_OUTPUT_MS));
    }

    /** "lumen-hal": the vendor has its callbacks, at its start and after every new one. */
    public static void connected() { sConnected.run(); }

    /** An audio event of the vendor, on its binder thread. */
    public static void onAudioEvent(int type) {
        PeqEngine eq = PeqEngine.get();
        if (eq == null || type != VendorAudioEvents.EVENT_EQ_CHANGE) return;
        if (SystemClock.uptimeMillis() - sWroteAt < ECHO_MS) return;             // a vendor that answers our own write so is not answered again
        int mine = CHANGES.incrementAndGet();
        HalThread.postDelayed("equalizer", g -> {
            if (mine == CHANGES.get()) eq.afterVendorCall(calls(g.sound), "the vendor changed its sound");
        }, SETTLE_MS);
    }

    /** After a row of the sound page that makes the vendor change its sound, in case it did not say so. */
    public static void afterRow(String why) {
        PeqEngine eq = PeqEngine.get();
        if (eq != null) eq.again(why, AFTER_ROW_MS);
    }

    @Override public void post(Consumer<PeqEngine.Calls> job, long ms) { HalThread.postDelayed("equalizer", g -> job.accept(calls(g.sound)), ms); }

    /** The vendor's service needs no handshake from this app. */
    @Override public boolean ready() { return true; }

    @Override public void onConnected(Runnable r) { sConnected = r; }

    @Override public long[] afterConnect(boolean first) { return first ? AFTER_START_MS.clone() : AFTER_RECONNECT_MS.clone(); }

    @Override public long[] afterWake() { return WakeReapply.screenOn(false); }

    private static PeqEngine.Calls calls(SoundHal g) {
        return new PeqEngine.Calls() {
            @Override public int band(int band, int gainTenthDb, int hz, int qTenth) throws Exception { return g.peqBand(band, gainTenthDb, hz, qTenth); }

            @Override public int enable(boolean on) throws Exception {
                sWroteAt = SystemClock.uptimeMillis();
                return g.peqEnable(on);
            }

            @Override public PeqEngine.Gate gate(boolean user, String why) {
                if (!user && PathSwitch.confirmed() == MediaPath.ARC) return PeqEngine.Gate.OTHER_OUTPUT;
                Boolean dts = null;
                Integer process = null;
                try {
                    dts = g.dtsEffects();
                    process = g.soundProcess();
                } catch (Exception e) {
                    Log.w(PeqEngine.TAG, why + ": " + e);
                }
                if (SoundState.eqUsable(process, dts)) return PeqEngine.Gate.LUMEN;
                Log.i(PeqEngine.TAG, why + ": not the Harman Kardon process (40=" + process + " 23=" + dts + "), nothing sent");
                return PeqEngine.Gate.VENDOR;
            }

            @Override public int mode(String why) {
                try {
                    return g.soundEffect();
                } catch (Exception e) {
                    Log.w(PeqEngine.TAG, why + ": 7 " + e);
                    return -1;
                }
            }
        };
    }
}
