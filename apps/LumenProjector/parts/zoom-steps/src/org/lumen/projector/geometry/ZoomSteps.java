// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Steps of the zoom and of the lens shift without a screen, for the network API ({@link LensSteps}): what the screen sends for a few
 * presses and BACK, with the pauses that its keys have. On the caller's thread, which waits; the vendor's thread is free between two
 * steps, so whatever else needs the projector is not held up, and the timer of a motor runs. Before every step
 * it asks {@code may} on the vendor's thread ({@link NetworkSteps}); after a no it only closes, without the autofocus.
 */
public final class ZoomSteps {
    private final CardVendor<ZoomIo> vendor;
    private final BooleanSupplier may;
    private final LensPulse.Sleeper sleep;
    private final Consumer<String> log;
    private volatile boolean open;
    private volatile int rule;
    /** The step of the lens at the opening, -1 = nobody knows it. */
    private volatile int first = -1;

    public ZoomSteps(CardVendor<ZoomIo> vendor, BooleanSupplier may, LensPulse.Sleeper sleep, Consumer<String> log) {
        this.vendor = vendor;
        this.may = may;
        this.sleep = sleep;
        this.log = log;
    }

    /** {@link LensSteps#ZOOM}, {@link LensSteps#SHIFT} or {@link LensSteps#SHIFT_FINE}. */
    public Result run(String motor, String dir, int steps) {
        if (LensSteps.ZOOM.equals(motor)) return size(dir, steps);
        if (LensSteps.SHIFT_FINE.equals(motor)) return fine(dir, steps);
        return LensSteps.SHIFT.equals(motor) ? shift(dir, steps) : Result.failed(null);
    }

    /** After {@link #run}: the text of the rule that kept the lens where it is ({@link CardIo#refusal}), 0 = none. */
    public int rule() { return rule; }

    private Result size(String word, int steps) {
        int dir = LensSteps.BIGGER.equals(word) ? -1 : LensSteps.SMALLER.equals(word) ? 1 : 0;
        if (dir == 0) return Result.failed(null);
        int moved = 0;
        ZoomIo.Answer last = null;
        try {
            ZoomIo.Size at = vendor.ask(this::open);
            while (at != null && moved < steps) {
                if (moved > 0) sleep.sleep(ZoomSession.GAP_MS);
                ZoomIo.Size from = at;
                ZoomIo.Press p = vendor.ask(io -> may.getAsBoolean() ? io.press(from, dir) : null);
                if (p == null) break;
                last = p.answer;
                at = p.size;
                if (last == ZoomIo.Answer.LOST) first = -1;
                if (last != ZoomIo.Answer.MOVED) break;
                moved++;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.accept("step: " + e);
        }
        close();
        if (moved > 0) return Result.done(null);
        return last == ZoomIo.Answer.END ? Result.refused(LensSteps.AT_END, null) : Result.failed(null);
    }

    private Result shift(String word, int steps) {
        Way way = Way.of(word);
        if (way == null) return Result.failed(null);
        int done = 0;
        boolean atEnd = false, stood = false;
        try {
            ShiftIo.Place at = vendor.ask(this::place);
            atEnd = atEnd(at, way);
            if (at != null && !atEnd) {
                done = LensPulse.run(new LensPulse.Motor() {
                    @Override public boolean start() throws Exception {
                        return vendor.ask(io -> {
                            if (!may.getAsBoolean()) return false;
                            io.shift().press(way, false);
                            return true;
                        });
                    }

                    @Override public void stop() throws Exception { vendor.ask(io -> io.shift().release(way)); }
                }, steps, LensPulse.SHIFT_MS, sleep);
                stood = done > 0 && vendor.ask(io -> io.shift().look()).says == ShiftIo.Says.REFUSED;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.accept("shift: " + e);
        }
        close();
        if (atEnd) return Result.refused(LensSteps.AT_END, null);
        return done == steps && !stood ? Result.done(null) : Result.failed(null);
    }

    /** Small steps ({@link ShiftIo#fine}): each is a counted move that ends by itself. From a place that nobody knows none is sent. */
    private Result fine(String word, int steps) {
        Way way = Way.of(word);
        if (way == null) return Result.failed(null);
        int done = 0;
        boolean atEnd = false;
        try {
            ShiftIo.Place at = vendor.ask(this::place);
            long rests = ShiftIo.Place.NEVER;
            while (at != null && at.lens != null && at.lens.known() && done < steps && !(atEnd = ShiftIo.atEnd(at.lens, way))) {
                if (done > 0) sleep.sleep(ZoomSession.FINE_GAP_MS);
                if (GeometryOwner.keystoneRuns()) break;
                ShiftIo.Place went = vendor.ask(io -> may.getAsBoolean() ? io.shift().fine(way) : null);
                if (went == null) break;
                at = vendor.ask(io -> io.shift().look());
                if (went.rests == ShiftIo.Place.NEVER) {                 // it was at the end or nowhere when the step had its turn
                    atEnd = atEnd(at, way);
                    break;
                }
                rests = went.rests;
                if (at.says == ShiftIo.Says.REFUSED) break;
                done++;
            }
            if (rests != ShiftIo.Place.NEVER) {
                sleep.sleep(rests);
                vendor.ask(io -> io.rested(null));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.accept("fine shift: " + e);
        }
        close();
        if (atEnd && done == 0) return Result.refused(LensSteps.AT_END, null);
        return atEnd || done == steps ? Result.done(null) : Result.failed(null);
    }

    private static boolean atEnd(ShiftIo.Place at, Way way) { return at != null && at.lens != null && ShiftIo.atEnd(at.lens, way); }

    /** The opening of the page that moves the lens, and where the lens stands; null: it stays shut. */
    private ShiftIo.Place place(ZoomIo io) throws Exception {
        ZoomIo.Size size = open(io);
        if (!open) return null;
        io.page(true, size);
        return io.shift().look();
    }

    private ZoomIo.Size open(ZoomIo io) throws Exception {
        rule = io.refusal();
        if (rule != 0) {
            log.accept("refused by a rule of the stock");
            return null;
        }
        open = true;
        if (!io.open(ZoomSession.WHO)) {
            open = false;
            return null;
        }
        ZoomIo.Size size = io.size(null);
        if (size != null) first = size.lens;
        return size;
    }

    /** Also after a call that never came back: the closing calls wait behind it. */
    private void close() {
        boolean cut = Thread.interrupted();
        try {
            vendor.ask(io -> {
                if (open) ZoomSession.leave(io, first, may, log);
                open = false;
                return null;
            });
        } catch (Exception e) {
            log.accept("close: " + e);
        } finally {
            if (cut) Thread.currentThread().interrupt();
        }
    }
}
