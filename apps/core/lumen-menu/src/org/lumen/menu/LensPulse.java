// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The timing of a lens step for a motor that runs while a key is held (ProjectorFeatures.LensSteps, the design notes section
 * 33): start, hold, stop, a short pause, as many times as asked. One rule for every family, the family gives only its
 * own start and stop (the vendor calls its screen or its focus key sends).
 *
 * <p>{@link #FOCUS_MS}: the stock settings' focus step, newsettings FocusViewModel MANUAL_FOCUS_LEFT
 * and RIGHT: manualFocus(1 or 0), delay(400), manualFocus(2) (X50 newsettings 155-305, stock analysis
 * the design notes; the Z9X HB newsettings the same 400 ms, stock analysis). The lens shift
 * has no step of its own in stock (it moves while the arrow is held), so its step is a press as long as the focus
 * step ({@link #SHIFT_MS}). A stop always follows a start, also when the start failed half way or the wait was cut.
 */
public final class LensPulse {
    /** One focus step: the motor runs this long (the stock settings' delay between the move and its stop). */
    public static final long FOCUS_MS = 400;
    /** One lens shift step: a short press of an arrow on the lens shift page. */
    public static final long SHIFT_MS = 400;
    /** The pause between two steps, so the motor stood still before it starts again. */
    public static final long GAP_MS = 150;

    private LensPulse() {}

    /** The family's start and stop of one motor. */
    public interface Motor {
        void start() throws Exception;

        void stop() throws Exception;
    }

    /** Waits (Thread.sleep on a unit, recorded in a test). */
    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    public static final Sleeper THREAD = Thread::sleep;

    /**
     * {@code steps} pulses of {@code holdMs} each, {@link #GAP_MS} apart. A start that throws is followed by its stop
     * and ends the run; a stop that throws ends the run (the family's own stop retry takes over). An interrupt stops
     * the motor and ends the run with the interrupt kept. Returns the pulses that ran to their stop.
     */
    public static int run(Motor m, int steps, long holdMs, Sleeper s) throws Exception {
        int done = 0;
        for (int i = 0; i < steps; i++) {
            if (i > 0) {
                try {
                    s.sleep(GAP_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return done;
                }
            }
            Exception failed = null;
            boolean cut = false;
            try {
                m.start();
                s.sleep(holdMs);
            } catch (InterruptedException e) {
                cut = true;
            } catch (Exception e) {
                failed = e;
            }
            m.stop();
            if (cut) {
                Thread.currentThread().interrupt();
                return done;
            }
            if (failed != null) throw failed;
            done++;
        }
        return done;
    }
}
