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
 * holds the light off nothing here switches it. With a fade in the tuning ({@link BlackFrame.Tuning#fadeOutMs}) the
 * light is dimmed in halving steps before it goes off and comes back at the first picture at once at that dimmed level,
 * then rises to the user's own light; a light that does not dim now (another module's dim, HDR, 3D, game mode, the
 * vendor's dynamic black) switches hard as before, and every way the light comes back also gives a held dim back.
 * Plain Java: {@link #step} is the loop's body and {@link #watch} the watchdog's, host tests drive both directly.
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

        /**
         * A fade may start now: the user's own light on the full scale (per mille), negative when not (no dim on this
         * light, the family keeps the light the user's: HDR, 3D, game mode, the vendor's dynamic black).
         */
        default int fadeFrom() throws Exception { return -1; }

        /** One fade step: the light at {@code permille} of the full scale; false = not taken (another holder, the pace). */
        default boolean dim(int permille) throws Exception { return false; }

        /** The user's own light back after {@link #dim}. */
        default void back() throws Exception { }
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
    /** A light that did not hear that it is wanted back (the vendor's service starts again) is asked again so much later, while the pictures go on. */
    static final long AGAIN_MS = 500;
    /** The longest wait for the light lock; past it the light comes back without the lock (a hung vendor call). A test sets its own. */
    long lockMs = 2_000;
    /** The longest wait of a start for the end of the session before it. */
    long endMs = 3_000;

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
    /**
     * The fade ({@link BlackFrame.Tuning#fadeOutMs}, under the light lock): the user's light it started from, the dim
     * held now (per mille of the full scale, -1 = none: the user's own light), the level the light came back at, the
     * direction (out: dims before the off; in: the rise after the on), its step and when the next one is due.
     */
    private int fadeUser = -1, fadeLow = -1, fadeStep;
    private volatile int level = -1;
    private boolean fadingOut, fadingIn;
    private long fadeAt, againAt;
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
            else giveBackDim();                        // a rise (or a fade short of the off): the user's light now
        } finally {
            if (locked) lightLock.unlock();
        }
    }

    /**
     * The app's crash handler: a light this option has off comes back first (the lock waits at most {@link #lockMs}),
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
                old.join(endMs);                      // the last session gives its light back and closes first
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
                watcher.interrupt();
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
        } else if (level >= 0) {
            release("watchdog");                       // a rise that stopped with its frames: the user's light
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
                giveBackDim();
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
            if (!fadeOut()) lightOff();
        } else if (a == BlackFrame.Act.ON) {
            relight("picture");
        } else if (!rule.off() && (owed.owed() || level >= 0 && !fadingOut && !fadingIn)) {
            if (clock.now() < againAt) return;
            if (owed.owed()) relight("again");
            else giveBackDim();
        } else {
            fadeTick();
        }
    }

    /** Under the light lock: the light off now (the rule's off, or the end of its fade). */
    private void lightOff() {
        fadingOut = false;
        owed.owe(true);
        try {
            light.off();
            offs++;
        } catch (Exception e) {
            log.log("black frame: light off: " + e);
            rule.stop();
            relight("light off failed");
        }
    }

    /**
     * Under the light lock, the rule says off: with a fade ({@link BlackFrame.Tuning#fadeOutMs}, a light that dims and
     * nothing that keeps it the user's) its first step now and true; the light goes off at the fade's end
     * ({@link #fadeTick}). False = off at once (no fade, or the light does not dim now: the hard switch of before).
     */
    private boolean fadeOut() {
        if (t.steps(t.fadeOutMs) == 0) return false;
        if (level < 0) {
            try {
                fadeUser = light.fadeFrom();
            } catch (Exception e) {
                log.log("black frame: fade: " + e);
                fadeUser = -1;
            }
            if (fadeUser <= 0) return false;
        }
        fadingIn = false;
        fadingOut = true;
        fadeStep = 0;
        fadeAt = clock.now();
        fadeTick();
        return true;
    }

    /**
     * Under the light lock, at every frame: the fade's next step when it is due. Out: each step halves the light, then
     * the off (a step the light does not take: the off at once). In: from the level the light came back at up to the
     * user's own light along an even ratio, the last step gives his light back (a step not taken: his light at once).
     */
    private void fadeTick() {
        if (!fadingOut && !fadingIn) return;
        if (clock.now() < fadeAt) return;
        if (fadingOut) {
            if (fadeStep < t.steps(t.fadeOutMs) && fadeStep((level >= 0 ? level : fadeUser) / 2)) return;
            lightOff();
            return;
        }
        int n = t.steps(t.fadeInMs);
        if (fadeStep + 1 < n && fadeStep(rise(fadeStep + 1, n))) return;
        giveBackDim();
    }

    /** Step {@code k} of {@code n} of the rise: from the level the light came back at to the user's, an even ratio. */
    private int rise(int k, int n) {
        return (int) Math.round(fadeLow * Math.pow((double) fadeUser / fadeLow, k / (double) n));
    }

    /** One fade step at {@code permille}: taken, the next one {@link BlackFrame.Tuning#fadeStepMs} later. */
    private boolean fadeStep(int permille) {
        boolean taken;
        try {
            taken = light.dim(permille);
        } catch (Exception e) {
            log.log("black frame: fade step: " + e);
            taken = false;
        }
        if (!taken) return false;
        level = permille;
        fadeStep++;
        fadeAt = clock.now() + t.fadeStepMs;
        return true;
    }

    /** Under the light lock: the fade ends, the user's own light back when a dim of it is held. */
    private void giveBackDim() {
        fadingOut = fadingIn = false;
        if (level < 0) return;
        try {
            light.back();
            level = -1;
        } catch (Exception e) {
            againAt = clock.now() + AGAIN_MS;              // the dim is still held: act asks again
            log.log("black frame: light back: " + e);
        }
    }

    private void relight(String why) {
        boolean locked = lock();
        boolean neverOff = fadingOut;                      // a fade short of the off: nothing to switch on
        fadingOut = false;
        try {
            if (light.userOff()) {
                owed.owe(false);
                return;
            }
            try {
                if (!neverOff) light.on();
                owed.owe(false);
                if (!"picture".equals(why)) log.log("black frame: light on (" + why + ")");
            } catch (Exception e) {
                againAt = clock.now() + AGAIN_MS;
                log.log("black frame: light on (" + why + "): " + e);
            }
            if ("picture".equals(why) && level > 0 && t.steps(t.fadeInMs) > 0) {
                fadingIn = true;                           // the rise: on at the faded level, then up (fadeTick)
                fadeLow = level;
                fadeStep = 0;
                fadeAt = clock.now() + t.fadeStepMs;
            }
        } finally {
            if (!fadingIn) giveBackDim();
            if (locked) lightLock.unlock();
        }
    }

    /**
     * The light lock, at most {@link #lockMs}; false = not taken (the light still comes back, without it). A stop
     * interrupts the session's thread: that interrupt is no reason to go without the lock, so it is put aside for the
     * wait and set again after it (else every stop logged the lock as held and switched without it).
     */
    private boolean lock() {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(lockMs);
        boolean asked = false, locked = false, interrupted = false;
        while (!asked) {
            try {
                locked = lightLock.tryLock(until - System.nanoTime(), TimeUnit.NANOSECONDS);
                asked = true;
            } catch (InterruptedException e) {
                interrupted = true;                         // the flag is cleared now: wait again for the rest
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (!locked) log.log("black frame: the light lock is held past " + lockMs + " ms, going on without it");
        return locked;
    }

    /** The session ends: the light back ({@code relight}) or left marked for the wake, the frame source closed. */
    private void end(boolean relight) {
        if (relight) release("session end");
        else rule.stop();
        fadingOut = fadingIn = false;                  // a sleep: Core parks a held dim, the wake gives it back
        level = -1;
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
