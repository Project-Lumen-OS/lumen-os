// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.frames;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import org.lumen.aipq.FrameStats;

/**
 * The ONE frame capture of Lumen Core on the MT9681 family (the "frames" capability of the family's module
 * capabilities): a single thread captures at a fixed pace ({@link #PACE_MS}) while any module holds a frames lease, and
 * each frame is reduced in ONE pass to what the modules asked for (FrameStats.scan: Dynamic laser's scene stats,
 * ClipGuard's peak and white count, Turn off light on black frames' lit pixels). The latest frame is one immutable value
 * behind a volatile reference with its number ({@link Frame#seq}): a module's call reads it without a lock when a newer
 * frame is already there, never waits for a capture in progress (the capture runs outside the hub's monitor) and waits
 * (at most {@link #WAIT_MS}) only for a frame newer than the last one IT saw, or than the number it names
 * ({@code after}), so every module counts each frame once and a module that asks faster than the pace simply waits for
 * the next frame instead of polling.
 *
 * <p>Before: each module's call captured under one monitor of the module capabilities (captureOneSync plus a full stats
 * pass per call, two passes for the lit and the stats), ClipGuard polled every 16 ms, and a DBLE switch waited behind a
 * capture (LR-DSYG5C, X50 Ultra: "Long monitor contention" on the capabilities' lit "in off() for 105ms", the projector
 * process at 62 % CPU). Plain Java: {@link #step} is the loop's body and host tests drive it with their own clock.
 */
public final class FrameHub {
    /** The capture's pace: one frame every 40 ms at most (25 a second, the film rate; the vendor's own capture
     *  delivered about 20 a second on a TITAN Noir Max, FS Home Theater 2026-12-13). */
    public static final long PACE_MS = 40L;
    /** A call waits at most this long for a frame newer than its last one (the first frame of a session too). */
    public static final long WAIT_MS = 300L;
    /** A capture session that cannot open is tried again after this long. */
    public static final long RETRY_MS = 1000L;
    /** A client that makes no call for this long is dropped (the capture closes with its last client). */
    public static final long LEASE_MS = 3000L;

    /** One captured frame reduced in one pass: its stats (null when none were asked) and its lit pixels. */
    public static final class Shot {
        public final FrameStats stats;
        public final int lit;

        public Shot(FrameStats stats, int lit) {
            this.stats = stats;
            this.lit = lit;
        }
    }

    /** The family's one capture (VssFrames): one VSS session, a frame per call. */
    public interface Capture {
        boolean open() throws Exception;

        /**
         * One frame reduced in one pass: stats when {@code bar} &gt;= 0 (bar luma, subtitle band), the lit pixels when
         * {@code black} &gt;= 0 (black level, noise ceiling, pixels allowed); null when the capture failed.
         */
        Shot next(int bar, int subtitle, int black, int noiseMax, int allow) throws Exception;

        void close();

        int width();

        int height();
    }

    /** One captured frame: its number, when it was taken, what the capture took, and what it was reduced to. */
    public static final class Frame {
        public final long seq, at;
        public final int captureMs;
        /** Null when no client wanted stats at that frame. */
        public final FrameStats stats;
        /** FrameStats.NO_LIT when no client wanted the lit count; {@link #litAsk} its level. */
        public final int lit;
        final long litAsk;

        Frame(long seq, long at, int captureMs, FrameStats stats, int lit, long litAsk) {
            this.seq = seq;
            this.at = at;
            this.captureMs = captureMs;
            this.stats = stats;
            this.lit = lit;
            this.litAsk = litAsk;
        }
    }

    /** How a hub's loop runs: a thread of its own on a unit, nothing in host tests (they call step). */
    public interface Runner {
        void start(Runnable loop);

        void sleep(long ms) throws InterruptedException;
    }

    private static final class Client {
        volatile long at;
        final AtomicLong seen = new AtomicLong();
        volatile boolean stats, lit;
    }

    private final Capture capture;
    private final LongSupplier clock;
    private final Runner runner;
    private final long waitMs;
    private final Object lock = new Object();
    private final Map<Object, Client> clients = new ConcurrentHashMap<>();
    private volatile Frame latest;
    private volatile int bar = -1, sub, black = -1, noiseMax, allow;
    private boolean running;
    private volatile boolean open;
    private long seq, retryAt = Long.MIN_VALUE;

    public FrameHub(Capture capture, LongSupplier clock, Runner runner, long waitMs) {
        this.capture = capture;
        this.clock = clock;
        this.runner = runner;
        this.waitMs = waitMs;
    }

    /** The hub of a unit: its loop on the thread "LumenFrames". */
    public static Runner thread() {
        return new Runner() {
            @Override public void start(Runnable loop) {
                Thread t = new Thread(loop, "LumenFrames");
                t.setDaemon(true);
                t.start();
            }

            @Override public void sleep(long ms) throws InterruptedException { java.util.concurrent.TimeUnit.MILLISECONDS.sleep(ms); }
        };
    }

    public int width() { return capture.width(); }

    public int height() { return capture.height(); }

    /** The latest frame, null before the first one. */
    public Frame latest() { return latest; }

    /**
     * A frame with stats for {@code client} (bar luma and subtitle band of FrameStats): the first frame newer than
     * {@code after} (the module's own last number; negative: the last frame this client got) that carries stats; null
     * when none came within the wait (no capture, a stall).
     */
    public Frame stats(Object client, int barLuma, int subtitle, long after) throws InterruptedException {
        synchronized (lock) {
            Client c = join(client);
            c.stats = true;
            bar = Math.max(0, barLuma);
            sub = subtitle;
        }
        return await(client, after, f -> f.stats != null);
    }

    /** A frame with the lit count at this level for {@code client}: as {@link #stats}. */
    public Frame lit(Object client, int blackLevel, int noise, int allowance, long after) throws InterruptedException {
        long ask = litAsk(blackLevel, noise, allowance);
        synchronized (lock) {
            Client c = join(client);
            c.lit = true;
            black = Math.max(0, blackLevel);
            noiseMax = noise;
            allow = allowance;
        }
        return await(client, after, f -> f.lit != FrameStats.NO_LIT && f.litAsk == ask);
    }

    private static long litAsk(int black, int noise, int allowance) {
        return ((long) (black & 0xffff) << 48) | ((long) (noise & 0xffff) << 32) | (allowance & 0xffffffffL);
    }

    /** Under the lock: the client's lease renewed (joined when new), the loop started when it was not running. */
    private Client join(Object client) {
        Client c = clients.computeIfAbsent(client, k -> new Client());
        c.at = clock.getAsLong();
        if (!running) {
            running = true;
            runner.start(this::loop);
        }
        return c;
    }

    /**
     * The first frame newer than {@code after} (or the client's last) that {@code wanted} accepts: read without a lock
     * when it is already there, else waited for at most the hub's wait.
     */
    private Frame await(Object client, long after, Predicate<Frame> wanted) throws InterruptedException {
        Client c = clients.get(client);
        Frame f = latest;
        if (c != null && take(c, f, after, wanted)) return f;           // lock-free: a newer frame is already there
        long deadline = clock.getAsLong() + waitMs;
        synchronized (lock) {
            while (true) {
                c = clients.get(client);
                f = latest;
                if (c == null) return null;                                // closed meanwhile
                if (take(c, f, after, wanted)) return f;
                long left = deadline - clock.getAsLong();
                if (left <= 0) return null;
                lock.wait(left);
            }
        }
    }

    /** {@code f} is one {@code wanted} newer than {@code after} or, without one, than the client's last frame. */
    private static boolean take(Client c, Frame f, long after, Predicate<Frame> wanted) {
        if (f == null || !wanted.test(f)) return false;
        if (f.seq <= (after >= 0 ? after : c.seen.get())) return false;
        c.seen.accumulateAndGet(f.seq, Math::max);
        return true;
    }

    /** A client lets go (frames.close, its death): the capture closes with its last client (the loop ends). */
    public void close(Object client) {
        synchronized (lock) {
            clients.remove(client);
            asks();
            lock.notifyAll();
        }
    }

    /** The leases' watchdog (every second): a client silent over {@link #LEASE_MS} is dropped. */
    public void tick() {
        long now = clock.getAsLong();
        synchronized (lock) {
            clients.entrySet().removeIf(e -> now - e.getValue().at > LEASE_MS);
            asks();
        }
    }

    /** Under the lock: no stats or lit counted once no client of that kind is left. */
    private void asks() {
        if (clients.values().stream().noneMatch(c -> c.stats)) bar = -1;
        if (clients.values().stream().noneMatch(c -> c.lit)) black = -1;
    }

    /** The loop of the capture thread: a step, then the rest of the pace; it ends (and closes) with the last client. */
    private void loop() {
        try {
            while (true) {
                long t0 = clock.getAsLong();
                if (!step()) return;
                long left = PACE_MS - (clock.getAsLong() - t0);
                if (left > 0) runner.sleep(left);
            }
        } catch (InterruptedException e) {
            synchronized (lock) {
                running = false;
            }
            closeCapture();
        }
    }

    /**
     * One capture of the loop: false when no client is left (the session closed, the loop ends). A session that does
     * not open is tried again {@link #RETRY_MS} later; a failed frame publishes nothing (a waiting call times out, a
     * failed capture never switches the light off).
     */
    public boolean step() throws InterruptedException {
        synchronized (lock) {
            if (clients.isEmpty()) {
                running = false;
                closeCapture();
                lock.notifyAll();
                return false;
            }
        }
        long t0 = clock.getAsLong();
        if (!open) {
            if (retryAt != Long.MIN_VALUE && t0 < retryAt) return true;
            boolean ok;
            try {
                ok = capture.open();
            } catch (Exception e) {
                ok = false;
            }
            if (!ok) {
                retryAt = t0 + RETRY_MS;
                return true;
            }
            open = true;
            retryAt = Long.MIN_VALUE;
        }
        int b = bar, s = sub, k = black, n = noiseMax, a = allow;
        Shot shot;
        try {
            shot = capture.next(b, s, k, n, a);
        } catch (Exception e) {
            shot = null;
        }
        if (shot == null) return true;
        long t1 = clock.getAsLong();
        Frame f = new Frame(++seq, t1, (int) Math.max(0, t1 - t0), b >= 0 ? shot.stats : null,
                k >= 0 ? shot.lit : FrameStats.NO_LIT, litAsk(k, n, a));
        synchronized (lock) {
            latest = f;
            lock.notifyAll();
        }
        return true;
    }

    private void closeCapture() {
        if (open) capture.close();
        open = false;
    }

    /** The capture session is open now. */
    public boolean capturing() { return open; }

    /** The clients holding a frames lease now. */
    public int clients() {
        synchronized (lock) {
            return clients.size();
        }
    }
}
