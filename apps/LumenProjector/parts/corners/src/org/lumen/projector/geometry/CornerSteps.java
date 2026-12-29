// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.control.Projector;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The four corners without their card, for the network API: a read, and a move that is one {@link CornerSession} from its opening to its
 * closing calls, with the limits, the checks and the way back of the card. A step is one pixel of the panel, the pixel step of the card. All steps of a call go
 * out as one place, so the vendor takes them all or none; the edge of the panel cuts them short. On the caller's thread, which waits.
 */
public final class CornerSteps implements ProjectorFeatures.CornerMoves {
    private static final String TAG = "LumenCorners";
    private static final int READS = 3;
    private static final long READ_AGAIN_MS = 80;

    private final Supplier<CardVendor<CornersIo>> vendors;
    private final IntFunction<String> rules;
    private final BooleanSupplier covered;
    private final LongSupplier now;
    private final LongConsumer pause;
    private final Consumer<String> log;

    /** {@code vendors}: the projector for one session, as for a card; {@code rules}: the name of a text of {@link CardIo#refusal}; {@code covered}: {@link NetworkSteps#eyes}. */
    CornerSteps(Supplier<CardVendor<CornersIo>> vendors, IntFunction<String> rules, BooleanSupplier covered, LongSupplier now, LongConsumer pause,
            Consumer<String> log) {
        this.vendors = vendors;
        this.rules = rules;
        this.covered = covered;
        this.now = now;
        this.pause = pause;
        this.log = log;
    }

    public static CornerSteps of(Context app, Supplier<CardVendor<CornersIo>> vendors) {
        return new CornerSteps(vendors, app.getResources()::getResourceEntryName, NetworkSteps.eyes(app), SystemClock::uptimeMillis, SystemClock::sleep,
                line -> Log.i(TAG, "steps: " + line));
    }

    @Override public Projector.Corners corners() {
        try {
            Corners is = vendors.get().ask(CornersIo::read);
            if (is == null) return null;
            int[] x = new int[4], y = new int[4];
            for (int c = 0; c < 4; c++) {
                x[c] = is.x(c);
                y[c] = is.y(c);
            }
            return new Projector.Corners(is.width, is.height, x, y);
        } catch (Exception e) {
            kept(e);
            log.accept("read: " + e);
            return null;
        }
    }

    @Override public Result cornerStep(String corner, String dir, int steps) {
        int c = corner == null ? -1 : Projector.CORNERS.indexOf(corner);     // in the order of Corners.TL and the others
        Way way = Way.of(dir);
        if (c < 0 || way == null || steps < 1) return Result.failed(null);
        return NetworkSteps.run(covered, may -> new Move(c, way, may).run(steps));
    }

    /** A caller that is stopped stays stopped. */
    private static void kept(Exception e) { if (e instanceof InterruptedException) Thread.currentThread().interrupt(); }

    /** The session of one call, and what it hears as its card. */
    private final class Move implements CornerSession.Card {
        private final CardVendor<CornersIo> vendor = vendors.get();
        private final CornerSession session = new CornerSession(vendor, this, now, pause, log);
        private final int corner;
        private final Way way;
        private final BooleanSupplier may;
        /** Why it did not move, null = nobody said so. */
        private volatile Result no;

        Move(int corner, Way way, BooleanSupplier may) {
            this.corner = corner;
            this.way = way;
            this.may = may;
        }

        Result run(int steps) {
            if (!vendor.ready() || !session.start()) return Result.notReady();
            boolean moved = false;
            try {
                Corners before = vendor.ask(io -> keys(steps));             // behind the opening
                moved = before != null && vendor.ask(io -> moved(io, before));
            } catch (Exception e) {
                kept(e);
                log.accept("step: " + e);
            }
            close();
            return moved ? Result.done(null) : no != null ? no : Result.failed(null);
        }

        /** The keys of the card, on the vendor's thread, so that nothing goes out before the last of them. The corners before them, null = none may move. */
        private Corners keys(int steps) {
            Corners is = session.state() == CornerSession.State.READY ? session.shown() : null;
            if (is == null) return null;
            if (atEnd(is)) {
                limit();
                return null;
            }
            session.togglePixelSteps();
            session.key();
            while (session.corner() != corner) session.nextCorner();
            for (int i = 0; i < steps; i++) session.move(way, 0);
            return is;
        }

        private boolean atEnd(Corners at) {
            return switch (way) {
                case UP -> at.y(corner) <= 0;
                case DOWN -> at.y(corner) >= at.lastY;
                case LEFT -> at.x(corner) <= 0;
                case RIGHT -> at.x(corner) >= at.lastX;
            };
        }

        /** The vendor has the corner elsewhere now. One pixel is less than what {@link CornerSession} takes for the same place, so it is asked for here. */
        private boolean moved(CornersIo io, Corners before) throws Exception {
            if (no != null || session.shown().near(before, 0)) return false;
            for (int i = 1; i <= READS; i++) {
                if (i > 1) pause.accept(READ_AGAIN_MS);
                Corners is = io.read();
                if (is != null && (is.x(corner) != before.x(corner) || is.y(corner) != before.y(corner))) return true;
            }
            log.accept("the vendor still has " + before);
            return false;
        }

        /** Also after a call that never came back: the closing calls wait behind it. */
        private void close() {
            boolean cut = Thread.interrupted();
            CountDownLatch left = new CountDownLatch(1);
            session.close(left::countDown);
            try {
                if (!left.await(CardVendor.CALL_MS, TimeUnit.MILLISECONDS)) log.accept("the closing calls did not go out yet");
            } catch (InterruptedException e) {
                cut = true;
            }
            if (cut) Thread.currentThread().interrupt();
        }

        @Override public void changed() { }

        @Override public void refused(CornerSession.Why why, int rule) {
            no = rule != 0 ? Result.refused(rules.apply(rule), null)
                    : why == CornerSession.Why.KEYSTONE_RUNS ? Result.refused(ProjectorFeatures.LensPositions.SCREEN_OPEN, null) : Result.failed(null);
        }

        @Override public void failed(CornerSession.Why why) { no = Result.failed(null); }

        @Override public void resetFirst(CornerSession.Why why) { no = Result.refused(RESET_FIRST, null); }

        @Override public void limit() { no = Result.refused(ProjectorFeatures.LensSteps.AT_END, null); }

        @Override public void reset() { }

        @Override public void saved() { }

        @Override public boolean mayMove() { return may.getAsBoolean(); }
    }
}
