// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * A motor that runs from its start call until its stop call, while a key is held: the vendor has no timeout of its own.
 * So every way out is a stop. A key repeat sends nothing and only feeds the watchdog; without a repeat and without the
 * key up the watchdog stops; a start that got lost still gets its stop. That the motor may run is also on disk ({@link Mark}),
 * so the next process stops what a dead one left running. A stop goes out only while the motor may run, because the same
 * call would end an autofocus of the vendor.
 *
 * <p>A stop that got lost is sent again as long as the motor can still move: every 0.2 s for ten seconds, then every 2 s until two
 * minutes are over. Each of these motors has an end where it stands by itself, and reaches it long before (the focus needs
 * some 5 s for its whole way). Later nothing is asked for any more, but the stop stays owed, and whatever comes next sends it
 * again, with new tries: the next press, the end of a screen, the screen that goes off, a vendor that starts again, the next
 * process.
 *
 * Plain Java, one thread: the owner's ({@link MotorThread}). After every call the owner waits {@link #timer} ms and then
 * calls {@link #timeUp}, unless another call comes first. Any thread may ask {@link #moving} and {@link #stopLost}.
 */
public final class HeldMotor {
    /** No key repeat and no key up for this long: stop (the first repeat of a held key comes after 400 to 500 ms). */
    public static final long WATCHDOG_MS = 700;
    /** A lost stop goes out again after this long, {@link #QUICK_RETRIES} times in a row, then {@link #SLOW_RETRIES} times at the slow pace. */
    public static final long RETRY_MS = 200, SLOW_RETRY_MS = 2_000;
    public static final int QUICK_RETRIES = 50, SLOW_RETRIES = 55;

    /** The two calls to the vendor. */
    public interface Drive {
        void start(int way) throws Exception;

        void stop() throws Exception;
    }

    /** Where it is written down that the motor may run: its stop is owed ({@link OwedCalls#mark}). */
    public interface Mark {
        boolean owed();

        /** On disk when it returns true. */
        boolean owe();

        void paid();
    }

    /** When the mark is written. The disk write takes some ms, and after the start it does not hold back the first step. */
    public enum Written { BEFORE_THE_START, AFTER_THE_START }

    /** The mark did not reach the disk, so no later process would know of the motor: it does not run. */
    public static final class NotWritten extends Exception {
        NotWritten() { super("the mark of the running motor is not on disk"); }
    }

    private static final int NONE = -1;

    private final Drive drive;
    private final Mark mark;
    private final Written written;
    private volatile int way = NONE;
    private volatile int lost;
    private long timer = NONE;

    public HeldMotor(Drive drive, Mark mark, Written written) {
        this.drive = drive;
        this.mark = mark;
        this.written = written;
    }

    /** A key is held, or its stop did not go through yet. */
    public boolean moving() { return way != NONE; }

    /** The way it runs, -1 = it does not. */
    public int way() { return way; }

    /** The motor may run: {@link #moving}, or a process or a connection that is gone never sent the stop. */
    public boolean running() { return moving() || mark.owed(); }

    /** How many stops in a row the vendor did not take. */
    public int stopLost() { return lost; }

    /** In how many ms {@link #timeUp} is due, -1 = not at all. */
    public long timer() { return timer; }

    /**
     * A key down. The way it already runs sends nothing, another way goes out at once: an owner whose vendor wants a stop
     * between two ways sends it first.
     */
    public void press(int way) throws Exception {
        if (way < 0) throw new IllegalArgumentException("way " + way);
        timer = WATCHDOG_MS;
        lost = 0;
        if (this.way == way) return;
        boolean owed = running();
        if (written == Written.BEFORE_THE_START && !mark.owe()) {
            if (!owed) forget();                                 // a stop that is owed from before stays owed
            throw new NotWritten();
        }
        this.way = way;                                      // before the call: one that fails half way gets its stop
        boolean onDisk = true;
        try {
            drive.start(way);
        } finally {
            if (written == Written.AFTER_THE_START) onDisk = mark.owe();
        }
        if (!onDisk) {
            stop();
            throw new NotWritten();
        }
    }

    /** A repeat of the held key. False: the timer goes on as it is (nothing runs, or a lost stop is due again). */
    public boolean feed() {
        if (!moving() || lost > 0) return false;
        timer = WATCHDOG_MS;
        return true;
    }

    /** The key up, the end of the screen, a new connection. False = nothing was running, nothing sent. */
    public boolean stop() throws Exception {
        lost = 0;
        return send();
    }

    /** The time of {@link #timer} is over: the watchdog, or a lost stop once more. As {@link #stop} it says what it did. */
    public boolean timeUp() throws Exception { return send(); }

    /** For a new reason to stop: a lost stop has all its tries again. */
    void again() { lost = 0; }

    /** Nothing can be sent, or nothing more: the vendor is gone, or the motor stands at the end of its way. The mark stays, and the next stop is sent. */
    public void gone() {
        way = NONE;
        lost = 0;
        timer = NONE;
    }

    private boolean send() throws Exception {
        timer = NONE;
        if (!running()) return false;
        timer = lost < QUICK_RETRIES ? RETRY_MS : SLOW_RETRY_MS;     // until the call below went through
        try {
            drive.stop();
        } catch (Exception e) {
            if (++lost > QUICK_RETRIES + SLOW_RETRIES) gone();
            throw e;
        }
        forget();
        return true;
    }

    private void forget() {
        gone();
        mark.paid();
    }
}
