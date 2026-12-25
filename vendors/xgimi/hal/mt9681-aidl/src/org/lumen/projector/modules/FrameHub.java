// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import org.lumen.aipq.FrameStats;
import org.lumen.core.FrameFeed;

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
 * <p>The analysis feed (Core API level 9, {@code frames.feed}: the picture HUD and the overlay modules) rides on the same
 * capture: a frame carries a {@link FrameFeed} at most every {@link #FEED_MS}, reduced once for every feed client; while
 * only feed clients hold a lease the loop captures at that pace instead of {@link #PACE_MS}, so the feed never opens a
 * capture of its own and never makes the capture faster. The latest frame with a feed is kept beside the latest frame:
 * while a light module runs, five of six frames carry none, and a client that looks four times a second must not have to
 * hit the sixth one (its numbers were gone for seconds).
 *
 * <p>Before: each module's call captured under one monitor of the module capabilities (captureOneSync plus a full stats
 * pass per call, two passes for the lit and the stats), ClipGuard polled every 16 ms, and a DBLE switch waited behind a
 * capture (a user report, X50 Ultra: "Long monitor contention" on the capabilities' lit "in off() for 105ms", the projector
 * process at 62 % CPU). Plain Java: {@link #step} is the loop's body and host tests drive it with their own clock.
 */
public final class FrameHub {
    /** The capture's pace: one frame every 40 ms at most (25 a second, the film rate; the vendor's own capture
     *  delivered about 20 a second on a TITAN Noir Max, a tester 2026-12-13). */
    public static final long PACE_MS = 40L;
    /** A call waits at most this long for a frame newer than its last one (the first frame of a session too). */
    public static final long WAIT_MS = 300L;
    /** A capture session that cannot open is tried again after this long. */
    public static final long RETRY_MS = 1000L;
    /** A client that makes no call for this long is dropped (the capture closes with its last client). */
    public static final long LEASE_MS = 3000L;
    /** The analysis feed's pace (CoreProtocol.FEED_MS): one reduced feed frame every 250 ms at most. */
    public static final long FEED_MS = 250L;
    /** A loop that sleeps the feed's pace wakes a few ms early or late: a feed frame may come this much sooner. */
    static final long FEED_SLACK_MS = 10L;
    /** A feed call waits at most this long (CoreProtocol.FEED_WAIT_MAX_MS). */
    public static final long FEED_WAIT_MAX_MS = 600L;

    /** One captured frame reduced in one pass: its stats (null when none were asked) and its lit pixels. */
    public static final class Shot {
        public final FrameStats stats;
        public final int lit;
        /** The analysis feed of this frame, null when none was asked or the layout has none. */
        public final FrameFeed feed;

        public Shot(FrameStats stats, int lit) {
            this(stats, lit, null);
        }

        public Shot(FrameStats stats, int lit, FrameFeed feed) {
            this.stats = stats;
            this.lit = lit;
            this.feed = feed;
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

        /**
         * As {@link #next(int, int, int, int, int)} and, in the same pass over the frame, its analysis feed when
         * {@code feed} &gt; 0 ({@link #FEED_NUMBERS}: the numbers, {@link #FEED_PLANES}: with the thumbnails). A capture
         * without a feed of its own answers none.
         */
        default Shot next(int bar, int subtitle, int black, int noiseMax, int allow, int feed) throws Exception {
            return next(bar, subtitle, black, noiseMax, allow);
        }

        /** Why the last capture gave no frame: "secure" (protected video), else "no_video". */
        default String refused() { return "no_video"; }

        /** The capture point of the feed's frames (-1 unknown) and whether Lumen's own UI is blended into them. */
        default int feedPoint() { return -1; }

        default boolean feedOsd() { return false; }

        void close();

        int width();

        int height();
    }

    /** {@link Capture#next(int, int, int, int, int, int)}'s feed: none, the numbers, the numbers and the thumbnails. */
    public static final int FEED_NONE = 0, FEED_NUMBERS = 1, FEED_PLANES = 2;

    /** One captured frame: its number, when it was taken, what the capture took, and what it was reduced to. */
    public static final class Frame {
        public final long seq, at;
        public final int captureMs;
        /** Null when no client wanted stats at that frame. */
        public final FrameStats stats;
        /** FrameStats.NO_LIT when no client wanted the lit count; {@link #litAsk} its level. */
        public final int lit;
        final long litAsk;
        /** The analysis feed (null when no feed client wanted it at this frame or its feed pace had not come). */
        public final FrameFeed feed;

        Frame(long seq, long at, int captureMs, FrameStats stats, int lit, long litAsk, FrameFeed feed) {
            this.seq = seq;
            this.at = at;
            this.captureMs = captureMs;
            this.stats = stats;
            this.lit = lit;
            this.litAsk = litAsk;
            this.feed = feed;
        }
    }

    /** How a hub's loop runs: a thread of its own on a unit, nothing in host tests (they call step). */
    public interface Runner {
        void start(Runnable loop);

        void sleep(long ms) throws InterruptedException;
    }

    private static final class Client {
        volatile long at;
        /** The last frame this client got, and the last feed frame: a client of both misses neither. */
        final AtomicLong seen = new AtomicLong(), seenFeed = new AtomicLong();
        volatile boolean stats, lit, feed, planes;
    }

    private final Capture capture;
    private final LongSupplier clock;
    private final Runner runner;
    private final long waitMs;
    private final Object lock = new Object();
    private final Map<Object, Client> clients = new ConcurrentHashMap<>();
    private volatile Frame latest, latestFeed;
    /** The last capture that was to bring a feed brought none (protected video, no video, no session). */
    private volatile boolean feedFailed;
    private volatile int bar = -1, sub, black = -1, noiseMax, allow, feed = FEED_NONE;
    /** Whether a stats or lit client holds a lease (the capture runs at {@link #PACE_MS}, else at {@link #FEED_MS}). */
    private volatile boolean fast;
    private boolean running;
    private volatile boolean open;
    private long seq, retryAt = Long.MIN_VALUE, feedAt = Long.MIN_VALUE / 2;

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

    /** The number of the last feed frame that {@code client} got, 0 before its first one. */
    public long feedSeen(Object client) {
        Client c = clients.get(client);
        return c == null ? 0 : c.seenFeed.get();
    }

    /**
     * A frame with stats for {@code client} (bar luma and subtitle band of FrameStats): the first frame newer than
     * {@code after} (the module's own last number; negative: the last frame this client got) that carries stats; null
     * when none came within the wait (no capture, a stall).
     */
    public Frame stats(Object client, int barLuma, int subtitle, long after) throws InterruptedException {
        synchronized (lock) {
            Client c = join(client);
            c.stats = true;
            fast = true;
            bar = Math.max(0, barLuma);
            sub = subtitle;
        }
        return await(client, after, false, f -> f.stats != null, waitMs);
    }

    /** A frame with the lit count at this level for {@code client}: as {@link #stats}. */
    public Frame lit(Object client, int blackLevel, int noise, int allowance, long after) throws InterruptedException {
        long ask = litAsk(blackLevel, noise, allowance);
        synchronized (lock) {
            Client c = join(client);
            c.lit = true;
            fast = true;
            black = Math.max(0, blackLevel);
            noiseMax = noise;
            allow = allowance;
        }
        return await(client, after, false, f -> f.lit != FrameStats.NO_LIT && f.litAsk == ask, waitMs);
    }

    /**
     * A frame with the analysis feed for {@code client} ({@code planes}: with the luma and chroma thumbnails): the first
     * feed frame newer than {@code after} (negative: the last one this client got), waited for at most {@code waitMs}
     * (capped at {@link #FEED_WAIT_MAX_MS}); null when none came (no newer one yet, or none at all: {@link #refused}).
     */
    public Frame feed(Object client, boolean planes, long after, long waitMs) throws InterruptedException {
        synchronized (lock) {
            Client c = join(client);
            c.feed = true;
            c.planes = planes;
            asks();
        }
        return await(client, after, true, f -> !planes || f.feed.luma != null,
                Math.max(0, Math.min(waitMs, FEED_WAIT_MAX_MS)));
    }

    /**
     * Why the capture gives no feed frame now ("secure", "no_video"; Capture.refused), "" while it gives them and the
     * next one is only not due yet.
     */
    public String refused() { return latestFeed != null && !feedFailed ? "" : capture.refused(); }

    /** The feed's capture point and whether the UI is in its frames (Capture.feedPoint, feedOsd). */
    public int feedPoint() { return capture.feedPoint(); }

    public boolean feedOsd() { return capture.feedOsd(); }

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
     * The first frame newer than {@code after} (or the client's last) that {@code wanted} accepts, {@code ofFeed}: among
     * those that carry the feed. Read without a lock when it is already there, else waited for at most {@code wait}.
     */
    private Frame await(Object client, long after, boolean ofFeed, Predicate<Frame> wanted, long wait)
            throws InterruptedException {
        Client c = clients.get(client);
        Frame f = ofFeed ? latestFeed : latest;
        if (c != null && take(ofFeed ? c.seenFeed : c.seen, f, after, wanted)) return f;   // lock-free: already there
        long deadline = clock.getAsLong() + wait;
        synchronized (lock) {
            while (true) {
                c = clients.get(client);
                f = ofFeed ? latestFeed : latest;
                if (c == null) return null;                                // closed meanwhile
                if (take(ofFeed ? c.seenFeed : c.seen, f, after, wanted)) return f;
                long left = deadline - clock.getAsLong();
                if (left <= 0) return null;
                lock.wait(left);
            }
        }
    }

    /** {@code f} is one {@code wanted} newer than {@code after} or, without one, than the client's last ({@code seen}). */
    private static boolean take(AtomicLong seen, Frame f, long after, Predicate<Frame> wanted) {
        if (f == null || !wanted.test(f)) return false;
        if (f.seq <= (after >= 0 ? after : seen.get())) return false;
        seen.accumulateAndGet(f.seq, Math::max);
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

    /** Under the lock: no stats, lit or feed counted once no client of that kind is left; the pace follows. */
    private void asks() {
        if (clients.values().stream().noneMatch(c -> c.stats)) bar = -1;
        if (clients.values().stream().noneMatch(c -> c.lit)) black = -1;
        fast = clients.values().stream().anyMatch(c -> c.stats || c.lit);
        feed = clients.values().stream().anyMatch(c -> c.feed && c.planes) ? FEED_PLANES
                : clients.values().stream().anyMatch(c -> c.feed) ? FEED_NUMBERS : FEED_NONE;
        if (feed == FEED_NONE) latestFeed = null;               // the next feed client starts with a frame of its own time
    }

    /** The loop's pace now: {@link #PACE_MS} with a stats or lit client, else the feed's {@link #FEED_MS}. */
    public long pace() { return fast ? PACE_MS : FEED_MS; }

    /** The loop of the capture thread: a step, then the rest of the pace; it ends (and closes) with the last client. */
    private void loop() {
        try {
            while (true) {
                long t0 = clock.getAsLong();
                if (!step()) return;
                long left = pace() - (clock.getAsLong() - t0);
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
                feedFailed = true;
                retryAt = t0 + RETRY_MS;
                return true;
            }
            open = true;
            retryAt = Long.MIN_VALUE;
        }
        int b = bar, s = sub, k = black, n = noiseMax, a = allow;
        int fd = feed != FEED_NONE && t0 - feedAt >= FEED_MS - FEED_SLACK_MS ? feed : FEED_NONE;   // the feed's pace
        Shot shot;
        try {
            shot = fd == FEED_NONE ? capture.next(b, s, k, n, a) : capture.next(b, s, k, n, a, fd);
        } catch (Exception e) {
            shot = null;
        }
        if (fd != FEED_NONE) feedFailed = shot == null || shot.feed == null;
        if (shot == null) return true;
        long t1 = clock.getAsLong();
        FrameFeed ff = fd != FEED_NONE ? shot.feed : null;
        if (ff != null) feedAt = t0;
        Frame f = new Frame(++seq, t1, (int) Math.max(0, t1 - t0), b >= 0 ? shot.stats : null,
                k >= 0 ? shot.lit : FrameStats.NO_LIT, litAsk(k, n, a), ff);
        synchronized (lock) {
            latest = f;
            if (ff != null) latestFeed = f;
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
