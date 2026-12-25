// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.game.GameState;

/**
 * What the stock manual geometry windows of the X50 family send around their keys, plain Java over {@link GeometryHal}
 * (host-tested, GeometrySessionTest), one instance per page on screen, its HAL thread only.
 * <ul>
 * <li>{@link #gameFast}: the stock check before the auto keystone, the corners, the zoom page, the screen displacement
 * and the rotation (assets/platform/common.json mutex lists autoKeystone, manualKeystone, pictureZoom,
 * zoomDisplacement, screenRotation, item gameModeFast = DisplayHelper.isGameKeystoneMutex: 77 reads top speed (2 or 3)
 * and the picture is a game one (34 reads 4) or the game mode runs (148 state 0)); the page is refused with the stock
 * toast. The other items of those lists never apply on these models: 3D (support_Trapezoid_3D 3 = keystone and 3D
 * together), auto keystone when ceiling mounted (unsupported_inversion_functions has no seventh item, so allowed),
 * giant screen and expert calibration (no such mode in their stock trees).</li>
 * <li>{@link #open} / {@link #key} / {@link #close}: KeyStoneWind and RotateWind show: 147(1), 7 read and 15(2, false)
 * when the auto keystone after a move is on; the first key that is not BACK: 185(true, 0); hide: 185(false, 0) when a
 * key came, 15(2, true) when it was paused, 147(0). KeyStoneWind.hideKstWind sends 185 first, RotateWind.hide last.
 * Each opening call is written down first ({@link GeometryOwed}), so a process that dies with the window open has its
 * closes sent at the next start.
 * Not sent, as on every other Lumen page: the closing generateLogoByTrapezoid(0) (DisplayManager 56, the boot logo
 * the vendor redraws by itself; README.md).</li>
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
    public static boolean gameFast(GeometryHal h) throws Exception {
        return gameFast(h.gameOption(), h::pictureMode, h::gameProp);
    }

    public interface IntRead { int get() throws Exception; }

    public interface PropRead { int[] get() throws Exception; }

    /** The same check from the 77 option already read; 34 and 148 are read only at top speed, in that order. */
    public static boolean gameFast(int option, IntRead pictureMode, PropRead prop) throws Exception {
        if (!GameState.topSpeed(option)) return false;
        if (pictureMode.get() == GeometryHal.PICTURE_GAME) return true;
        return GameState.running(prop.get());
    }

    boolean isOpen() { return open; }

    /** The window shows (KeyStoneWind showKstWind / RotateWind showWind): 147(1), the move auto keystone paused. */
    public void open() throws Exception {
        if (open) return;
        open = true;
        keyed = false;
        GeometryOwed.owe(GeometryOwed.SCREEN);
        h.pushPullScreenState(1);
        akPaused = h.moveAk();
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
