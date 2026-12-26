// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The lamp of the Play 6 while a page has put it out (the ambient light without a colour, the speaker mode). It is lit again when the
 * page ends. The mark is stored before the lamp goes out, in the page's own preference file, so a projector whose app died meanwhile
 * does not stay dark: its next connection lights the lamp. Main thread; the calls themselves are those of {@link Lamp}.
 */
public final class LampLoan {
    /** The key of the mark in the page's file (stored since Lumen OS 1.0.6, never renamed). */
    private static final String KEY = "lamp_off";
    private static final long RECOVER_DELAY_MS = 6_000;

    private final String tag, page;
    private boolean out;

    /** {@code page}: the word for it in the log. */
    public LampLoan(String tag, String page) { this.tag = tag; this.page = page; }

    /** The page has put the lamp out. */
    public boolean out() { return out; }

    public void putOut(SharedPreferences file) {
        out = true;
        mark(file, true);
        Lamp.off(page, on -> Log.i(tag, "lamp off -> 196 reads " + on));
    }

    /** Lit again, if the page has put it out; a standby or a sleep that has begun keeps it out and lights it at its own end. */
    public void giveBack(SharedPreferences file, String why) {
        if (!out) return;
        out = false;
        if (StandbyState.isActive() || ScreenState.now(Hal.app()).isOff()) { mark(file, false); return; }
        Lamp.on(page + " " + why, on -> {
            Log.i(tag, "lamp on (" + why + ") -> 196 reads " + on);
            if (Boolean.TRUE.equals(on) && !out) mark(file, false);
        });
    }

    /** Once, at the start gate: a lamp that a dead page left out is lit after every connection to the vendor, unless the page is {@code open}. */
    public void recover(Supplier<SharedPreferences> file, BooleanSupplier open) {
        Hal.addConnectedListener(() -> Ui.main().postDelayed(() -> {
            if (open.getAsBoolean() || !file.get().getBoolean(KEY, false)) return;
            if (StandbyState.isActive()) { mark(file.get(), false); return; }
            Log.w(tag, "connect: the lamp was left out: on again");
            Lamp.on(page + " recovery", on -> { if (Boolean.TRUE.equals(on)) mark(file.get(), false); });
        }, RECOVER_DELAY_MS));
    }

    private void mark(SharedPreferences file, boolean on) {
        try { file.edit().putBoolean(KEY, on).commit(); } catch (Throwable t) { Log.w(tag, "mark: " + t); }
    }

    /** A page's own file; it is there before the user has unlocked the projector. */
    public static SharedPreferences file(Context c, String name) {
        Context app = c.getApplicationContext();
        try {
            return app.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return app.getSharedPreferences(name, Context.MODE_PRIVATE);
        }
    }
}
