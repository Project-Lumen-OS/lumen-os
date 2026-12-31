// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The session of the option "Dynamic laser (beta)" ({@link DynamicLight}): one frame after the other from the family's
 * frame source, the rule's level, the light written when it moved enough. Started while the option is on and Android is
 * awake, stopped when the option goes off or Android sleeps.
 *
 * <p>Safety (the light always comes back): every write is runtime only (the family's light writes
 * nothing to its store, see {@link Light#set}); before the first dimmed write the journal is marked ({@link Journal}), so
 * a crash of the app ({@link #onCrash}), its next start or the wake after a sleep ({@link #restore}) gives the user's
 * light back; a frame source that fails {@link DynamicLight.Tuning#errors} times or a capture that hangs longer than
 * {@link DynamicLight.Tuning#staleMs} gives it back too (watchdog). While the family says the rule must not act
 * ({@link Light#paused}: HDR, game mode, 3D, the light off by Full frame to black or by the user, the vendor's own
 * dynamic black on) the light is the user's own, no frame is captured, and the rule starts over. Writes are limited to a change of
 * {@link DynamicLight.Tuning#minStep} and one per {@link DynamicLight.Tuning#writeMs}; a level that stays below the user's light is sent
 * again every {@link #HOLD_MS}. Plain Java: {@link #step} is the loop's body and host tests drive it directly.
 */
public final class DynamicLightRun {
    /** The family's frame source (the same capture as Full frame to black). */
    public interface Frames {
        /** Opens a capture session; false = no frame source now (the run tries again retryMs later). */
        boolean open() throws Exception;

        /** The stats of the frame on screen now, null when the capture failed. */
        FrameStats next() throws Exception;

        void close();
    }

    /** The family's light. */
    public interface Light {
        /** The user's own light now on the family's scale (per mille), negative when it cannot be read. */
        int user() throws Exception;

        /** The light at {@code permille} of the family's scale, runtime only (nothing stored). */
        void set(int permille) throws Exception;

        /** The user's own light back, runtime only. */
        void restore() throws Exception;

        /** True while the rule must not act (HDR, game, 3D, light off, the vendor's own dynamic black). */
        boolean paused();
    }

    /** Whether the light is dimmed by this option now, kept over an app restart within one boot. */
    public interface Journal {
        boolean owed();

        void owe(boolean dimmed);
    }

    private final DynamicLight rule;
    private final DynamicLight.Tuning t;
    private final Frames frames;
    private final Light light;
    private final Journal journal;
    private final BlackFrameRun.Clock clock;
    private final BlackFrameRun.Log log;
    private boolean opened;
    /**
     * The rule does not act: no frame has come yet that may be dimmed, or the family said no at the last one (HDR, 3D, game, the light off, a DBLE
     * turned on).
     */
    private volatile boolean paused = true;
    private int fails, written = -1, user = -1;
    private long writtenAt = -1, userAt;
    private volatile long frameAt = -1;
    private Thread thread, watchdog;
    private volatile int session;
    private volatile boolean relightOnExit = true;
    private final Object lightLock = new Object();
    /** The user's light is read again this often while a session runs, ms (he may change it). */
    static final long USER_MS = 2000;
    /** In a pause the family is asked this often whether it is over, ms. Each question is some reads of the vendor. */
    static final long PAUSE_MS = 1000;
    /**
     * A dimmed level that does not change is sent again this often, ms. The vendor sends a level of its own every two to three minutes, when a laser
     * has become warmer or colder. In the log of one projector that was the level of the user and ended the dim, in that of another one the dim
     * stayed. A call takes the vendor 9 to 50 ms, and a scene that jumps to the full light is worse.
     */
    static final long HOLD_MS = 1000;
    /** When a light that did not hear that it is the user's again is told once more ({@link BlackFrameRun#AGAIN_MS}). */
    private volatile long againAt;

    public DynamicLightRun(DynamicLight rule, Frames frames, Light light, Journal journal, BlackFrameRun.Clock clock,
            BlackFrameRun.Log log) {
        this.rule = rule;
        this.t = rule.tuning();
        this.frames = frames;
        this.light = light;
        this.journal = journal;
        this.clock = clock;
        this.log = log;
    }

    public DynamicLight rule() { return rule; }

    /** App start or a wake: a light this option left dimmed comes back. */
    public void restore() {
        if (journal.owed()) relight("restore");
    }

    /** The process crashes: the light back first, then the previous handler. */
    public Thread.UncaughtExceptionHandler onCrash(Thread.UncaughtExceptionHandler next) {
        return (th, e) -> {
            try {
                if (journal.owed()) light.restore();
                journal.owe(false);
            } catch (Throwable ignored) {
                // the crash handler must reach the next one
            }
            if (next != null) next.uncaughtException(th, e);
        };
    }

    public synchronized void start() {
        if (thread != null) return;
        int mine = ++session;
        relightOnExit = true;
        paused = true;
        rule.reset();
        thread = new Thread(() -> loop(mine), "lumen-dynamic-light");
        thread.start();
        if (watchdog == null) {
            watchdog = new Thread(this::watch, "lumen-dynamic-light-watch");
            watchdog.setDaemon(true);
            watchdog.start();
        }
    }

    /** Ends the session; {@code relight}: the user's light back now (false at a sleep: the wake gives it back). */
    public synchronized void stop(boolean relight) {
        if (thread == null) {
            if (relight) restore();
            return;
        }
        relightOnExit = relight;
        session++;
        thread.interrupt();
        thread = null;
        if (relight) restore();
    }

    public synchronized boolean running() { return thread != null; }

    /**
     * True while the rule acts: its session runs, and at the last frame the light might be dimmed. What the session
     * holds for the rule beside the light (Dynamic laser: the vendor's dynamic black off) is held only while active, so
     * a pause (HDR, 3D, game, Full frame to black, the vendor's dynamic black turned on) gives it back too, and a start in one never takes it.
     */
    public synchronized boolean active() { return thread != null && !paused; }

    private void loop(int mine) {
        log.log("dynamic light: start, preset " + rule.preset().name + ", floor " + t.floor + ", " + t.width + "x"
                + t.height);
        try {
            while (session == mine) {
                long t0 = clock.now();
                long wait = step();
                long left = wait - (clock.now() - t0);
                if (left > 0) clock.sleep(left);
            }
        } catch (InterruptedException e) {
            // stop()
        } finally {
            end(relightOnExit);
            log.log("dynamic light: stop");
        }
    }

    /** One capture and its write: the loop's body. Returns the ms to the next capture. */
    long step() {
        if (paused && light.paused()) return waits();             // that needs no frame
        if (!opened) {
            boolean ok;
            try {
                ok = frames.open();
            } catch (Exception e) {
                log.log("dynamic light: no frame source: " + e);
                ok = false;
            }
            if (!ok) {
                if (journal.owed()) relight("no frames");
                return t.retryMs;
            }
            opened = true;
            fails = 0;
        }
        FrameStats s;
        try {
            s = frames.next();
        } catch (Exception e) {
            log.log("dynamic light: capture: " + e);
            s = null;
        }
        long now = clock.now();
        if (s == null) {
            if (++fails < t.errors) return t.frameMs;
            log.log("dynamic light: " + fails + " failed captures, the light back, again in " + t.retryMs + " ms");
            end(true);
            return t.retryMs;
        }
        fails = 0;
        frameAt = now;
        if (light.paused()) return waits();
        paused = false;
        int u = userLight(now);
        if (u < 0) return t.frameMs;
        int rel = rule.frame(s, now);
        write(Math.min(u, Math.max(t.floor, (int) ((long) u * rel / DynamicLight.FULL))), u, now);
        return t.frameMs;
    }

    /** The light is the user's, and nobody captures a frame for a rule that does not act. */
    private long waits() {
        rests();
        if (clock.now() >= againAt && journal.owed()) relight("pause");
        return PAUSE_MS;
    }

    /** The rule has nothing to go by until the next frame that may be dimmed. */
    private void rests() {
        if (opened) {
            frames.close();
            opened = false;
        }
        paused = true;
        rule.reset();
    }

    private int userLight(long now) {
        if (user >= 0 && now - userAt < USER_MS) return user;
        try {
            int u = light.user();
            if (u >= 0) {
                if (u != user) written = -1;                  // he changed his light: write the next level anew
                user = Math.min(DynamicLight.FULL, u);
                userAt = now;
            }
        } catch (Exception e) {
            log.log("dynamic light: user light: " + e);
        }
        return user;
    }

    private void write(int want, int u, long now) {
        boolean endpoint = (want == u || want == t.floor) && want != written;
        boolean again = written < u && now - writtenAt >= HOLD_MS;
        if (written >= 0 && Math.abs(want - written) < t.minStep && !endpoint && !again) return;
        if (writtenAt >= 0 && now - writtenAt < t.writeMs) return;
        synchronized (lightLock) {
            try {
                if (want < u) journal.owe(true);
                light.set(want);
                written = want;
                writtenAt = now;
                if (want >= u) journal.owe(false);
            } catch (Exception e) {
                log.log("dynamic light: set " + want + ": " + e);
                relight("set failed");
            }
        }
    }

    private void end(boolean relight) {
        rests();
        written = -1;
        user = -1;
        frameAt = -1;
        if (relight && journal.owed()) relight("end");
    }

    /** False: the light has not heard it, and it stays owed. */
    private boolean relight(String why) {
        synchronized (lightLock) {
            try {
                light.restore();
                journal.owe(false);
                written = -1;
                log.log("dynamic light: the user's light back (" + why + ")");
                return true;
            } catch (Exception e) {
                againAt = clock.now() + BlackFrameRun.AGAIN_MS;
                log.log("dynamic light: light back (" + why + "): " + e);
                return false;
            }
        }
    }

    /** The watchdog: dimmed and no frame for staleMs (a hung capture): the light back at once. */
    private void watch() {
        try {
            while (true) {
                clock.sleep(Math.max(100, t.staleMs / 3));
                watchOnce(clock.now());
            }
        } catch (InterruptedException e) {
            // never interrupted: a daemon
        }
    }

    /** One watchdog check at {@code now}: true when it gave the light back. */
    boolean watchOnce(long now) {
        long at = frameAt;
        if (!journal.owed() || at < 0 || now - at < t.staleMs || !relight("no frame for " + (now - at) + " ms")) return false;
        frameAt = -1;
        return true;
    }
}
