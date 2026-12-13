// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The session of the option "Full frame to black (beta)" ({@link BlackFrame}): captures one frame after the other from
 * the family's frame source, gives each to the rule and switches the light the way the rule says. Started while the
 * option is on and Android is awake, stopped when the option goes off or Android sleeps.
 *
 * <p>Safety, the light always comes back: the light goes off only from a frame of a session that already saw a
 * picture; a failed capture never switches it off, {@link BlackFrame.Tuning#errors} failures in a row give it back and
 * end the session (secure video, no video path, an error), the next one starts {@link BlackFrame.Tuning#retryMs}
 * later. A watchdog of its own ({@link #watch}) gives the light back at once when no frame came for
 * {@link BlackFrame.Tuning#staleMs} while it is off (a capture that hangs). The option going off gives it back on the
 * caller's thread at once ({@link #stop}), not after the capture loop ends; a source change too ({@link #release}).
 * Every light switch and the rule's step happen under one lock, so nothing switches the light off after a stop or a
 * release. What this option left off is marked ({@link Owed}) before the light goes off, so an app that died
 * meanwhile ({@link #onCrash}, the next start's {@link #restore}) or a wake from sleep gives it back; the first start of
 * a boot with the option on lights it once ({@link #restore(boolean)}). The user's own Turn off screen wins: while it
 * holds the light off nothing here switches it. Plain Java: {@link #step} is the loop's body and {@link #watch} the
 * watchdog's, host tests drive both directly.
 */
public final class BlackFrameRun {
    /** The family's frame source. */
    public interface Frames {
        /** Opens a capture session; false = no frame source now (the run tries again {@code retryMs} later). */
        boolean open() throws Exception;

        /**
         * The lit pixels of the frame on screen now under the tuning's level ({@link VssWire#lit}: the count may stop
         * past the allowance, {@link BlackFrame#PICTURE} at a picture pixel), negative when the capture failed.
         */
        int next() throws Exception;

        void close();
    }

    /** The family's light: the stock calls of its light off and on. */
    public interface Light {
        void off() throws Exception;

        void on() throws Exception;

        /** The user's Turn off screen holds the light off now: this option leaves the light alone. */
        boolean userOff();
    }

    /** Whether this option left the light off, kept over an app restart within one boot. */
    public interface Owed {
        boolean owed();

        void owe(boolean off);
    }

    public interface Clock {
        long now();

        void sleep(long ms) throws InterruptedException;
    }

    public interface Log { void log(String line); }

    /** Every this many ms of a session one line with its frame rate and counts (the real rate per model). */
    static final long STATS_MS = 30_000;
    /** The longest wait for the light lock; past it the light comes back without the lock (a hung vendor call). */
    static final long LOCK_MS = 2_000;

    private final BlackFrame rule;
    private final BlackFrame.Tuning t;
    private final Frames frames;
    private final Light light;
    private final Owed owed;
    private final Clock clock;
    private final Log log;
    private final ReentrantLock lightLock = new ReentrantLock();
    private boolean opened;
    private int fails;
    private long statsAt = -1, captured, black, offs;
    /** When the last frame came (or the session opened): the watchdog's clock. */
    private volatile long lastFrameAt;
    private Thread thread, watcher, ending;
    /** The session that may run: each start and stop moves it on, so a late old loop never switches anything. */
    private volatile int session;
    private volatile boolean relightOnExit = true;

    public BlackFrameRun(BlackFrame rule, Frames frames, Light light, Owed owed, Clock clock, Log log) {
        this.rule = rule;
        this.t = rule.tuning();
        this.frames = frames;
        this.light = light;
        this.owed = owed;
        this.clock = clock;
        this.log = log;
    }

    /** App start or a wake: a light this option left off in this boot comes back (not while the user's own is off). */
    public void restore() { restore(false); }

    /**
     * {@link #restore()}; {@code boot}: the first start of this boot with the option on, where no mark survived the
     * reboot: the light on once all the same (a light switched off before a power cut or a crash of the system).
     */
    public void restore(boolean boot) {
        if (owed.owed()) relight("restore");
        else if (boot) relight("boot");
    }

    /**
     * The light back now when this option has it off, from any thread (the option off, a source change, the app
     * dying): the rule needs a picture again before it may switch anything off.
     */
    public void release(String why) {
        boolean locked = lock();
        try {
            boolean wasOff = rule.stop() == BlackFrame.Act.ON;
            if (wasOff || owed.owed()) relight(why);
        } finally {
            if (locked) lightLock.unlock();
        }
    }

    /**
     * The app's crash handler: a light this option has off comes back first (the lock waits at most {@link #LOCK_MS}),
     * then {@code next} (the system's handler, which ends the process).
     */
    public Thread.UncaughtExceptionHandler onCrash(Thread.UncaughtExceptionHandler next) {
        return (th, e) -> {
            try {
                release("app crash");
            } catch (Throwable ignored) {
                // the process ends anyway: the next start's restore tries again
            }
            if (next != null) next.uncaughtException(th, e);
        };
    }

    /** Starts the session and its watchdog on threads of their own (nothing when it runs). */
    public synchronized void start() {
        if (thread != null) return;
        Thread old = ending;
        if (old != null) {
            try {
                old.join(3000);                       // the last session gives its light back and closes first
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ending = null;
        }
        int mine = ++session;
        relightOnExit = true;
        lastFrameAt = clock.now();
        thread = new Thread(() -> loop(mine), "lumen-black-frame");
        watcher = new Thread(() -> watchLoop(mine), "lumen-black-frame-watch");
        thread.start();
        watcher.start();
    }

    /**
     * Ends the session. {@code relight}: the light back now, on this thread, when this option has it off (the option
     * goes off); false at a sleep, where the standby owns the light and the wake gives it back ({@link #restore}).
     */
    public void stop(boolean relight) {
        synchronized (this) {
            session++;
            if (thread != null) {
                relightOnExit = relight;
                thread.interrupt();
                if (watcher != null) watcher.interrupt();
                ending = thread;
                thread = null;
                watcher = null;
            }
        }
        if (relight) release("option off");
    }

    public synchronized boolean running() { return thread != null; }

    /** The session now (host tests: a step of an older one must switch nothing). */
    int session() { return session; }

    private void loop(int mine) {
        log.log("black frame: start, level " + t.level.name + " (black " + t.level.black + ", noise " + t.allowance()
                + " px up to " + t.level.noiseMax + "), frames " + t.frames + ", " + t.width + "x" + t.height + " at point "
                + t.point + ", watchdog " + t.staleMs + " ms");
        try {
            while (session == mine) {
                long t0 = clock.now();
                long wait = step(mine);
                long left = wait - (clock.now() - t0);
                if (left > 0) clock.sleep(left);
            }
        } catch (InterruptedException e) {
            // stop(): a Clock whose sleep throws
        } finally {
            end(relightOnExit);
            log.log("black frame: stop");
        }
    }

    private void watchLoop(int mine) {
        try {
            while (session == mine) clock.sleep(watch());
        } catch (InterruptedException e) {
            // stop()
        }
    }

    /**
     * The watchdog's body: no frame for {@link BlackFrame.Tuning#staleMs} while this option has the light off (a
     * capture that hangs, failures that come slowly): the light back at once, the rule waits for a picture again.
     * Returns the ms until the next look.
     */
    long watch() {
        long since = clock.now() - lastFrameAt;
        if (since <= t.staleMs) return t.staleMs - since + 1;
        if (rule.off() || owed.owed()) {
            log.log("black frame: no frame for " + since + " ms, the light back");
            release("watchdog");
        }
        return t.staleMs;
    }

    /** One capture of the session now and its act (host tests). */
    long step() { return step(session); }

    /** One capture and its act: the loop's body. Returns the ms from this capture's start to the next one. */
    long step(int mine) {
        if (!opened) {
            boolean ok;
            try {
                ok = frames.open();
            } catch (Exception e) {
                log.log("black frame: no frame source: " + e);
                ok = false;
            }
            if (!ok) return t.retryMs;
            opened = true;
            fails = 0;
            statsAt = clock.now();
            lastFrameAt = statsAt;
        }
        int lit;
        try {
            lit = frames.next();
        } catch (Exception e) {
            log.log("black frame: capture: " + e);
            lit = -1;
        }
        if (lit < 0) {
            if (++fails < t.errors) return t.frameMs;
            log.log("black frame: " + fails + " failed captures, the light back, again in " + t.retryMs + " ms");
            end(true);
            return t.retryMs;
        }
        fails = 0;
        lastFrameAt = clock.now();
        captured++;
        if (rule.black(lit)) black++;
        boolean locked = lock();
        try {
            if (session != mine) {
                rule.stop();                      // stopped or released meanwhile: never off after that
            } else if (light.userOff()) {
                rule.stop();                      // the user's own light off: not ours to give back
                owed.owe(false);
            } else {
                act(rule.frame(lit));
            }
        } finally {
            if (locked) lightLock.unlock();
        }
        stats();
        return t.frameMs;
    }

    private void stats() {
        long now = clock.now();
        if (now - statsAt < STATS_MS) return;
        log.log("black frame: " + captured + " frames in " + (now - statsAt) + " ms, black " + black + ", light off " + offs);
        statsAt = now;
        captured = black = offs = 0;
    }

    /** Under the light lock. */
    private void act(BlackFrame.Act a) {
        if (a == BlackFrame.Act.OFF) {
            owed.owe(true);
            try {
                light.off();
                offs++;
            } catch (Exception e) {
                log.log("black frame: light off: " + e);
                rule.stop();
                relight("light off failed");
            }
        } else if (a == BlackFrame.Act.ON) {
            relight("picture");
        }
    }

    private void relight(String why) {
        boolean locked = lock();
        try {
            if (light.userOff()) {
                owed.owe(false);
                return;
            }
            try {
                light.on();
                owed.owe(false);
                if (!"picture".equals(why)) log.log("black frame: light on (" + why + ")");
            } catch (Exception e) {
                log.log("black frame: light on (" + why + "): " + e);
            }
        } finally {
            if (locked) lightLock.unlock();
        }
    }

    /**
     * The light lock, at most {@link #LOCK_MS}; false = not taken (the light still comes back, without it). A stop
     * interrupts the session's thread: that interrupt is no reason to go without the lock, so it is put aside for the
     * wait and set again after it (else every stop logged the lock as held and switched without it).
     */
    private boolean lock() {
        boolean interrupted = false;
        try {
            long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LOCK_MS);
            while (true) {
                try {
                    if (lightLock.tryLock(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS)) return true;
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;                     // the flag is cleared now: wait again for the rest
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
        log.log("black frame: the light lock is held past " + LOCK_MS + " ms, going on without it");
        return false;
    }

    /** The session ends: the light back ({@code relight}) or left marked for the wake, the frame source closed. */
    private void end(boolean relight) {
        if (relight) release("session end");
        else rule.stop();
        if (opened) {
            try {
                frames.close();
            } catch (RuntimeException e) {
                log.log("black frame: close: " + e);
            }
        }
        opened = false;
        fails = 0;
    }
}
