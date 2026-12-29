// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.KeystoneStep;

import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/**
 * The four corners of the picture while their card is open: where the keys lead them, what the projector shows, and what goes
 * to the vendor in between. One session for one card.
 *
 * <p>The keys move a target at once, the projector follows: it takes about 0.4 s for new corners, whatever is asked of it. So
 * only the newest target goes out, never two in a row, and a held key does not run further ahead of the picture than
 * {@link #lead}: it stops near the place where the key was let go. A target that the vendor's check refuses goes back to what
 * the projector shows, unless the user moved on meanwhile.
 *
 * <p>The first corners of a session are read back. A vendor that does not have them then gets the old ones again, the card
 * closes and says why, and nothing counts as changed. Where the corners cannot be moved from what the vendor reports (they are
 * beyond the reach of the keys, or in no order that makes a picture), the card opens and waits for the reset.
 *
 * <p>Keys come on the main thread, the {@link CornersIo} works on the vendor's. An auto keystone that starts meanwhile ends the
 * session.
 */
public final class CornerSession {
    public enum State {
        /** The vendor is asked. */
        WAITS,
        READY,
        /** Only the reset helps. */
        RESET_FIRST,
        OVER
    }

    public enum Why {
        KEYSTONE_RUNS, NO_ANSWER,
        /** The corners could not be read, or are not on this panel. */
        NO_CORNERS, OUTSIDE,
        WRONG_ORDER, OUT_OF_REACH,
        /** The vendor's check refuses even the whole picture. */
        CHECK_REFUSES,
        NOT_APPLIED
    }

    /** The card. It hears everything on the vendor's thread. */
    public interface Card {
        /** Draw again. */
        void changed();

        /** The session is over before it moved anything more: {@code rule} is the text of the stock's rule, else {@code why} says it. */
        void refused(Why why, int rule);

        /** The card stays, a key did nothing. */
        void failed(Why why);

        void resetFirst(Why why);

        void limit();

        void reset();

        void saved();

        /** Asked right before corners go out: no keeps them where they are. */
        default boolean mayMove() { return true; }
    }

    /** How far a corner may be from what was sent and still be there. */
    private static final int NEAR = 8;
    private static final int READS = 3;
    private static final long READ_AGAIN_MS = 80;
    private static final int LEAD_STEPS = 8, LEAD_STEPS_MAX = 24;
    private static final String WHO = "corners";

    private final CardVendor<CornersIo> vendor;
    private final Card card;
    private final LongSupplier now;
    private final LongConsumer pause;
    private final Consumer<String> log;

    /** Guards what follows. */
    private final Object lock = new Object();
    private final float[] tx = new float[4], ty = new float[4];
    /** The panel and the kind of corners of this vendor, null before its first answer. */
    private volatile Corners kind;
    private int moves;
    /** The oldest move that did not go out yet, 0 = none. */
    private long movedAt;
    private boolean applyQueued, resetQueued;

    private volatile State state = State.WAITS;
    private volatile Corners shown;
    private volatile KeystoneStep step = KeystoneStep.stock();
    /** Main thread. */
    private int corner = Corners.TL;
    private boolean keyed;

    /** The vendor's thread. */
    private final AcceptedLine line = new AcceptedLine();
    private boolean open, ended, prepared, changed, confirmed;
    private final Times checks = new Times(), sends = new Times(), lags = new Times();

    public CornerSession(CardVendor<CornersIo> vendor, Card card, LongSupplier now, LongConsumer pause, Consumer<String> log) {
        this.vendor = vendor;
        this.card = card;
        this.now = now;
        this.pause = pause;
        this.log = log;
    }

    // ------------------------------------------------------------------ main thread

    /** The card is up. False: the vendor is not there. */
    public boolean start() { return vendor.run(this::enter); }

    public State state() { return state; }

    /** The corner that the keys move. */
    public int corner() { return corner; }

    public boolean pixelSteps() { return step.pixel(); }

    /** Where the keys led the corners, null while nobody knows them. In pixels of the panel, see {@link #shown}. */
    public boolean target(float[] x, float[] y) {
        synchronized (lock) {
            System.arraycopy(tx, 0, x, 0, 4);
            System.arraycopy(ty, 0, y, 0, 4);
            return kind != null;
        }
    }

    /** What the projector shows, also the size of its panel; null while nobody knows it. */
    public Corners shown() { return shown; }

    public int panelWidth() { return kind == null ? 1 : kind.width; }

    public int panelHeight() { return kind == null ? 1 : kind.height; }

    /** Any key but BACK. */
    public void key() {
        if (keyed || state == State.OVER) return;
        keyed = true;
        vendor.run(CornersIo::firstKey);
    }

    public void nextCorner() {
        if (state == State.READY || state == State.RESET_FIRST) corner = (corner + 1) % 4;
    }

    /** One pixel for a press, or the stock's step again. */
    public void togglePixelSteps() { log.accept("step " + (step.toggle() ? "one pixel" : "standard")); }

    /** One press or the {@code repeat}-th repeat of a held key. False: the corner is at the end of the panel. */
    public boolean move(Way way, int repeat) {
        if (state != State.READY) return true;
        boolean atEnd;
        synchronized (lock) {
            if (resetQueued) return true;
            int dx = way == Way.LEFT ? -1 : way == Way.RIGHT ? 1 : 0, dy = way == Way.UP ? -1 : way == Way.DOWN ? 1 : 0;
            float x = ahead(tx[corner], dx * step.x(), kind.lastX, shown.x(corner), repeat);
            float y = ahead(ty[corner], dy * step.y(), kind.lastY, shown.y(corner), repeat);
            atEnd = x == tx[corner] && dx != 0 && (dx < 0 ? x <= 0 : x >= kind.lastX) || y == ty[corner] && dy != 0 && (dy < 0 ? y <= 0 : y >= kind.lastY);
            if (x == tx[corner] && y == ty[corner]) return !atEnd;
            tx[corner] = x;
            ty[corner] = y;
            moves++;
            if (movedAt == 0) movedAt = now.getAsLong();
            if (applyQueued) return true;
            applyQueued = true;
        }
        if (!vendor.run(this::applyNewest)) synchronized (lock) { applyQueued = false; }
        return true;
    }

    /** {@code from} moved by {@code step} on one axis: within the panel, and with a held key not too far ahead of the picture, but never back against the key. */
    private static float ahead(float from, float step, int last, int shown, int repeat) {
        if (step == 0) return from;
        float to = Math.max(0, Math.min(last, from + step * faster(repeat)));
        if (repeat == 0) return to;
        float lead = lead(repeat) * Math.abs(step);
        to = Math.max(shown - lead, Math.min(shown + lead, to));
        return step > 0 ? Math.max(from, to) : Math.min(from, to);
    }

    private static float faster(int repeat) { return repeat >= 40 ? 16 : repeat >= 20 ? 8 : repeat >= 10 ? 4 : repeat >= 4 ? 2 : 1; }

    /** So many steps the target may be ahead of the picture while a key is held. */
    static float lead(int repeat) { return Math.min(LEAD_STEPS * faster(repeat), LEAD_STEPS_MAX); }

    public void reset() {
        if (state != State.READY && state != State.RESET_FIRST) return;
        synchronized (lock) {
            if (resetQueued) return;
            resetQueued = true;
        }
        if (!vendor.run(this::resetNow)) synchronized (lock) { resetQueued = false; }
    }

    /** The card is gone. {@code left} runs once the last call went out, at once when there is no vendor. */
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

    private void enter(CornersIo io) {
        if (state == State.OVER) return;
        try {
            if (!open(io)) return;
            KeystoneStep own = io.step();
            Corners is = first(io);
            if (is == null) return;
            boolean picture = is.plausible();
            boolean ready = picture && (io.startsAnywhere() || io.check(is));
            log.accept("open at " + is + " raw " + is.raw() + (ready ? "" : picture ? ": the check refuses them" : ": not in the order of a picture"));
            Corners full = io.full();
            if (!ready && full != null && !io.check(full)) { refuse(picture ? Why.CHECK_REFUSES : Why.WRONG_ORDER, "the check refuses the whole picture too"); return; }
            if (ready) shown = is;
            put(ready || full == null ? is : full);
            if (step.pixel()) own.toggle();
            step = own;
            turn(ready ? State.READY : State.RESET_FIRST);
            if (!ready) card.resetFirst(picture ? Why.OUT_OF_REACH : Why.WRONG_ORDER);
            card.changed();
        } catch (Exception e) {
            refuse(Why.NO_ANSWER, String.valueOf(e));
        }
    }

    /** The opening call; false: refused. */
    private boolean open(CornersIo io) throws Exception {
        if (GeometryOwner.keystoneRuns()) { refuse(Why.KEYSTONE_RUNS, "an auto keystone runs"); return false; }
        int rule = io.refusal();
        if (rule != 0) {
            log.accept("refused by a rule of the stock");
            card.refused(null, rule);
            return false;
        }
        open = io.open(WHO);
        if (!open) refuse(Why.NO_ANSWER, "the opening call did not arrive");
        return open;
    }

    /** The corners that the vendor has; null: refused. */
    private Corners first(CornersIo io) throws Exception {
        try {
            Corners is = io.read();
            if (is == null) refuse(Why.NO_CORNERS, "no corners");
            return is;
        } catch (Exception e) {
            if (!io.badReply(e)) throw e;
            String m = String.valueOf(e.getMessage());
            refuse(m.contains(" not in ") || m.contains("out of range") ? Why.OUTSIDE : Why.NO_CORNERS, "corners: " + m);
            return null;
        }
    }

    /** A session that is over stays over. */
    private synchronized void turn(State to) { if (state != State.OVER) state = to; }

    private void refuse(Why why, String what) {
        log.accept("refused: " + what);
        ended = true;
        card.refused(why, 0);
    }

    /** Nothing more goes out while an auto keystone runs, which measures the picture. */
    private boolean keystoneCame() {
        if (!GeometryOwner.keystoneRuns()) return false;
        refuse(Why.KEYSTONE_RUNS, "an auto keystone started");
        return true;
    }

    private void applyNewest(CornersIo io) {
        synchronized (lock) { applyQueued = false; }
        if (!open || ended || shown == null || keystoneCame()) return;
        int seq;
        long since;
        Corners to;
        synchronized (lock) {
            seq = moves;
            since = movedAt;
            movedAt = 0;
            to = target();
        }
        if (to.near(shown, 0)) return;
        try {
            if (send(io, to, since, false)) {
                if (!ended && io.readsBack()) readBack(io, seq);
                return;
            }
            card.limit();
        } catch (Exception e) {
            log.accept("move: " + e);
            card.failed(Why.NO_ANSWER);
        }
        back(shown, seq);
    }

    /** Under the lock: the target as the vendor gets it. */
    private Corners target() {
        Corners c = kind.copy();
        for (int i = 0; i < 4; i++) c.set(i, clamp(Math.round(tx[i]), kind.lastX), clamp(Math.round(ty[i]), kind.lastY));
        return c;
    }

    private static int clamp(int v, int last) { return Math.max(0, Math.min(last, v)); }

    /** {@code to} through the check and out. False: refused, the projector shows what it did. True with {@link #ended}: the vendor does not have them. */
    private boolean send(CornersIo io, Corners to, long since, boolean alwaysAsk) throws Exception {
        if (!to.plausible()) {
            log.accept("no picture: " + to);
            return false;
        }
        Corners before = shown;
        boolean ask = alwaysAsk || line.asks(to);
        if (ask) {
            long t = now.getAsLong();
            boolean good = io.check(to);
            checks.add(now.getAsLong() - t);
            if (!good) {
                line.refused();
                log.accept("the check refuses " + to);
                return false;
            }
        }
        if (!put(io, to, since)) {
            restore(io);
            return true;
        }
        if (ask) line.took(before, to);
        shown = to;
        if (!changed) io.moved(false);
        changed = true;
        card.changed();
        return true;
    }

    /** False: the vendor does not have them. Only the first corners of a session are asked for. */
    private boolean put(CornersIo io, Corners to, long since) throws Exception {
        if (!prepared) {
            prepared = true;
            io.prepare();
        }
        long t = now.getAsLong();
        int answer = apply(io, to);
        long done = now.getAsLong();
        sends.add(done - t);
        if (since > 0) lags.add(done - since);
        if (confirmed) return true;
        for (int i = 1; i <= READS; i++) {
            Corners is = readOrNull(io);
            log.accept("first corners " + to + " -> " + answer + ", read " + i + ": " + (is == null ? "-" : is + " raw " + is.raw()));
            if (is != null && is.near(to, NEAR)) {
                confirmed = true;
                return true;
            }
            if (i < READS) pause.accept(READ_AGAIN_MS);
        }
        return false;
    }

    private int apply(CornersIo io, Corners to) throws Exception {
        if (!card.mayMove()) throw new IllegalStateException("nothing may move now");
        return io.apply(to);
    }

    private Corners readOrNull(CornersIo io) {
        try {
            return io.read();
        } catch (Exception e) {
            log.accept("read: " + e.getMessage());
            return null;
        }
    }

    /** The vendor did not take the first corners: it gets the old ones, and the session ends. */
    private void restore(CornersIo io) {
        Corners old = shown;
        if (old != null) {
            try {
                if (io.check(old)) log.accept("the old corners again -> " + apply(io, old));
            } catch (Exception e) {
                log.accept("the old corners again: " + e);
            }
        }
        refuse(Why.NOT_APPLIED, "the vendor does not have the new corners");
    }

    /** The vendor may hold other corners than it was sent: they count, unless the user moved on. */
    private void readBack(CornersIo io, int seq) {
        Corners is = readOrNull(io);
        if (is == null || is.near(shown, NEAR)) return;
        log.accept("the vendor holds " + is + " instead of " + shown);
        shown = is;
        line.forget();
        back(is, seq);
    }

    /** The target goes back to {@code to}, unless the user moved on: then the next move decides. */
    private void back(Corners to, int seq) {
        synchronized (lock) {
            if (moves != seq) return;
            put(to);
        }
        card.changed();
    }

    private void put(Corners to) {
        synchronized (lock) {
            kind = to;
            for (int c = 0; c < 4; c++) {
                tx[c] = to.x(c);
                ty[c] = to.y(c);
            }
        }
    }

    private void resetNow(CornersIo io) {
        try {
            if (!open || ended || keystoneCame()) return;
            String sent = io.reset();
            Corners full = io.full(), is = null;
            boolean there = false;
            for (int i = 1; sent != null && !there && i <= READS; i++) {
                if (i > 1) pause.accept(READ_AGAIN_MS);
                is = readOrNull(io);
                there = is != null && (full == null ? i == READS && is.plausible() : is.near(full, NEAR));
            }
            log.accept("reset: " + sent + ", the vendor has " + is);
            if (there) confirmed = true;
            else if (full == null) { card.failed(sent == null ? Why.NO_ANSWER : Why.NOT_APPLIED); return; }
            else if (!io.check(full)) { card.failed(Why.CHECK_REFUSES); return; }
            else if (!put(io, full, 0)) { restore(io); return; }
            line.forget();
            shown = full == null ? is : full;
            changed = true;
            io.moved(true);
            put(shown);
            turn(State.READY);
            card.reset();
            card.changed();
        } catch (Exception e) {
            log.accept("reset: " + e);
            card.failed(Why.NO_ANSWER);
        } finally {
            synchronized (lock) { resetQueued = false; }
        }
    }

    private void leave(CornersIo io) {
        if (!open) return;
        last(io);
        open = false;
        boolean saved = changed && confirmed;
        io.finish(saved);
        Corners is = saved ? readOrNull(io) : null;
        boolean elsewhere = is != null && !is.near(shown, NEAR);
        if (!io.close(WHO, saved)) log.accept("a closing call is still owed");
        log.accept("closed at " + shown + (elsewhere ? ", the vendor has " + is : "") + "; sent " + sends + ", checks " + checks + ", behind the key " + lags);
        if (saved && !elsewhere) card.saved();
    }

    /** What the card shows is what gets saved, also when its last move did not go out. */
    private void last(CornersIo io) {
        if (ended || shown == null) return;
        Corners to;
        long since;
        synchronized (lock) {
            to = target();
            since = movedAt;
            movedAt = 0;
        }
        if (to.near(shown, 0)) return;
        if (GeometryOwner.keystoneRuns()) {
            log.accept("the last move stays out: an auto keystone runs");
            return;
        }
        try {
            send(io, to, since, true);
        } catch (Exception e) {
            log.accept("the last move: " + e);
        }
    }

    private static final class Times {
        private int n;
        private long sum, max;

        void add(long ms) {
            n++;
            sum += ms;
            max = Math.max(max, ms);
        }

        @Override public String toString() { return n == 0 ? "0" : n + " (" + sum / n + " ms, at most " + max + ")"; }
    }
}
