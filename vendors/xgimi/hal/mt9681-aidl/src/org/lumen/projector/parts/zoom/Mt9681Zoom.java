// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.geometry.GeometrySession;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomScale;
import org.lumen.projector.panel.ZoomDial;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * The zoom and the lens shift of the MT9681 projectors, as the stock zoom_and_optical_shift screen (newsettings ZoomMoveWind and
 * ZoomMoveView): ZoomStateView for the size, TiltShiftLensViewModel for the lens ({@link LensHold}, {@link LensFollow}). Plain Java, on
 * the thread of the cards; one for the process, because a motor whose stop got lost outlives the screen.
 *
 * <p>Opening: 147(1), 104 setTiltShiftKstAlgInfo, 112(false), 93 zoomStart. As in the stock, each call stands alone: a lens shift call that
 * the vendor refuses does not keep the zoom shut. The first key of a page but OK and BACK: 185(true, 2) for the size, 185(true, 1) for the
 * lens; the page that goes takes it back. The page of the lens sends 112(true), the way back 94, 93, 112(false); the stock of the Dangbei
 * S9 has no 112 and sends 104 each time its page of the lens opens, and so does Lumen there. The vendor lays the compensation of the lens (105) on the corners that it
 * read at 104, and 112(true) makes it read them anew: without either the corners from before a digital zoom would come back.
 *
 * <p>The dial: 97 the range, 98 the step, 63(12, 10) the limit positions and 190 where they stand, all read again around every press; 189
 * at the limit, 95 on the lens, 96 past its end. At the two ends nothing is sent, where the stock sends the next step all the same.
 *
 * <p>Closing: 3 autoFocus(47) when the lens stands at another step than at the opening and 94 getShiftProfessionalMode does not say 1,
 * then 94 zoomFinish, 185(false), 147(0), each tried whatever became of the others. Not sent: 56 generateLogoByTrapezoid, the vendor
 * draws its boot logo by itself.
 *
 * <p>The reset is the stock's MENU, the whole keystone reset ({@link GeometrySequences#keystoneReset}): the lens travels home. On the page
 * of the lens shift alone (the Dangbei models: TiltShiftOnlyView, KeyStoneManager.resetOpticalMove) it is 88 (13, 0f), the way home of the
 * shift, and nothing else.
 */
public final class Mt9681Zoom implements ZoomIo, ShiftIo {
    /**
     * What the reads may say at most, the argument ranges of 95, 96 and 189 in GmpfCall. The count of the optical steps is the unit's own (its
     * factory calibration): an X50 Ultra has 0..94 and 0..40 digital ones.
     */
    static final int MAX_OPTICAL = 200, MAX_DIGITAL = 200, MAX_LIMIT = 16;
    private static final ZoomScale.Bounds DIAL = new ZoomScale.Bounds(MAX_OPTICAL, MAX_LIMIT, 2 * MAX_DIGITAL);
    /** The largest ratio on the dial of this stock (ZoomStateView.getEndRation). */
    private static final int MOST_RATIO = 400;
    /** The stock begins the zoom session again so long after its reset. */
    private static final long AFTER_RESET_MS = 500;
    private static final int PROFESSIONAL = 1;

    private interface Call { void run() throws Exception; }

    private final ZoomHal h;
    private final int inAGame;
    private final Consumer<String> log;
    private final LensHold hold;
    private final LensFollow follow;
    /** Sets the timer of the motor anew, after every call that touched it. */
    private Runnable timer = () -> { };
    private boolean screen, session, prepared;

    /** {@code inAGame}: the text of the refusal while a game runs at top speed. */
    public Mt9681Zoom(ZoomHal h, int inAGame, Consumer<String> log) {
        this.h = h;
        this.inAGame = inAGame;
        this.log = log;
        this.hold = new LensHold(h);
        this.follow = new LensFollow(h);
    }

    /** What a dead process can still owe: the stop of the lens with its compensation, the end of the zoom session. */
    public static List<OwedCalls.Close> owed(ZoomHal h) {
        return Arrays.asList(new OwedCalls.Close(GeometryOwed.SHIFT, () -> {
            h.shiftMove(ZoomHal.SHIFT_STOP);
            h.shiftCompensation();
        }), new OwedCalls.Close(GeometryOwed.ZOOM, h::zoomFinish));
    }

    public HeldMotor motor() { return hold.motor(); }

    public void timer(Runnable set) { timer = set; }

    /** The time of the motor is over: no key repeat and no key up, or a lost stop once more. */
    public void timeUp() throws Exception {
        hold.timeUp();
        follow.begin(LensFollow.AFTER_A_STOP);
    }

    private boolean tried(String what, Call c) {
        try {
            c.run();
            return true;
        } catch (Exception e) {
            log.accept(what + ": " + e);
            return false;
        }
    }

    // ------------------------------------------------------------------ the session

    @Override public int refusal() { return GeometrySession.gameFast(h) ? inAGame : 0; }

    @Override public boolean open(String who) {
        if (!GeometryOwed.owe(GeometryOwed.SCREEN)) return false;
        screen = true;
        tried("147(1)", () -> h.pushPullScreenState(1));
        tried("104", h::shiftKstAlgInfo);
        tried("112(false)", () -> h.shiftPage(false));
        follow.open();
        return true;
    }

    @Override public boolean close(String who, boolean moved) {
        boolean all = tried("stop", this::stop);
        if (moved) tried("47", () -> { if (h.shiftProMode() != PROFESSIONAL) h.zoomAutoFocus(); });
        if (session) {
            session = false;
            all &= tried("94", () -> {
                h.zoomFinish();
                GeometryOwed.paid(GeometryOwed.ZOOM);
            });
        }
        all &= tried("185(false, 2)", this::unprepare) & tried("185(false, 1)", hold::hide);
        if (screen) {
            screen = false;
            all &= tried("147(0)", () -> {
                h.pushPullScreenState(0);
                GeometryOwed.paid(GeometryOwed.SCREEN);
            });
        }
        return all;
    }

    @Override public boolean badReply(Throwable t) { return t instanceof IllegalStateException; }

    @Override public void key(boolean position) throws Exception {
        if (position) hold.firstKey();
        else prepare();
    }

    private void prepare() throws Exception {
        if (!session || prepared) return;
        GeometryOwed.mustOwe(GeometryOwed.prepare(GeometryHal.PREPARE_ZOOM));
        prepared = true;
        h.kstPrepare(true, GeometryHal.PREPARE_ZOOM);
    }

    private void unprepare() throws Exception {
        if (!prepared) return;
        prepared = false;
        h.kstPrepare(false, GeometryHal.PREPARE_ZOOM);
        GeometryOwed.paid(GeometryOwed.prepare(GeometryHal.PREPARE_ZOOM));
    }

    @Override public Size page(boolean position, Size last) throws Exception {
        if (position) {
            tried("185(false, 2)", this::unprepare);
            tried("112(true)", () -> { if (!h.shiftPage(true)) h.shiftKstAlgInfo(); });
            follow.open();
            return last;
        }
        tried("185(false, 1)", hold::hide);
        timer.run();
        Size now = size(null);
        tried("112(false)", () -> h.shiftPage(false));
        return now;
    }

    // ------------------------------------------------------------------ the size

    /** Null = a read gave no answer or one that makes no dial. The lens can be moved all the same. */
    @Override public Size size(Size last) throws Exception {
        if (last != null) return read(last.ratio, last.limitRatio);
        try {
            if (session) {
                session = false;
                h.zoomFinish();
            }
            GeometryOwed.mustOwe(GeometryOwed.ZOOM);
            session = true;                                                  // before the call: one that fails half way gets its end
            h.zoomStart();
            Size now = read(0, 0);
            int ratio = ZoomDial.ratio(h.zoomQuery(ZoomHal.ZOOM_Q_END), MOST_RATIO);
            int atLimit = now.dial.limit() > 0 ? ZoomDial.ratio(h.zoomQuery(ZoomHal.ZOOM_Q_LIMIT_END), MOST_RATIO) : ratio;
            return new Size(now.dial, now.at, now.lens, ratio, atLimit);
        } catch (Exception e) {
            log.accept("no sizes: " + e);
            return null;
        }
    }

    private Size read(int ratio, int limitRatio) throws Exception {
        int[] r = h.zoomRange(), s = h.zoomStep();
        int count = h.zoomQuery(ZoomHal.ZOOM_Q_LIMIT_STEPS);
        if (count < 0 || count > MAX_LIMIT) count = 0;                       // the stock: no limit positions without a count
        int limit = count > 0 ? h.zoomLimitStep()[1] : 0;
        require(r != null && s != null && r.length >= 5 && s.length >= 3, "97 or 98 gave no answer");
        int last = r[2], from = r[3], to = r[4];
        require(last >= 0 && last <= MAX_OPTICAL && Math.abs(from) <= MAX_DIGITAL && Math.abs(to) <= MAX_DIGITAL, "97 " + Arrays.toString(r));
        require(limit <= 0 && limit >= -count, "190 " + limit + " of " + count);
        require(s[1] >= 0 && s[1] <= last && s[2] >= Math.min(from, to) && s[2] <= Math.max(from, to), "98 " + Arrays.toString(s) + " outside of 97 " + Arrays.toString(r));
        ZoomScale dial = new ZoomScale(DIAL, last, count, from, to);
        return new Size(dial, dial.stockProgress(s[1], limit, s[2]), s[1], ratio, limitRatio);
    }

    private static void require(boolean good, String what) { if (!good) throw new IllegalStateException(what); }

    @Override public Press press(Size last, int dir) throws Exception {
        prepare();
        Size now = size(last);
        ZoomScale.Step to = now.dial.move(now.at, dir);
        if (to == null) return new Press(Answer.END, now);
        int r = to.part == ZoomScale.Part.LIMIT ? h.zoomLimit(to.value) : to.part == ZoomScale.Part.OPTICAL ? h.zoomOptical(to.value) : h.zoomDigital(to.value);
        log.accept(to + " -> " + r);
        return new Press(r < 0 ? Answer.REFUSED : Answer.MOVED, size(now));
    }

    @Override public int lens() {
        try {
            int[] s = h.zoomStep();
            return s != null && s.length >= 3 ? s[1] : -1;
        } catch (Exception e) {
            log.accept("98: " + e);
            return -1;
        }
    }

    @Override public long reset() throws Exception {
        GeometrySequences.keystoneReset(h);
        hold.forget();
        follow.begin(LensFollow.AFTER_A_RESET);
        return AFTER_RESET_MS;
    }

    @Override public long home() throws Exception {
        h.lensShiftHome();
        hold.forget();
        follow.begin(LensFollow.AFTER_A_RESET);
        return -1;
    }

    // ------------------------------------------------------------------ the lens

    @Override public ShiftIo shift() { return this; }

    @Override public Place press(Way way, boolean repeat) throws Exception {
        if (repeat) {
            if (hold.motor().feed()) timer.run();
            return Place.SAME;
        }
        follow.begin(0);
        try {
            hold.press(way);
        } finally {
            timer.run();
        }
        return Place.SAME.again(LensFollow.EVERY_MS);
    }

    /** One counted step. Once the presses stop the vendor gets its compensation ({@link #rested}). When none was sent, a look says why. */
    @Override public Place fine(Way way) throws Exception {
        follow.begin(1);
        try {
            if (!hold.nudge(way)) {
                log.accept("fine " + way + ": at the end or from an unknown place, nothing sent");
                return Place.SAME.again(0);
            }
        } finally {
            timer.run();
        }
        return Place.SAME.rests(LensHold.FINE_SETTLE_MS);
    }

    @Override public Size rested(Size last) throws Exception {
        hold.settle();
        return last;
    }

    @Override public Place release(Way way) throws Exception { return stop() ? Place.SAME.again(0) : Place.SAME; }

    private boolean stop() throws Exception {
        try {
            if (!hold.stop()) return false;
        } finally {
            timer.run();
        }
        follow.begin(LensFollow.AFTER_A_STOP);
        return true;
    }

    @Override public Place look() {
        LensSpot now = follow.read();
        Place at = Place.of(now).says(says(follow.state(hold)));
        return follow.again(hold.moving()) ? at.again(LensFollow.EVERY_MS) : at;
    }

    private static Says says(LensFollow.State s) {
        switch (s) {
            case MOVES: return Says.MOVES;
            case AT_END: return Says.EDGE;
            case REFUSED: return Says.REFUSED;
            case UNKNOWN: return Says.UNKNOWN;
            default: return Says.NOTHING;
        }
    }
}
