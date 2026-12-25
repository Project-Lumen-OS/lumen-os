// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.GmpfBase;

import java.util.Arrays;

/**
 * The equalizer of the built-in speaker, which the stock firmware does not have: the one that stores the user's curve,
 * decides when it is written, and writes it. What a projector can do is its {@link PeqProfile}, how its vendor is asked
 * its {@link Vendor}; {@link #get} is null on a projector without an equalizer.
 *
 * <p>The vendor's PEQ (IGmpf 50 sets one of 13 bands, 51 turns them on) sits on the way to the amplifier of the built-in
 * speaker, so it also covers HDMI, and Bluetooth, ARC and USB do not pass it. It has no getter: the answer to 50 and 51
 * is all there is to confirm a write. A curve is written whole, the bands beyond it at 0 dB, and 51(true) only after all
 * 13 were taken. The vendor turns the PEQ off when its sound process changes, at its own restore after a start and a
 * wake, when the sound comes back to the speaker, and with its process. So the curve is written again after each of
 * these, once, and a second time only when the vendor refused it.
 *
 * <p>Never 45 to 49: they set the limiter and the volume. Vendor calls run on the HAL thread, the user's changes come on
 * the main thread.
 */
public final class PeqEngine {
    static final String TAG = "LumenEq";
    private static final String ON = "enabled_by_us";
    private static final int IDLE_HZ = 1_000;
    /** The same curve is not written again within this time: each write loads the DSP and may click. */
    private static final long JUST_SENT_MS = 1_500;
    /** The user holds an arrow: one write for all of it. */
    private static final long USER_MS = 200;

    /** Who has the bands of the PEQ now. */
    public enum Gate {
        LUMEN,
        /** Nobody hears them: the sound goes elsewhere. */
        OTHER_OUTPUT,
        /** The vendor's own tuning, so what Lumen wrote is gone. */
        VENDOR
    }

    /** How the vendor of a projector is asked, on the HAL thread. */
    public interface Vendor {
        /** Who has the bands; {@code user}: the user changes the curve right now. */
        Gate gate(GmpfBase<?> g, boolean user, String why);

        /** The sound mode, asked where every mode has its curve. */
        int mode(GmpfBase<?> g, String why);

        /** How long after the connection to the vendor the curve is written again, {@code first}: of this process. */
        long[] afterConnect(boolean first);

        /** The same after a wake. */
        long[] afterWake();
    }

    /** What the user chose for a sound mode. */
    public static final class Setting {
        public final int preset;
        private final int[] curve;

        private Setting(int preset, int[] curve) {
            this.preset = preset;
            this.curve = curve;
        }

        /** Half decibels per band. */
        public int[] curve() { return curve.clone(); }
    }

    private static PeqEngine sEngine;

    public final PeqProfile profile;
    private final Context app;
    private final Vendor vendor;
    private boolean userQueued;

    // HAL thread
    private boolean connected;
    private int[] sent;
    private long sentAt;

    private PeqEngine(Context app, PeqProfile profile, Vendor vendor) {
        this.app = app;
        this.profile = profile;
        this.vendor = vendor;
    }

    /** At the start of the app, no vendor call. */
    public static synchronized PeqEngine install(Context c, PeqProfile profile, Vendor vendor) {
        if (sEngine != null) return sEngine;
        PeqEngine e = new PeqEngine(c.getApplicationContext(), profile, vendor);
        Hal.addConnectedListener(e::connected);
        e.app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent i) {
                for (long ms : vendor.afterWake()) e.again("screen on", ms);
            }
        }, new IntentFilter(Intent.ACTION_SCREEN_ON), null, Ui.main(), Context.RECEIVER_EXPORTED);
        sEngine = e;
        return e;
    }

    /** Null on a projector without an equalizer. */
    public static synchronized PeqEngine get() { return sEngine; }

    /** HAL thread, right after a call of Lumen that may have turned the PEQ off (27, 42, 61). */
    public static void afterVendorCall(GmpfBase<?> g, String why) {
        PeqEngine e = get();
        if (e != null) e.apply(g, why, EqWrite.Reason.VENDOR_CALL);
    }

    // ------------------------------------------------------------------ what the user chose
    public Setting setting(int mode) {
        int preset = PeqProfile.FLAT;
        int[] own = new int[profile.bands()];
        try {
            SharedPreferences p = prefs();
            preset = p.getInt(key("preset", mode), PeqProfile.FLAT);
            String csv = profile.own() ? p.getString(key("custom", mode), null) : null;
            if (csv != null) own = profile.within(Arrays.stream(csv.split(",")).map(String::trim).mapToInt(Integer::parseInt).toArray());
        } catch (RuntimeException e) {
            Log.w(TAG, "stored curve of mode " + mode + ": " + e);
        }
        if (preset < 0 || preset >= profile.choices()) preset = PeqProfile.FLAT;
        if (preset != profile.custom()) return new Setting(preset, profile.preset(preset));
        return new Setting(preset, profile.allowed(own) ? own : new int[profile.bands()]);
    }

    /** A preset, or {@link PeqProfile#custom} for the curve that the user drew before. */
    public void choose(int mode, int preset) {
        if (!profile.hasMode(mode) || preset < 0 || preset >= profile.choices()) return;
        prefs().edit().putInt(key("preset", mode), preset).apply();
        changed();
    }

    /** A curve of the user; one that equals a preset shows as that preset. */
    public void draw(int mode, int[] half) {
        int[] c = profile.within(half);
        if (!profile.hasMode(mode) || !profile.allowed(c)) return;
        StringBuilder csv = new StringBuilder();
        for (int v : c) csv.append(csv.length() == 0 ? "" : ",").append(v);
        prefs().edit().putString(key("custom", mode), csv.toString()).putInt(key("preset", mode), profile.match(c)).apply();
        changed();
    }

    private String key(String what, int mode) { return profile.perMode() ? what + "_" + mode : what; }

    private SharedPreferences prefs() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences(profile.store, Context.MODE_PRIVATE);
    }

    /** Main thread. */
    private void changed() {
        if (userQueued) return;
        userQueued = true;
        Ui.main().postDelayed(() -> {
            userQueued = false;
            Hal.run((g, g2) -> apply(g, "user", EqWrite.Reason.USER));
        }, USER_MS);
    }

    // ------------------------------------------------------------------ what takes the curve away
    private void connected() {
        boolean first = !connected;
        connected = true;
        if (!first) lost();
        for (long ms : vendor.afterConnect(first)) again("connected", ms);
    }

    /** Any thread: in {@code ms} the curve is written again, if it is needed. */
    public void again(String why, long ms) { again(why, ms, 0); }

    private void again(String why, long ms, int attempt) {
        Hal.runDelayed((g, g2) -> {
            if (!Hal.isHandshakeDone()) {
                Log.i(TAG, why + ": the vendor's start is not over, skipped");
                return;
            }
            int outcome = apply(g, why, EqWrite.Reason.AGAIN);
            if (WakeReapply.retry(outcome, attempt)) again(why + " (once more, the vendor refused)", WakeReapply.RETRY_MS, attempt + 1);
        }, ms);
    }

    // ------------------------------------------------------------------ HAL thread
    /** Lumen turned the PEQ on. It is stored: a restart of the app leaves the vendor's process as it is. */
    private boolean on() { return prefs().getBoolean(ON, false); }

    private void on(boolean now) {
        if (now != on()) prefs().edit().putBoolean(ON, now).apply();
    }

    /** What was written is gone. */
    private void lost() {
        on(false);
        sent = null;
    }

    /** One of the outcomes of {@link WakeReapply}. */
    private int apply(GmpfBase<?> g, String why, EqWrite.Reason reason) {
        try {
            // one curve for all and nothing to do for it: not even a read
            if (!profile.perMode() && EqWrite.of(reason, PeqProfile.flat(setting(PeqProfile.ANY_MODE).curve), on(), false) == EqWrite.NOTHING) {
                return WakeReapply.NOTHING;
            }
            Gate gate = vendor.gate(g, reason == EqWrite.Reason.USER, why);
            if (gate != Gate.LUMEN) {
                if (gate == Gate.VENDOR || reason == EqWrite.Reason.VENDOR_CALL) lost();
                return WakeReapply.NOTHING;
            }
            int mode = profile.perMode() ? vendor.mode(g, why) : PeqProfile.ANY_MODE;
            if (!profile.hasMode(mode)) {
                Log.i(TAG, why + ": no curve for sound mode " + mode + ", nothing sent");
                return WakeReapply.NOTHING;
            }
            Setting chosen = setting(mode);
            int[] tenths = profile.sent(chosen.curve);
            long now = SystemClock.elapsedRealtime();
            boolean justSent = Arrays.equals(sent, tenths) && now - sentAt < JUST_SENT_MS;
            switch (EqWrite.of(reason, PeqProfile.flat(chosen.curve), on(), justSent)) {
                case OFF: return off(g, why, mode);
                case CURVE: return curve(g, why, mode, tenths, now);
                default: return WakeReapply.NOTHING;
            }
        } catch (Exception e) {
            Log.w(TAG, why + ": " + e);
            return WakeReapply.NOTHING;                                 // no answer: the next connection writes it
        }
    }

    private int off(GmpfBase<?> g, String why, int mode) throws Exception {
        int r = g.setPeqEnabled(false);
        Log.i(TAG, why + ": mode " + mode + " flat, 51(false) -> " + r);
        lost();
        return r == 1 ? WakeReapply.WRITTEN : WakeReapply.REFUSED;
    }

    private int curve(GmpfBase<?> g, String why, int mode, int[] tenths, long now) throws Exception {
        for (int b = 1; b <= GmpfBase.PEQ_BANDS; b++) {
            boolean used = b <= tenths.length;
            int r = g.setPeqBand(b, used ? tenths[b - 1] : 0, used ? profile.centre(b - 1) : IDLE_HZ, PeqProfile.Q_TENTH);
            if (r != 1) {
                Log.w(TAG, why + ": mode " + mode + ", band " + b + " -> " + r + ", stopped before 51");
                return WakeReapply.REFUSED;
            }
        }
        int r = g.setPeqEnabled(true);
        on(r == 1);
        sent = r == 1 ? tenths : null;
        sentAt = now;
        Log.i(TAG, why + ": mode " + mode + ", " + Arrays.toString(tenths) + " (0.1 dB), 51(true) -> " + r);
        return r == 1 ? WakeReapply.WRITTEN : WakeReapply.REFUSED;
    }
}
