// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.game.GameState;

import java.util.concurrent.Callable;

/**
 * What the stock manual geometry windows of the MT9681 family send around their keys, plain Java over {@link GeometryHal}
 * (host-tested, GeometrySessionTest), one instance per page on screen, its HAL thread only.
 * <ul>
 * <li>{@link #gameFast}: the common rule ({@link GeometryLimit}: 77 the speed, 148 the game mode, 34 the picture) before the auto
 * keystone, the corners, the zoom page, the screen displacement and the rotation; the page is refused with the stock
 * toast. The other items of the stock's lists never apply on these models: 3D (support_Trapezoid_3D 3 = keystone and 3D
 * together), auto keystone when ceiling mounted (unsupported_inversion_functions has no seventh item, so allowed),
 * giant screen and expert calibration (no such mode in their stock trees).</li>
 * <li>{@link #open} / {@link #key} / {@link #close}: KeyStoneWind and RotateWind show: 147(1), 7 read and 15(2, false)
 * when the auto keystone after a move is on; the first key that is not BACK: 185(true, 0); hide: 185(false, 0) when a
 * key came, 15(2, true) when it was paused, 147(0). KeyStoneWind.hideKstWind sends 185 first, RotateWind.hide last.
 * Each opening call is written down first ({@link GeometryOwed}), so a process that dies with the window open has its
 * closes sent at the next start.
 * Not sent, as on every other Lumen page: the closing generateLogoByTrapezoid(0) (DisplayManager 56, the boot logo
 * the vendor redraws by itself).</li>
 * </ul>
 */
public final class GeometrySession {
    /** The close order of the stock window: KeyStoneWind 185 first, RotateWind 185 last. */
    public enum Kind { KEYSTONE, ROTATION }

    private final GeometryHal h;
    private final Kind kind;
    private boolean open, keyed, akPaused;

    public GeometrySession(GeometryHal h, Kind kind) {
        this.h = h;
        this.kind = kind;
    }

    /** DisplayHelper.isGameKeystoneMutex: top speed, and a game picture or the game mode on. */
    public static boolean gameFast(GeometryHal h) { return gameFast(h::gameOption, h::pictureMode, h::gameProp); }

    /** The same over other clients. What the vendor does not answer refuses nothing. */
    public static boolean gameFast(Callable<Integer> speed, Callable<Integer> picture, Callable<int[]> game) {
        return GeometryLimit.now(new GeometryLimit.Vendor() {
            @Override public Integer speed() { return GeometryLimit.read(speed); }

            @Override public Boolean game(int at) { return GameState.running(GeometryLimit.read(game)); }

            @Override public Integer picture() { return GeometryLimit.read(picture); }
        }) != GeometryLimit.NONE;
    }

    /** The window shows (KeyStoneWind showKstWind / RotateWind showWind): 147(1), the move auto keystone paused. */
    public void open() throws Exception {
        if (open) return;
        open = true;
        keyed = false;
        GeometryOwed.owe(GeometryOwed.SCREEN);
        h.pushPullScreenState(1);
        akPaused = GeometryOwed.moveAkPaused() || h.moveAk();
        if (akPaused) {
            GeometryOwed.pauseMoveAk(GeometryOwed.MOVE_AK);
            h.moveAkTriggerSet(false);
        }
    }

    /** A key DOWN that is not BACK (stock isFirst): 185(true, 0) once per session. */
    public void key() throws Exception {
        if (!open || keyed) return;
        keyed = true;
        GeometryOwed.owe(GeometryOwed.prepare(GeometryHal.PREPARE_KEYSTONE));
        h.kstPrepare(true, GeometryHal.PREPARE_KEYSTONE);
    }

    /**
     * The window hides; each call is tried even when an earlier one fails, the first failure is thrown after. Order:
     * KeyStoneWind.hideKstWind 185, 15, 147; RotateWind.hide 147, 15, 185.
     */
    public void close() throws Exception {
        if (!open) return;
        open = false;
        String owedPrepare = GeometryOwed.prepare(GeometryHal.PREPARE_KEYSTONE);
        Call prepare = keyed ? paid(owedPrepare, () -> h.kstPrepare(false, GeometryHal.PREPARE_KEYSTONE)) : null;
        Call resume = akPaused ? () -> GeometryOwed.resumeMoveAk(GeometryOwed.MOVE_AK, () -> h.moveAkTriggerSet(true)) : null;
        Call screen = paid(GeometryOwed.SCREEN, () -> h.pushPullScreenState(0));
        keyed = false;
        akPaused = false;
        Call[] order = kind == Kind.KEYSTONE ? new Call[]{prepare, resume, screen} : new Call[]{screen, resume, prepare};
        Exception first = null;
        for (Call c : order) if (c != null) first = step(first, c);
        if (first != null) throw first;
    }

    private interface Call { void run() throws Exception; }

    /** The closing call, then its marker cleared (GeometryOwed); a call that throws keeps the marker. */
    private static Call paid(String key, Call c) {
        return () -> {
            c.run();
            GeometryOwed.paid(key);
        };
    }

    private static Exception step(Exception first, Call c) {
        try {
            c.run();
        } catch (Exception e) {
            if (first == null) return e;
        }
        return first;
    }
}
