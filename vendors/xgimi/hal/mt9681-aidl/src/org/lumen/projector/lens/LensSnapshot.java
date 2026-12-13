// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.lens;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stored lens position as Lumen keeps it beside the vendor's, for the per-position option "restore without autofocus"
 * (ux2-1213; AVS TITAN owners: the recall focuses even when only the shift changed). The vendor's recall
 * (ProjectorFocusManager 107, libxgimi v1.3.44 NimbleOpt_Process::executeNimbleOpticalPos) always ends in an autofocus
 * (Request_Xlab_Trigger_AF = AF2_Process::startAutoFocusBlocking, no flag skips it), and the values it stored cannot be
 * read back (111 lists ids and names only). So Lumen reads the same values with the stock pages' own reads whenever a
 * position is saved on the page, and puts them back in the vendor's order (runToNimbleOpticalPosByMemory): the zoom, the
 * lens shift (9 then 10 to the stored hall values, then the wait for the stop), the iris, the light level, the four
 * keystone corners; no autofocus. A value the unit could not read (no iris, a failed read) is left as it is. The family
 * gives the lens through {@link Lens} (its HAL calls, the MT9681 adapter's LensMemory.lens); plain Java, host-tested
 * (test/GeometryTest, LensRecall).
 */
public final class LensSnapshot {
    /** A value that was not read (a unit without an iris, a read that failed): restore leaves it. */
    public static final int NONE = Integer.MIN_VALUE;
    /** A shift axis counts as arrived within this many hall units of its aim (the readings jitter by a few units). */
    public static final int HALL_NEAR = 30;
    /** The factory limits of a hall value (the vendor's tiltshift.ini, -5000 .. 5000). */
    public static final int HALL_MIN = -5000, HALL_MAX = 5000;
    /** One read of a moving motor every POLL_MS, at most WAIT_MS per motor (the vendor's waitTiltShiftStop(30000)). */
    public static final long POLL_MS = 200;
    public static final long WAIT_MS = 30_000;
    /** The text format of one position (the store), its first word. */
    public static final String FORMAT = "s1";

    private static final Pattern HALLS = Pattern.compile(
            "Hor hall (-?\\d+), step (-?\\d+); ver hall (-?\\d+), step (-?\\d+)");

    /** The two axes of the lens shift. */
    public enum Axis { H, V }

    /** The lens of one unit: the stock pages' reads and moves, each a vendor call of the family (its HAL thread). */
    public interface Lens {
        /** The zoom page's session around the zoom moves: open, close. */
        void zoomStart() throws Exception;

        void zoomFinish() throws Exception;

        /** {mode, optical step, digital step} as the zoom page reads them. */
        int[] zoomStep() throws Exception;

        /** {mode, limit zone} of the zoom's limit position. */
        int[] zoomLimitStep() throws Exception;

        /** A zoom move: below zero = refused. */
        int zoomOptical(int step) throws Exception;

        int zoomDigital(int step) throws Exception;

        int zoomLimit(int zone) throws Exception;

        /** Both shift axes' hall values and steps in the vendor's text (see {@link #halls}). */
        String shiftHalls() throws Exception;

        /** One shift axis runs to a hall value; false = refused. */
        boolean shiftAim(Axis axis, int hall) throws Exception;

        int irisLevel() throws Exception;

        void irisLevelSet(int level) throws Exception;

        int lightLevel() throws Exception;

        /** The family's light levels hold this one (a stored value of another range is left). */
        boolean lightTakes(int level);

        void lightLevelSet(int level) throws Exception;

        /** x, y of the four keystone corners, null when the keystone is not in the four-point mode. */
        int[] corners() throws Exception;

        /** The four corners into the grid the unit has now, checked as the corner page checks; true when they stand. */
        boolean cornersBack(int[] corners) throws Exception;
    }

    public final int optical, digital, limit, hallH, hallV, iris, light;
    /** x, y of the four corners, null when the corners were not read in the four-point mode. */
    private final int[] corners;

    public LensSnapshot(int optical, int digital, int limit, int hallH, int hallV, int iris, int light, int[] corners) {
        this.optical = optical;
        this.digital = digital;
        this.limit = limit;
        this.hallH = hallH;
        this.hallV = hallV;
        this.iris = iris;
        this.light = light;
        this.corners = corners == null || corners.length != 8 ? null : corners.clone();
    }

    /** The sleeps of the waits (a real sleep on the device, a clock in the tests). */
    public interface Clock {
        long now();

        void sleep(long ms) throws InterruptedException;
    }

    public static final Clock REAL = new Clock() {
        @Override public long now() { return System.currentTimeMillis(); }

        @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
    };

    // ------------------------------------------------------------------ read (the page's save)

    /**
     * Where the lens stands now, read as the stock pages read it: the zoom steps, the limit position, the shift halls,
     * the iris, the light level, the keystone corners; each read on its own (one failing leaves NONE). Null when neither
     * the zoom nor the shift could be read: such a position has nothing to restore.
     */
    public static LensSnapshot read(Lens h) {
        int opt = NONE, dig = NONE, lim = NONE, hh = NONE, hv = NONE, iris = NONE, light = NONE;
        int[] c = null;
        try {
            int[] s = h.zoomStep();
            if (s != null && s.length >= 3) {
                opt = s[1];
                dig = s[2];
            }
        } catch (Exception e) {
            // the zoom stays
        }
        try {
            int[] l = h.zoomLimitStep();
            if (l != null && l.length >= 2) lim = l[1];
        } catch (Exception e) {
            // no limit zone read: restored as none
        }
        try {
            int[] hs = halls(h.shiftHalls());
            if (hs != null) {
                hh = hs[0];
                hv = hs[1];
            }
        } catch (Exception e) {
            // the shift stays
        }
        try {
            iris = h.irisLevel();
        } catch (Exception e) {
            // a unit without the iris
        }
        try {
            light = h.lightLevel();
        } catch (Exception e) {
            // no light level read
        }
        try {
            c = h.corners();
        } catch (Exception e) {
            // the corners stay
        }
        if (opt == NONE && hh == NONE) return null;
        return new LensSnapshot(opt, dig, lim, hh, hv, iris, light, c);
    }

    /** The vendor's text: {hall H, hall V}, null when it is not that format or a hall lies outside the factory limits. */
    public static int[] halls(String text) {
        if (text == null) return null;
        Matcher m = HALLS.matcher(text);
        if (!m.find()) return null;
        int h = Integer.parseInt(m.group(1)), v = Integer.parseInt(m.group(3));
        if (h < HALL_MIN || h > HALL_MAX || v < HALL_MIN || v > HALL_MAX) return null;
        return new int[] {h, v};
    }

    // ------------------------------------------------------------------ restore (OK on a position, the API's recall)

    /**
     * Puts the position back without an autofocus, in the vendor's order; every part runs even when an earlier one
     * failed. True when every part that has a value went through (the vendor answered and the motors arrived).
     */
    public boolean restore(Lens h, Clock clock) throws InterruptedException {
        boolean ok = zoom(h, clock);
        ok &= shift(h, clock);
        if (iris != NONE) {
            try {
                if (h.irisLevel() != iris) h.irisLevelSet(iris);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                ok = false;
            }
        }
        if (light != NONE && h.lightTakes(light)) {
            try {
                if (h.lightLevel() != light) h.lightLevelSet(light);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                ok = false;
            }
        }
        if (corners != null) ok &= corners(h);
        return ok;
    }

    /**
     * The zoom page's own calls in its session (open, the moves, close): out of a limit zone first, the optical step,
     * into the stored limit zone, the digital step; then the step reads until the optical step arrived.
     */
    private boolean zoom(Lens h, Clock clock) throws InterruptedException {
        if (optical == NONE) return true;
        boolean ok = true;
        try {
            h.zoomStart();
            int[] s = h.zoomStep();
            int[] l = h.zoomLimitStep();
            int curLim = l != null && l.length >= 2 ? l[1] : 0;
            int want = limit == NONE ? 0 : limit;
            if (curLim != 0 && curLim != want) ok &= h.zoomLimit(0) >= 0;
            if (s == null || s.length < 3 || s[1] != optical) ok &= h.zoomOptical(optical) >= 0;
            if (want != 0 && curLim != want) ok &= h.zoomLimit(want) >= 0;
            if (digital != NONE && (s == null || s.length < 3 || s[2] != digital)) ok &= h.zoomDigital(digital) >= 0;
            long end = clock.now() + WAIT_MS;
            while (ok) {                                             // a refused step: no wait for a move that never comes
                int[] now = h.zoomStep();
                if (now != null && now.length >= 3 && now[1] == optical) break;
                if (clock.now() >= end) {
                    ok = false;
                    break;
                }
                clock.sleep(POLL_MS);
            }
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            ok = false;
        } finally {
            try {
                h.zoomFinish();
            } catch (Exception e) {
                ok = false;
            }
        }
        return ok;
    }

    /**
     * H then V to the stored halls (the vendor's own recall moves, no compensation after: the stored corners follow),
     * then the hall reads until both arrived.
     */
    private boolean shift(Lens h, Clock clock) throws InterruptedException {
        if (hallH == NONE || hallV == NONE) return true;
        boolean ok = true;
        try {
            int[] at = halls(h.shiftHalls());
            boolean moveH = at == null || Math.abs(at[0] - hallH) > HALL_NEAR;
            boolean moveV = at == null || Math.abs(at[1] - hallV) > HALL_NEAR;
            if (!moveH && !moveV) return true;
            if (moveH) ok &= h.shiftAim(Axis.H, hallH);
            if (moveV) ok &= h.shiftAim(Axis.V, hallV);
            long end = clock.now() + WAIT_MS;
            while (ok) {                                             // a refused aim: no wait for a move that never comes
                int[] now = halls(h.shiftHalls());
                if (now != null && Math.abs(now[0] - hallH) <= HALL_NEAR && Math.abs(now[1] - hallV) <= HALL_NEAR) break;
                if (clock.now() >= end) {
                    ok = false;
                    break;
                }
                clock.sleep(POLL_MS);
            }
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            ok = false;
        }
        return ok;
    }

    /** The four corners back (four-point mode only). */
    private boolean corners(Lens h) {
        try {
            return h.cornersBack(corners.clone());
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ the stored text (the store)

    public String encode() {
        StringBuilder b = new StringBuilder(FORMAT);
        for (int v : new int[] {optical, digital, limit, hallH, hallV, iris, light}) b.append(';').append(word(v));
        b.append(';');
        if (corners == null) b.append('-');
        else for (int i = 0; i < 8; i++) b.append(i > 0 ? "," : "").append(corners[i]);
        return b.toString();
    }

    /** The text of {@link #encode}, null for anything else (an older or a broken entry restores nothing). */
    public static LensSnapshot decode(String text) {
        if (text == null) return null;
        String[] p = text.split(";", -1);
        if (p.length != 9 || !FORMAT.equals(p[0])) return null;
        try {
            int[] v = new int[7];
            for (int i = 0; i < 7; i++) v[i] = value(p[i + 1]);
            int[] c = null;
            if (!"-".equals(p[8])) {
                String[] w = p[8].split(",", -1);
                if (w.length != 8) return null;
                c = new int[8];
                for (int i = 0; i < 8; i++) c[i] = Integer.parseInt(w[i].trim());
            }
            if ((v[3] != NONE && (v[3] < HALL_MIN || v[3] > HALL_MAX))
                    || (v[4] != NONE && (v[4] < HALL_MIN || v[4] > HALL_MAX))) return null;
            return new LensSnapshot(v[0], v[1], v[2], v[3], v[4], v[5], v[6], c);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String word(int v) {
        return v == NONE ? "-" : Integer.toString(v);
    }

    private static int value(String w) {
        return "-".equals(w) ? NONE : Integer.parseInt(w.trim());
    }

    @Override public String toString() {
        return String.format(Locale.ROOT, "zoom %s/%s/%s shift %s/%s iris %s light %s corners %s", word(optical),
                word(digital), word(limit), word(hallH), word(hallV), word(iris), word(light), corners == null ? "-" : "4");
    }
}
