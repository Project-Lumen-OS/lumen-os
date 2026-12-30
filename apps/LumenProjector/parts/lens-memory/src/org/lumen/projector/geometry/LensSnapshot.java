// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stored lens position as Lumen keeps it beside the vendor's, for the per-position option "restore without autofocus"
 * (the recall focuses even when only the shift changed). The vendor's recall
 * (libxgimi v1.3.44 NimbleOpt_Process::executeNimbleOpticalPos) always ends in an autofocus
 * (Request_Xlab_Trigger_AF = AF2_Process::startAutoFocusBlocking, no flag skips it), and the values it stored cannot be
 * read back (its list has ids and names only). So Lumen reads the same values with the stock pages' own reads whenever a
 * position is saved on the page, and puts them back in the vendor's order (runToNimbleOpticalPosByMemory): the zoom, the
 * lens shift (one axis, then the other, to the stored hall values, then the wait for the stop), the iris, the light level, the four
 * keystone corners; no autofocus. An iris, light level or corners the unit could not read are left as they are; a copy
 * without the zoom or the shift is not {@link #whole} and moves nothing, for a picture put back in part is worse than one
 * more autofocus. The adapter gives the lens through {@link Lens} (its calls to the vendor);
 * plain Java, host-tested (LensRestoreTest, LensMemoryTest).
 *
 * The vendor's own recall zooms in one smooth run, but it leaves the focus where it is, so the picture is sharp only
 * after its autofocus. The steps of the zoom page take the focus along, so the restore without autofocus uses them.
 *
 * The zoom moves one step per vendor call (one setOpticalZoomStep(49) from 64 moves the lens to 63 and
 * no further). libxgimi v1.3.44 Msrv_Zooming_Control::SetOpticalZoomStep sends ONE zoomControl(dir, 10,
 * 1) toward the asked step whatever the distance, SetOpticalZoomLimitStep one zoomControl(8 | 9, 10, 1) and
 * SetDigitalZoomStep one step of its direction; the stock zoom page (ZoomStateView, KeyStoneManager.zoomControl(0 | 1,
 * 10)) asks for the current step +- 1 per press. So each zoom axis walks one step per call, as the page's presses do,
 * each step read back before the next. The shift aims, the iris, the light and the corners are whole moves per call
 * (the vendor's own recall sends each once). SetOpticalZoomStep refuses a step below the vendor's limit step while the
 * lens is shifted past its border (isZoomOutShiftLimit), so a zoom that stopped there walks again after the shift.
 *
 * <p>Some firmwares do not say the halls: their service hands out the text of a string that is gone (TITAN v1.3.38 and v1.3.44, "getTiltShiftCurPositionInfo() -> " and two broken characters).
 * They say all the same how far each axis stands from its middle, in hundredths of its travel ({@link Lens#shiftShares}). A copy of such a unit keeps these, and the
 * restore aims, reads where the axis came to rest and corrects the aim ({@link #SHARE_ROUNDS}): how many halls a hundredth has is another number on each unit and side.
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
    /**
     * A lens shift that stands for this long short of its aim does not arrive any more (it runs 200 steps a second at its
     * slowest, about 40 hall units); standing = within {@link #HALL_STILL} units, wider than the readings jitter.
     */
    public static final long STILL_MS = 3_000;
    public static final int HALL_STILL = 5;
    /**
     * A zoom step counts as lost when the reads do not show it within this (one step takes about 0.3 s with the
     * vendor's focus tracking).
     */
    public static final long STEP_WAIT_MS = 3_000;
    /** No zoom walk is longer (the widest vendor range: optical 0..200). */
    public static final int MAX_STEPS = 400;
    /** A restore by the shares: so many aims, the first one and its corrections. Behind the last one an axis is there within a hundredth. */
    public static final int SHARE_ROUNDS = 5;
    /** Halls for a hundredth of the travel as long as nobody has seen this unit move: the ends of the units that were read lie 1068 to 1772 halls from the middle. */
    public static final int SHARE_HALLS = 13;
    /** Both shares unchanged for this long: the lens stands. It starts up to a second after its call, and at its slowest goes a hundredth in 0.3 s. */
    public static final long SHARE_STILL_MS = 2_000;
    /** Below this share an aim says too little about the halls of a hundredth. */
    private static final int SHARE_TELLS = 5;
    /** The text format of one position (the store), its first word: by the halls, and by the shares. */
    public static final String FORMAT = "s1", SHARES = "s2";

    private static final Pattern HALLS = Pattern.compile(
            "Hor hall (-?\\d+), step (-?\\d+); ver hall (-?\\d+), step (-?\\d+)");

    /** The two axes of the lens shift. */
    public enum Axis { H, V }

    /**
     * What a restore reached: everything stands; the zoom or the shift is not at the position (the iris, the light and the
     * corners were not touched then); the lens stands, but the iris, the light level or the corners were not taken.
     */
    public enum Outcome { DONE, LENS_AWAY, PICTURE_AWAY }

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

        /**
         * How far each shift axis stands from its middle, in hundredths of its travel, below 0 towards the lower halls (see {@link #shares}). Null when the vendor
         * says nothing usable. Asked where the halls cannot be read.
         */
        int[] shiftShares() throws Exception;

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
    /** Both NONE in a copy that was read by the halls. In one that was read by the shares the halls are the aims that came there, NONE until the first restore. */
    public final int shareH, shareV;
    /** x, y of the four corners, null when the corners were not read in the four-point mode. */
    private final int[] corners;

    /** After a restore by the shares: this copy with the aims that came there, so that the next one needs no correction. */
    private LensSnapshot learned;

    public LensSnapshot(int optical, int digital, int limit, int hallH, int hallV, int iris, int light, int[] corners) {
        this(optical, digital, limit, hallH, hallV, iris, light, corners, NONE, NONE);
    }

    public LensSnapshot(int optical, int digital, int limit, int hallH, int hallV, int iris, int light, int[] corners, int shareH, int shareV) {
        this.optical = optical;
        this.digital = digital;
        this.limit = limit;
        this.hallH = hallH;
        this.hallV = hallV;
        this.iris = iris;
        this.light = light;
        this.corners = corners == null || corners.length != 8 ? null : corners.clone();
        this.shareH = shareH;
        this.shareV = shareV;
    }

    /** What a restore found out about this position, null = nothing new. */
    public LensSnapshot learned() { return learned; }

    /** The copy knows where the zoom and both shift axes stood: without one of them the picture would come back in part. */
    public boolean whole() {
        return optical != NONE && (shareH != NONE && shareV != NONE || hallH != NONE && hallV != NONE);
    }

    /** The sleeps of the waits (a real sleep on the device, a clock in the tests). */
    public interface Clock {
        long now();

        void sleep(long ms) throws InterruptedException;
    }

    /** It never jumps: the wall clock, which the network sets, could end a wait for a motor early or keep it for years. */
    public static final Clock REAL = new Clock() {
        @Override public long now() { return System.nanoTime() / 1_000_000; }

        @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
    };

    // ------------------------------------------------------------------ read (the page's save)

    /**
     * Where the lens stands now, read as the stock pages read it: the zoom steps, the limit position, the shift halls,
     * the iris, the light level, the keystone corners; each read on its own (one failing leaves NONE). Null when neither
     * the zoom nor the shift could be read: such a position has nothing to restore.
     */
    public static LensSnapshot read(Lens h) {
        int[] zoom = answer(h::zoomStep), limit = answer(h::zoomLimitStep), halls = answer(() -> halls(h.shiftHalls()));
        int[] shares = halls == null ? answer(h::shiftShares) : null;
        Integer iris = answer(h::irisLevel), light = answer(h::lightLevel);
        int[] corners = answer(h::corners);
        boolean zoomed = zoom != null && zoom.length >= 3 && zoom[OPTICAL] != NONE;
        if (!zoomed && halls == null && shares == null) return null;
        return new LensSnapshot(zoomed ? zoom[OPTICAL] : NONE, zoomed ? zoom[DIGITAL] : NONE, limit != null && limit.length >= 2 ? limit[1] : NONE,
                halls == null ? NONE : halls[0], halls == null ? NONE : halls[1], iris == null ? NONE : iris, light == null ? NONE : light, corners,
                shares == null ? NONE : shares[0], shares == null ? NONE : shares[1]);
    }

    /** Null when the vendor does not say it: the rest is still read. */
    private static <T> T answer(Callable<T> read) {
        try {
            return read.call();
        } catch (Exception e) {
            return null;
        }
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

    /**
     * The vendor's two reads of the lens shift page, horizontal and vertical: each "a,b", how far the axis stands towards its lower and towards its higher halls, 0 to 1.
     * Null when one of them is not that.
     */
    public static int[] shares(String horizontal, String vertical) {
        Integer h = share(horizontal), v = share(vertical);
        return h == null || v == null ? null : new int[] {h, v};
    }

    private static final Pattern SHARE = Pattern.compile("-?([01]\\.\\d+),-?([01]\\.\\d+)");

    private static Integer share(String text) {
        Matcher m = SHARE.matcher(text == null ? "" : text.trim());
        if (!m.matches()) return null;
        int lower = Math.min(100, Math.round(100 * Float.parseFloat(m.group(1)))), higher = Math.min(100, Math.round(100 * Float.parseFloat(m.group(2))));
        return higher > 0 ? higher : -lower;
    }

    // ------------------------------------------------------------------ restore (OK on a position, the API's recall)

    /**
     * Puts the position back without an autofocus, in the vendor's order: the zoom and the shift, each also when the other
     * failed, then, with the lens at its place, the iris, the light and the corners. The caller has the vendor's own
     * recall for a lens that is not there: it moves the lens and brings the rest too. {@code may} is asked before each thing that goes
     * out; after a no the rest stays as it is.
     */
    public Outcome restore(Lens h, Clock clock, BooleanSupplier may) throws InterruptedException {
        if (!whole()) return Outcome.LENS_AWAY;
        boolean zoomed = zoom(h, clock, may);
        boolean shifted = shift(h, clock, may);
        if (!zoomed) zoomed = zoom(h, clock, may);                      // a step the shifted lens refused: again from here
        if (!zoomed || !shifted) return Outcome.LENS_AWAY;
        if (!may.getAsBoolean()) return Outcome.PICTURE_AWAY;
        boolean ok = true;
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
        if (corners != null) ok &= may.getAsBoolean() && corners(h);
        return ok ? Outcome.DONE : Outcome.PICTURE_AWAY;
    }

    /**
     * The three zoom axes of the stock dial: the limit zone (at optical 0), the optical and the digital steps (their
     * places in the page's step read {mode, optical, digital}).
     */
    private static final int LIMIT = 0, OPTICAL = 1, DIGITAL = 2;

    /**
     * The zoom page's own calls in its session (open, the walks, close), along the stock dial as its presses go: the
     * limit zone sits at optical 0 and the digital steps at the optical maximum, so the part the optical walk leaves
     * goes first (the digital steps on the way down, the limit zone on the way up), then the optical walk, then the
     * part it reaches. True when every walk arrived.
     */
    private boolean zoom(Lens h, Clock clock, BooleanSupplier may) throws InterruptedException {
        if (!may.getAsBoolean()) return false;
        boolean ok = true;
        try {
            h.zoomStart();
            int at = at(h, OPTICAL);
            boolean down = at != NONE && optical < at;
            int lim = limit == NONE ? 0 : limit;
            if (down && digital != NONE) ok &= walk(h, clock, may, DIGITAL, digital);
            if (!down) ok &= walk(h, clock, may, LIMIT, lim);
            ok &= walk(h, clock, may, OPTICAL, optical);
            if (down) ok &= walk(h, clock, may, LIMIT, lim);
            if (!down && digital != NONE) ok &= walk(h, clock, may, DIGITAL, digital);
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
     * One zoom axis to its stored step, one step per call (the vendor moves one whatever the distance), each step read
     * back within {@link #STEP_WAIT_MS} before the next; a refused or lost step ends the walk, and so does {@code may}. True when it stands there.
     */
    private static boolean walk(Lens h, Clock clock, BooleanSupplier may, int axis, int target) throws Exception {
        int at = at(h, axis);
        for (int n = 0; at != target; n++) {
            if (at == NONE || n >= MAX_STEPS || !may.getAsBoolean()) return false;
            int next = at + Integer.signum(target - at);
            int r = axis == OPTICAL ? h.zoomOptical(next)
                    : axis == DIGITAL ? h.zoomDigital(next) : h.zoomLimit(next);
            if (r < 0) return false;                                 // refused: no wait for a move that never comes
            long end = clock.now() + STEP_WAIT_MS;
            while ((at = at(h, axis)) != next) {
                if (clock.now() >= end) return false;
                clock.sleep(POLL_MS);
            }
        }
        return true;
    }

    /** Where one zoom axis stands (the page's reads); the limit zone of a unit that gives none is 0, a failed read NONE. */
    private static int at(Lens h, int axis) throws Exception {
        if (axis == LIMIT) {
            int[] l = h.zoomLimitStep();
            return l != null && l.length >= 2 ? l[1] : 0;
        }
        int[] s = h.zoomStep();
        return s == null || s.length < 3 ? NONE : s[axis];
    }

    /**
     * H then V to the stored halls (the vendor's own recall moves, no compensation after: the stored corners follow),
     * then the hall reads until both arrived, the lens stands short of them, or WAIT_MS is over.
     */
    private boolean shift(Lens h, Clock clock, BooleanSupplier may) throws InterruptedException {
        boolean ok = true;
        try {
            if (shareH != NONE) return byShares(h, clock, may);
            int[] at = halls(h.shiftHalls());
            boolean moveH = at == null || Math.abs(at[0] - hallH) > HALL_NEAR;
            boolean moveV = at == null || Math.abs(at[1] - hallV) > HALL_NEAR;
            if (!moveH && !moveV) return true;
            if (moveH) ok &= may.getAsBoolean() && h.shiftAim(Axis.H, hallH);
            if (moveV) ok &= may.getAsBoolean() && h.shiftAim(Axis.V, hallV);
            long end = clock.now() + WAIT_MS, still = clock.now() + STILL_MS;
            while (ok) {                                             // a refused aim: no wait for a move that never comes
                int[] now = halls(h.shiftHalls());
                if (now != null && Math.abs(now[0] - hallH) <= HALL_NEAR && Math.abs(now[1] - hallV) <= HALL_NEAR) break;
                if (now != null && (at == null || Math.abs(now[0] - at[0]) > HALL_STILL || Math.abs(now[1] - at[1]) > HALL_STILL)) {
                    at = now;                                        // on its way
                    still = clock.now() + STILL_MS;
                }
                if (clock.now() >= Math.min(end, still)) {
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

    /**
     * Both axes to their stored shares: the aim that came there before, or one by {@link #SHARE_HALLS}, then a correction by what the axis showed at its rest. An axis
     * that is there gets nothing. True when both stand at their share, or within one hundredth of it behind the last correction.
     */
    private boolean byShares(Lens h, Clock clock, BooleanSupplier may) throws Exception {
        int[] want = {shareH, shareV}, aims = {hallH, hallV}, at = h.shiftShares();
        boolean[] sent = new boolean[2];
        for (int round = 0; at != null && round < SHARE_ROUNDS && !Arrays.equals(at, want); round++) {
            for (Axis axis : Axis.values()) {
                int a = axis.ordinal();
                if (at[a] == want[a]) continue;
                if (sent[a] && Math.abs(at[a]) >= SHARE_TELLS && Integer.signum(at[a]) == -Integer.signum(aims[a])) return false;     // it went the other way: no aim of ours is right here
                if (sent[a]) aims[a] = corrected(aims[a], at[a], want[a]);
                else if (aims[a] == NONE) aims[a] = want[a] * SHARE_HALLS;
                sent[a] = true;
                if (!may.getAsBoolean() || !h.shiftAim(axis, aims[a])) return false;
            }
            at = rested(h, clock);
        }
        if (at == null || Math.abs(at[0] - want[0]) > 1 || Math.abs(at[1] - want[1]) > 1) return false;
        if (aims[0] != hallH || aims[1] != hallV) learned = new LensSnapshot(optical, digital, limit, aims[0], aims[1], iris, light, corners, shareH, shareV);
        return true;
    }

    /** The next aim, after {@code aim} brought the axis to the share {@code at}: as many halls for a hundredth as it has shown. */
    static int corrected(int aim, int at, int want) {
        double halls = Math.abs(at) >= SHARE_TELLS && Integer.signum(aim) == Integer.signum(at) ? (double) aim / at : SHARE_HALLS;
        long next = aim + Math.round((want - at) * halls);
        return (int) Math.max(HALL_MIN, Math.min(HALL_MAX, next));
    }

    /** The shares once they stay as they are for {@link #SHARE_STILL_MS}. Null when the lens is still on its way after {@link #WAIT_MS}, or a read says nothing. */
    private static int[] rested(Lens h, Clock clock) throws Exception {
        long end = clock.now() + WAIT_MS, still = clock.now() + SHARE_STILL_MS;
        int[] last = h.shiftShares();
        while (last != null && clock.now() < still) {
            if (clock.now() >= end) return null;
            clock.sleep(POLL_MS);
            int[] now = h.shiftShares();
            if (!Arrays.equals(now, last)) still = clock.now() + SHARE_STILL_MS;
            last = now;
        }
        return last;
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
        boolean byShares = shareH != NONE && shareV != NONE;
        StringBuilder b = new StringBuilder(byShares ? SHARES : FORMAT);
        for (int v : new int[] {optical, digital, limit, hallH, hallV, iris, light}) b.append(';').append(word(v));
        b.append(';');
        if (corners == null) b.append('-');
        else for (int i = 0; i < 8; i++) b.append(i > 0 ? "," : "").append(corners[i]);
        if (byShares) b.append(';').append(shareH).append(';').append(shareV);
        return b.toString();
    }

    /** The text of {@link #encode}, null for anything else (an older or a broken entry restores nothing). */
    public static LensSnapshot decode(String text) {
        if (text == null) return null;
        String[] p = text.split(";", -1);
        boolean byShares = SHARES.equals(p[0]);
        if (!byShares && !FORMAT.equals(p[0]) || p.length != (byShares ? 11 : 9)) return null;
        try {
            int[] share = {byShares ? Integer.parseInt(p[9]) : NONE, byShares ? Integer.parseInt(p[10]) : NONE};
            if (byShares && (Math.abs(share[0]) > 100 || Math.abs(share[1]) > 100)) return null;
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
            return new LensSnapshot(v[0], v[1], v[2], v[3], v[4], v[5], v[6], c, share[0], share[1]);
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
}
