// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Marks;
import org.lumen.projector.Ui;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The lamp of the Play 6 while a page has put it out (the ambient light without a colour, the speaker mode). It is lit again when the
 * page ends. The mark is on the disk before the lamp goes out, in the page's own preference file, so a projector whose app died meanwhile
 * does not stay dark: its next connection lights the lamp. Without the mark the lamp stays on, under a black page. The mark goes once the
 * lamp reads on ({@link #lit}), whoever has lit it. Main thread; the calls themselves are those of {@link Lamp}.
 */
public final class LampLoan {
    /** The key of the mark in the page's file (stored since Lumen OS 1.0.6, never renamed). */
    private static final String KEY = "lamp_off";
    private static final long RECOVER_DELAY_MS = 6_000;

    /** The loans whose lamp a dead page may have left out, each with its file. Main thread. */
    private static final Map<LampLoan, Supplier<SharedPreferences>> LOANS = new LinkedHashMap<>();

    private final String tag, page;
    private boolean out;
    /** Counts what was asked of the lamp: a mark that comes back from the disk later than that puts nothing out. */
    private int asked;

    /** {@code page}: the word for it in the log. */
    public LampLoan(String tag, String page) { this.tag = tag; this.page = page; }

    /** The page has put the lamp out. */
    public boolean out() { return out; }

    /** Some page has. Main thread. */
    static boolean anyOut() { return LOANS.keySet().stream().anyMatch(LampLoan::out); }

    public void putOut(SharedPreferences file) {
        out = true;
        final int mine = ++asked;
        Marks.keepThen(file, e -> e.putBoolean(KEY, true), kept -> {
            if (mine != asked) {
                if (!out) lit(file);                                  // the lamp never went out
                return;
            }
            if (kept) {
                Lamp.off(page, on -> Log.i(tag, "lamp off -> 196 reads " + on));
            } else {
                out = false;
                Log.w(tag, "the mark is not on the disk: the lamp stays on");
            }
        }, KEY);
    }

    /** Lit again, if the page has put it out; a standby or a sleep that has begun keeps it out and lights it at its own end. */
    public void giveBack(SharedPreferences file, String why) {
        if (!out) return;
        out = false;
        asked++;
        if (StandbyState.isActive() || ScreenState.now(Hal.app()).isOff()) return;       // its end finds the lamp lit, and pays the mark
        Lamp.on(page + " " + why, on -> Log.i(tag, "lamp on (" + why + ") -> 196 reads " + on));
    }

    /** The lamp reads on: nobody owes it any more. Main thread. */
    static void lit() {
        LOANS.forEach((loan, file) -> { if (!loan.out) lit(file.get()); });
    }

    private static void lit(SharedPreferences file) {
        if (file.getBoolean(KEY, false)) Marks.paid(file, e -> e.putBoolean(KEY, false));
    }

    /** Once, at the start gate: a lamp that a dead page left out is lit after every connection to the vendor, unless the page is {@code open}. */
    public void recover(Supplier<SharedPreferences> file, BooleanSupplier open) {
        LOANS.put(this, file);
        Hal.addConnectedListener(() -> Ui.main().postDelayed(() -> {
            if (open.getAsBoolean() || !file.get().getBoolean(KEY, false) || StandbyState.isActive()) return;
            out = false;                                              // whoever put it out is gone
            Log.w(tag, "connect: the lamp was left out: on again");
            Lamp.on(page + " recovery", null);
        }, RECOVER_DELAY_MS));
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
