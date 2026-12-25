// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * A motor that runs from its start call until its stop call, while a key is held: the vendor has no timeout of its own.
 * So every way out is a stop. A key repeat sends nothing and only feeds the watchdog; without a repeat and without the
 * key up the watchdog stops; a stop that got lost is sent again; a start that got lost still gets its stop. A stop goes
 * out only while the motor may run, because the same call would end an autofocus of the vendor.
 *
 * Plain Java, one thread: the owner's. After every call the owner waits {@link #timer} ms and then calls
 * {@link #timeUp}, unless another call comes first.
 */
public final class HeldMotor {
    /** No key repeat and no key up for this long: stop (the first repeat of a held key comes after 400 to 500 ms). */
    public static final long WATCHDOG_MS = 700;
    /** A lost stop goes out again after this long, {@link #RETRIES} times in a row. */
    public static final long RETRY_MS = 200;
    public static final int RETRIES = 10;

    /** The two calls to the vendor. */
    public interface Drive {
        void start(int way) throws Exception;

        void stop() throws Exception;
    }

    private static final int NONE = -1;

    private final Drive drive;
    private int way = NONE;
    private int lost;
    private long timer = NONE;

    public HeldMotor(Drive drive) { this.drive = drive; }

    /** The motor may run: a key is held, or its stop did not go through yet. */
    public boolean moving() { return way != NONE; }

    /** In how many ms {@link #timeUp} is due, -1 = not at all. */
    public long timer() { return timer; }

    /** A key down. The way it already runs sends nothing, the other way goes out at once. */
    public void press(int way) throws Exception {
        if (way < 0) throw new IllegalArgumentException("way " + way);
        timer = WATCHDOG_MS;
        if (this.way == way) return;
        this.way = way;                                      // before the call: one that fails half way gets its stop
        drive.start(way);
    }

    /** A repeat of the held key. False: the timer goes on as it is (nothing runs, or a lost stop is due again). */
    public boolean feed() {
        if (!moving() || timer == RETRY_MS) return false;
        timer = WATCHDOG_MS;
        return true;
    }

    /** The key up, the end of the screen. False = nothing was running, nothing sent. */
    public boolean stop() throws Exception {
        lost = 0;
        return send();
    }

    /** The time of {@link #timer} is over: the watchdog, or a lost stop once more. */
    public void timeUp() throws Exception {
        if (timer == WATCHDOG_MS) lost = 0;
        send();
    }

    private boolean send() throws Exception {
        timer = NONE;
        if (!moving()) return false;
        if (lost++ < RETRIES) timer = RETRY_MS;              // until the call below went through
        drive.stop();
        way = NONE;
        timer = NONE;
        return true;
    }
}
