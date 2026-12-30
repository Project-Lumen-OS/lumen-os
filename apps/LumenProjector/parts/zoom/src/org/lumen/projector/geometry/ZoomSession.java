// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.ShiftIo.Kind;
import org.lumen.projector.geometry.ShiftIo.Place;
import org.lumen.projector.geometry.ShiftIo.Says;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/**
 * The zoom screen while it is open: the page of the size and the page that moves the picture. One session for one screen.
 *
 * <p>The size, as the stock dial: a key faster than {@link #GAP_MS} is dropped, no more than two presses wait behind the running one, and
 * a key up drops those. Every press is one place, and what the screen shows is what the vendor said after it.
 *
 * <p>The place: steps in the panel go out one at a time. Where a held key runs a motor every press and every key up goes out in their
 * order, and a repeat only when nothing waits, so that the stop runs right after the one call in front of it. Who moves is asked where it
 * stands until it rests.
 *
 * <p>Keys come on the main thread, the {@link ZoomIo} works on the vendor's. An auto keystone that starts meanwhile ends the session.
 */
public final class ZoomSession {
    public enum State {
        /** The vendor is asked. */
        WAITS,
        READY, OVER
    }

    public enum Why { KEYSTONE_RUNS, NO_ANSWER, LENS_LOST }

    /** What is due later: a look where the picture stands, and what the vendor gets once the keys rest. */
    public enum Due { LOOK, REST }

    /** The screen. It hears everything on the vendor's thread. */
    public interface Card {
        /** Draw again. */
        void changed();

        /** The session is over: {@code rule} is the text of the stock's rule, else {@code why} says it. */
        void refused(Why why, int rule);

        /** Calls {@link #due} on the main thread in so many ms. An earlier call of the same kind goes. */
        void later(Due due, long ms);
    }

    /** The stock's fastClickTime of these screens. */
    public static final long GAP_MS = 220;
    /** The vendor refuses a counted step of the lens while another one runs. */
    static final long FINE_GAP_MS = 150;
    private static final int WAITING = 2;
    static final String WHO = "zoom";

    private final CardVendor<ZoomIo> vendor;
    private final boolean sizes;
    private final Kind shift;
    private final Card card;
    private final LongSupplier now;
    private final LongConsumer pause;
    private final Consumer<String> log;

    private volatile State state = State.WAITS;
    private volatile Says says = Says.WAIT;
    private volatile ZoomIo.Size size;
    private volatile PictureSpot picture;
    private volatile LensSpot lens;
    private volatile boolean position, resetting;

    /** Main thread. */
    private boolean keyed, fine;
    private long sizedAt = -GAP_MS, shiftedAt = -GAP_MS;

    /** Under the lock of this: the presses that wait, above 0 smaller and below 0 bigger, and whether the vendor's thread is at them. */
    private int pending;
    private boolean pressing;
    /** Arrows of the position page that did not go out yet; a step in the panel counts until it is done. */
    private final AtomicInteger arrows = new AtomicInteger();

    /** The vendor's thread. */
    private boolean open, ended;
    private int firstLens = -1;
    /** When the next look is due; it is past or 0 when none is. */
    private long lookAt;

    public ZoomSession(CardVendor<ZoomIo> vendor, boolean sizes, Kind shift, Card card, LongSupplier now, LongConsumer pause, Consumer<String> log) {
        this.vendor = vendor;
        this.sizes = sizes;
        this.shift = shift;
        this.card = card;
        this.now = now;
        this.pause = pause;
        this.log = log;
        this.position = !sizes;
    }

    // ------------------------------------------------------------------ main thread

    /** The screen is up. False: the vendor is not there. */
    public boolean start() { return vendor.run(this::enter); }

    public State state() { return state; }

    /** The line under the picture. */
    public Says says() { return says; }

    /** Null = the size cannot be changed now. */
    public ZoomIo.Size size() { return size; }

    /** Where the picture stands in the panel, null = not read. */
    public PictureSpot picture() { return picture; }

    /** Where the lens stands in its travel, null = not read. */
    public LensSpot lens() { return lens; }

    /** The page that moves the picture is up. */
    public boolean position() { return position; }

    /** Its arrows move the lens in small steps. */
    public boolean fine() { return fine; }

    private boolean takesKeys() { return state == State.READY && !resetting; }

    /** Any key but OK and BACK. */
    public void key() {
        if (keyed || state != State.READY) return;
        keyed = true;
        boolean page = position;
        vendor.run(io -> io.key(page));
    }

    /** A key of the size went down or is held: {@code dir} +1 = a smaller picture, -1 = a bigger one. */
    public void size(int dir) {
        long t = now.getAsLong();
        if (!takesKeys() || size == null || t - sizedAt < GAP_MS) return;
        sizedAt = t;
        if (waits(dir) && !vendor.run(this::press)) synchronized (this) { pressing = false; }
    }

    /** One more press waits. True: nobody is at them. */
    private synchronized boolean waits(int dir) {
        pending = Integer.signum(pending) == -dir ? dir : Math.max(-WAITING, Math.min(WAITING, pending + dir));
        if (pressing) return false;
        pressing = true;
        return true;
    }

    /** That key is up. */
    public synchronized void sizeUp() { pending = 0; }

    /** An arrow of the position page went down or is held. */
    public void shift(Way way, boolean repeat) {
        if (!takesKeys() || shift == Kind.NONE) return;
        long t = now.getAsLong();
        boolean small = fine, steps = small || shift == Kind.DIGITAL;
        if (steps ? arrows.get() > 0 || t - shiftedAt < (small ? FINE_GAP_MS : GAP_MS) : repeat && arrows.get() > 0) return;
        shiftedAt = t;
        arrows.incrementAndGet();
        boolean queued = vendor.run(io -> {
            if (!steps) arrows.decrementAndGet();
            try {
                move(io, way, repeat, small);
            } finally {
                if (steps) arrows.decrementAndGet();
            }
        });
        if (!queued) arrows.decrementAndGet();
    }

    /** The arrow is up. */
    public void release(Way way) {
        if (shift.held()) vendor.run(io -> let(io, way));
    }

    /** Whatever a key holds stops: the window lost the keys, or the screen goes. */
    public void stop() {
        sizeUp();
        release(null);
    }

    /** The other page. */
    public void turn() {
        if (!takesKeys() || !sizes || shift == Kind.NONE) return;
        if (position && size == null) {
            says = Says.NO_SIZES;
            card.changed();
            return;
        }
        sizeUp();
        boolean to = !position;
        position = to;
        keyed = false;
        says = Says.NOTHING;
        vendor.run(io -> turned(io, to));
        card.changed();
    }

    public void toggleFine() {
        if (shift != Kind.LENS) return;
        fine = !fine;
        log.accept("fine steps " + (fine ? "on" : "off"));
    }

    public void reset() {
        if (!takesKeys()) return;
        stop();
        resetting = true;
        if (size != null && shift == Kind.DIGITAL) position = false;      // the picture is whole again and has no room to move
        says = Says.WAIT;
        if (!vendor.run(this::resetNow)) {
            resetting = false;
            says = Says.REFUSED;
        }
        card.changed();
    }

    /** The time of {@link Card#later} is over. */
    public void due(Due what) {
        if (state != State.READY) return;
        if (what == Due.LOOK) vendor.run(this::look);
        else vendor.run(this::rest);
    }

    /** The screen is gone. {@code left} runs once the last call went out, at once when there is no vendor. */
    public void close(Runnable left) {
        turn(State.OVER);
        boolean queued = vendor.run(io -> {
            try {
                leave(io);
            } finally {
                left.run();
            }
        });
        if (queued) return;
        log.accept("the closing calls wait for the next connection");
        left.run();
    }

    // ------------------------------------------------------------------ the vendor's thread

    private void enter(ZoomIo io) {
        if (state == State.OVER) return;
        try {
            if (GeometryOwner.keystoneRuns()) { refuse(Why.KEYSTONE_RUNS, "an auto keystone runs"); return; }
            int rule = io.refusal();
            if (rule != 0) {
                log.accept("refused by a rule of the stock");
                ended = true;
                card.refused(null, rule);
                return;
            }
            open = true;                                                  // before the call: one that fails half way gets its close
            if (!io.open(WHO)) {
                open = false;
                refuse(Why.NO_ANSWER, "the opening call did not arrive");
                return;
            }
            ZoomIo.Size s = sizes ? io.size(null) : null;
            if (s == null && shift == Kind.NONE) { refuse(Why.NO_ANSWER, "no sizes"); return; }
            size = s;
            firstLens = s == null ? -1 : s.lens;
            if (s == null) onlyThePlace(io);
            log.accept("open: " + (s == null ? "no sizes" : s.toString()));
            says = Says.NOTHING;
            turn(State.READY);
            if (shift != Kind.NONE) look(io);
            card.changed();
        } catch (Exception e) {
            refuse(Why.NO_ANSWER, String.valueOf(e));
        }
    }

    /** Without a size the picture can still be moved. */
    private void onlyThePlace(ZoomIo io) throws Exception {
        position = true;
        io.page(true, null);
    }

    /** A session that is over stays over. */
    private synchronized void turn(State to) { if (state != State.OVER) state = to; }

    private void refuse(Why why, String what) {
        log.accept("refused: " + what);
        ended = true;
        card.refused(why, 0);
    }

    private boolean works() { return open && !ended && state == State.READY; }

    /** Nothing more goes out while an auto keystone runs, which moves the lens itself. */
    private boolean keystoneCame() {
        if (!GeometryOwner.keystoneRuns()) return false;
        refuse(Why.KEYSTONE_RUNS, "an auto keystone started");
        return true;
    }

    /** The presses that wait, one after another. */
    private void press(ZoomIo io) {
        for (int dir; (dir = next()) != 0; ) press(io, dir);
    }

    /** The way of the next one, 0 = none is left: from then on the next key calls the vendor's thread again. */
    private synchronized int next() {
        int dir = works() ? Integer.signum(pending) : 0;
        pending -= dir;
        pressing = dir != 0;
        return dir;
    }

    private void press(ZoomIo io, int dir) {
        if (keystoneCame()) return;
        ZoomIo.Size before = size;
        try {
            ZoomIo.Press p = io.press(before, dir);
            size = p.size;
            log.accept((dir > 0 ? "smaller: " : "bigger: ") + p.answer + ", " + p.size);
            if (p.answer != ZoomIo.Answer.MOVED) sizeUp();
            switch (p.answer) {
                case MOVED: says = Says.NOTHING; break;
                case END: says = dir > 0 ? Says.SMALLEST : Says.BIGGEST; break;
                case REFUSED: says = Says.REFUSED; break;
                default:
                    firstLens = -1;                                       // no autofocus on a lens that nobody knows
                    refuse(Why.LENS_LOST, "the lens is not where it was sent");
                    return;
            }
            if (p.answer == ZoomIo.Answer.MOVED && shift == Kind.DIGITAL && (before.digital() || p.size.digital())) look(io);
        } catch (Exception e) {
            failed("press", e);
        }
        card.changed();
    }

    private void failed(String what, Exception e) {
        log.accept(what + ": " + e);
        sizeUp();
        says = Says.REFUSED;
    }

    private void move(ZoomIo io, Way way, boolean repeat, boolean small) {
        if (!works() || keystoneCame()) return;
        try {
            take(io, small ? io.shift().fine(way) : io.shift().press(way, repeat));
        } catch (Exception e) {
            failed("" + way, e);
            card.changed();
        }
    }

    /** A stop goes out whatever became of the session. */
    private void let(ZoomIo io, Way way) {
        if (!open) return;
        try {
            take(io, io.shift().release(way));
        } catch (Exception e) {
            log.accept("stop: " + e);                                     // the motor's own thread sends it again
        }
    }

    private void take(ZoomIo io, Place p) throws Exception {
        if (p.picture != null) picture = p.picture;
        if (p.lens != null) lens = p.lens;
        if (p.says != null) says = p.says;
        if (p.rests != Place.NEVER) card.later(Due.REST, p.rests);
        if (p.again > 0) lookIn(p.again);
        else if (p.again == 0) look(io);
        card.changed();
    }

    /** A look that comes sooner will do. */
    private void lookIn(long ms) {
        long t = now.getAsLong();
        if (lookAt > t && lookAt <= t + ms) return;
        lookAt = t + ms;
        card.later(Due.LOOK, ms);
    }

    private void look(ZoomIo io) {
        lookAt = 0;
        if (!works()) return;
        try {
            Place p = io.shift().look();
            if (!position && sizes) p = p.says(null);                     // the line belongs to the size
            take(io, p);
        } catch (Exception e) {
            log.accept("look: " + e);
        }
    }

    private void rest(ZoomIo io) {
        if (!works()) return;
        try {
            size = io.rested(size);
        } catch (Exception e) {
            log.accept("after the move: " + e);
        }
        look(io);
        card.changed();
    }

    private void turned(ZoomIo io, boolean to) {
        if (!works()) return;
        try {
            size = io.page(to, size);
            if (size == null && !to) {
                onlyThePlace(io);
                says = Says.NO_SIZES;
            }
        } catch (Exception e) {
            log.accept("page: " + e);
        }
        if (to) look(io);
        card.changed();
    }

    private void resetNow(ZoomIo io) {
        try {
            if (!works() || keystoneCame()) return;
            long wait = sizes ? io.reset() : io.home();
            if (wait >= 0) pause.accept(wait);
            if (!works()) return;
            size = sizes ? io.size(wait >= 0 ? null : size) : null;
            if (sizes && size == null) onlyThePlace(io);
            log.accept("reset: " + size);
            if (shift != Kind.NONE) look(io);
            if (says == Says.WAIT || says == Says.NOTHING) says = Says.RESET;      // else the lens is on its way
        } catch (Exception e) {
            failed("reset", e);
        } finally {
            resetting = false;
            card.changed();
        }
    }

    private void leave(ZoomIo io) {
        if (!open) return;
        open = false;
        leave(io, firstLens, () -> true, log);
    }

    /**
     * The closing calls, after a look whether the lens stands where it stood at the opening ({@code first}, -1 = nobody knows). One that
     * stands elsewhere gets its autofocus, if it still {@code may} move.
     */
    static void leave(ZoomIo io, int first, BooleanSupplier may, Consumer<String> log) {
        int last = first < 0 ? -1 : io.lens();
        boolean moved = last >= 0 && last != first && may.getAsBoolean();
        if (!io.close(WHO, moved)) log.accept("a closing call is still owed");
        log.accept("closed: lens " + first + " -> " + last);
    }
}
