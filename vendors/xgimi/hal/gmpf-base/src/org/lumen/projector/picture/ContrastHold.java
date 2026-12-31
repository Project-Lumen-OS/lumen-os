// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import android.content.Context;
import android.util.Log;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.PictureHoldPrefs;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.aipq.ThreeDOriginalFrame;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.Hal;
import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.GmpfBase;

/**
 * The user's option "Same contrast and DBLE everywhere" on the gmpf projectors (Z9X, RS 20, Z9X HB, Play 6): the one
 * engine org.lumen.aipq.PictureHold over the one table ContrastFields, the app's own preferences (PictureHoldPrefs, off
 * = stock: nothing read or written) and the same triggers as the MT9681 projectors': the GmTvManager event 5 "picturemode:N"
 * and event 0 "status:3" (AiScenePolicy, the vendor callback), the screen on, every HAL connection (the boot) and the
 * app's own picture mode write. Each trigger schedules the engine's checks on the family's HAL thread. The rows call
 * {@link #option}, {@link #chose} and {@link #mutex}. Where the family's stock refuses a row in a picture mode is its
 * own ContrastModes (one per HAL family). The same store, triggers and dynamic black serve the option Turn off DBLE in
 * 3D (org.lumen.aipq.ThreeDBlack, {@link #look}): the one run of 3D (display.StereoRun) hands every 3D it reads to it.
 * The same store, looks and triggers serve Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame):
 * display.HidlStereo switches it off before a 3D mode ({@link #frameOff}), a look with 3D off gives it back, on the row the
 * family names ({@link #useFrames}; none on a family without the original frame rate).
 */
public final class ContrastHold {
    private ContrastHold() {}

    private static final String TAG = "LumenAiPq";
    /** The held settings (ContrastFields), as the rows name them. */
    public static final String AI = ContrastFields.AI, BLACK = ContrastFields.BLACK, LOCAL = ContrastFields.LOCAL,
            DYNAMIC = ContrastFields.DYNAMIC;
    private static volatile PictureHold sHold = new PictureHold(null);
    private static volatile ThreeDBlack s3d = new ThreeDBlack(sHold, null);
    private static volatile ThreeDOriginalFrame sFrame = new ThreeDOriginalFrame(null);

    /** A family's original frame rate row of Turn off Original frame rate in 3D on its clients, null where it has none. */
    public interface Frames { ThreeDOriginalFrame.Frame of(GmpfBase<?> g, Gmpf2Base<?> g2); }

    private static volatile Frames sFrames = (g, g2) -> null;

    /** App start, once (AiScenePolicy.install): the app's preferences (null context: off, nothing stored). */
    public static void install(Context c) {
        PictureHold.Store s = c == null ? null : new PictureHoldPrefs(c);
        PictureHold h = new PictureHold(s);
        sFrame = new ThreeDOriginalFrame(s);
        s3d = new ThreeDBlack(h, s);
        sHold = h;
    }

    /** App start (the family's stock rules): its original frame rate row of Turn off Original frame rate in 3D. */
    public static void useFrames(Frames f) { sFrames = f; }

    /** Whether the option is on (any thread). */
    public static boolean on() { return sHold.on(); }

    /** Whether Turn off DBLE in 3D is on (any thread). */
    public static boolean on3d() { return s3d.on(); }

    /** This projector's table on its HAL clients (HAL thread). */
    public static PictureHold.Field[] table(GmpfBase<?> g, Gmpf2Base<?> g2) {
        return ContrastFields.table(g, g2, ContrastModes::writable, s3d);
    }

    /** Whether this projector holds any setting (HAL thread, no vendor call): the option's row is shown then. */
    public static boolean offered(GmpfBase<?> g, Gmpf2Base<?> g2) { return table(g, g2).length > 0; }

    /**
     * The option's row (main thread): stored now (off forgets the held values); on, the HAL thread then takes every
     * setting as it is on screen. False when the store did not take it.
     */
    public static boolean option(boolean on) {
        if (!sHold.option(on, ContrastFields.shapes())) return false;
        Log.i(TAG, "contrast hold: option " + (on ? "on" : "off"));
        if (on) Hal.run((g, g2) -> sHold.option(true, table(g, g2)));
        return true;
    }

    /** HAL thread, right after the user's write on a held setting's own row: its value (read back) is the held one. */
    public static void chose(String field, GmpfBase<?> g, Gmpf2Base<?> g2) {
        if (!sHold.on()) return;
        PictureHold.Field f = ContrastFields.field(field, g, g2, ContrastModes::writable, s3d);
        if (f == null) return;
        try {
            sHold.chose(f);
        } catch (Exception e) {
            Log.w(TAG, "contrast hold: " + field + " not read: " + e);   // the value held before stays
        }
    }

    /**
     * HAL thread, right after the user's own change of a setting stock keeps apart from dynamic black (the vendor's
     * DB_OFF: light level, colour temperature, Boost, colour space, wall colour): the dynamic black now on screen is
     * the held one. The user's last change wins, as stock: a check never turns dynamic black back on over it, which
     * would put the light back to its maximum (LumensLevelMax:setDBon) or drop the wall colour (AC_OFF:setDBon).
     */
    public static void mutex(GmpfBase<?> g, Gmpf2Base<?> g2) { chose(BLACK, g, g2); }

    /** A GmTvManager event (the vendor's binder thread): the checks of a trigger. */
    public static void onTvEvent(int type, String msg) { sHold.onTvEvent(type, msg, ContrastHold::later); }

    /** The screen on, a HAL connection (the boot) or the app's own picture mode write: the checks. */
    public static void trigger() { sHold.screenOn(ContrastHold::later); }

    private static void later(long ms) { Hal.runDelayed((g, g2) -> check(g, g2), ms); }

    /**
     * The row of Turn off DBLE in 3D (HAL thread): stored; on, a 3D that is on already is looked at now (DBLE off).
     * False when the store did not take it.
     */
    public static boolean option3d(boolean on, GmpfBase<?> g, Gmpf2Base<?> g2) {
        if (!s3d.option(on)) return false;
        Log.i(TAG, "dble in 3d: option " + (on ? "on" : "off"));
        if (on) look(read3d(g), g, g2);
        return true;
    }

    /** Whether Turn off Original frame rate in 3D is on (any thread). */
    public static boolean onFrame3d() { return sFrame.on(); }

    /** The row of Turn off Original frame rate in 3D (any thread): stored; off keeps what is owed. False when not stored. */
    public static boolean optionFrame3d(boolean on) {
        if (!sFrame.option(on)) return false;
        Log.i(TAG, "original frame rate in 3d: option " + (on ? "on" : "off"));
        return true;
    }

    /**
     * HAL thread, before a 3D mode is sent: whether Turn off Original frame rate in 3D takes the original frame rate off
     * first (the option on, the family's row): the stock refusal of 3D while it is on then gives way to {@link #frameOff}.
     */
    public static boolean frameGivesWay(GmpfBase<?> g, Gmpf2Base<?> g2) {
        return sFrame.on() && sFrames.of(g, g2) != null;
    }

    /**
     * HAL thread, a 3D mode about to be sent, every other stock refusal passed: the original frame rate off with its row's
     * setter when it is on (ThreeDOriginalFrame.before3d: WRITTEN, SAME, SKIPPED, FAILED = it stays on).
     */
    public static int frameOff(GmpfBase<?> g, Gmpf2Base<?> g2) {
        int r = sFrame.before3d(sFrames.of(g, g2));
        if (r >= PictureHold.WRITTEN) {
            Log.i(TAG, "original frame rate in 3d: " + (r == PictureHold.FAILED ? "not switched off" : "off for 3D"));
        }
        return r;
    }

    /** HAL thread: the user has reset the dynamic black, in the picture on screen or {@code everywhere}: Turn off DBLE in 3D owes nothing of it there any more. */
    public static void blackReset(GmpfBase<?> g, Gmpf2Base<?> g2, boolean everywhere) {
        ThreeDBlack.Setting d = ContrastFields.dble3d(g, g2, ContrastModes::writable);
        if (everywhere) s3d.choseEverywhere();
        else if (d != null) s3d.chose(d);
    }

    /** HAL thread: the 3D now (IGmpf 192 / 193 as stock get3dModeToResult), null when a read fails. */
    public static ThreeDMode read3d(GmpfBase<?> g) {
        try {
            return ThreeDMode.read(g.getCurrent3DFormat(), g.is3DTo2DEnabled());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * HAL thread: the 3D read now ({@code m}, null when unread) for Turn off DBLE in 3D: DBLE off with its row's setter
     * when glasses 3D starts, given back on its key when it ends (ThreeDBlack.look); then Turn off Original frame rate in
     * 3D ({@link #lookFrame}).
     */
    public static void look(ThreeDMode m, GmpfBase<?> g, Gmpf2Base<?> g2) {
        ThreeDBlack.Setting d = m == null ? null : ContrastFields.dble3d(g, g2, ContrastModes::writable);
        if (d != null) {
            int r = s3d.look(m.glasses(), d);
            if (r >= PictureHold.WRITTEN) {
                Log.i(TAG, "dble in 3d: " + (r == PictureHold.FAILED ? "a write failed" : m.glasses() ? "off for 3D" : "given back"));
            }
        }
        lookFrame(m, g, g2);
    }

    /** HAL thread: with 3D off ({@code m}) the original frame rate Lumen owes given back (ThreeDOriginalFrame.look). */
    private static void lookFrame(ThreeDMode m, GmpfBase<?> g, Gmpf2Base<?> g2) {
        int r = sFrame.look(m == null ? null : m.on(), sFrames.of(g, g2));
        if (r >= PictureHold.WRITTEN) {
            Log.i(TAG, "original frame rate in 3d: " + (r == PictureHold.FAILED ? "not given back yet" : "given back"));
        }
    }

    /**
     * HAL thread: one check after a trigger: Turn off DBLE in 3D first (while it has work; Turn off Original frame rate
     * in 3D while it owes the original frame rate), then the held settings.
     */
    static void check(GmpfBase<?> g, Gmpf2Base<?> g2) {
        if (s3d.active()) look(read3d(g), g, g2);
        else if (sFrame.owes()) lookFrame(read3d(g), g, g2);
        int r = sHold.checkAll(table(g, g2));
        if (r >= PictureHold.WRITTEN) {
            Log.i(TAG, "contrast hold: " + (r == PictureHold.WRITTEN ? "written back" : "a check failed"));
        }
    }
}
