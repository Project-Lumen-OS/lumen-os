// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.os.Handler;
import android.util.Log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The thread of a {@link HeldMotor}: its calls in key order and, after each, its timer as it stands now. A call that
 * throws goes to the log, a lost stop only now and then: it is sent again and again. What is no key of its screen stops every motor of
 * the process with {@link #stopAll}.
 */
public final class MotorThread {
    public interface Job { void run() throws Exception; }

    private static final List<MotorThread> ALL = new CopyOnWriteArrayList<>();

    private final Handler h;
    private final HeldMotor motor;
    private final String tag, name;
    private final Job timeUp;
    private final Runnable late;

    /** {@code timeUp}: what the owner does when the motor's timer is over, {@link HeldMotor#timeUp} and what follows a stop. */
    public MotorThread(Handler h, HeldMotor motor, String tag, String name, Job timeUp) {
        this.h = h;
        this.motor = motor;
        this.tag = tag;
        this.name = name;
        this.timeUp = timeUp;
        this.late = () -> {
            if (motor.stopLost() == 0) Log.w(tag, name + ": no key repeat and no key up, stopping");
            run("stop", timeUp);
        };
        GeometryOwner.add(motor);
        ALL.add(this);
    }

    /**
     * Any thread: every motor that may still run gets its stop, on its own thread and after the calls that wait there. For the screen that goes
     * off, and for a vendor that has started again: what was lost with the old one, or given up since, goes out now.
     */
    public static void stopAll(String why) {
        for (MotorThread t : ALL) {
            t.post(why, () -> {
                t.motor.again();
                t.timeUp.run();
            });
        }
    }

    /** After the calls that wait. */
    public void post(String what, Job j) { h.post(() -> run(what, j)); }

    /** A repeat of the held key: sends nothing. */
    public void feed() {
        h.post(() -> { if (motor.feed()) arm(); });
    }

    /** On the thread, now. */
    public void run(String what, Job j) {
        try {
            j.run();
        } catch (Exception e) {
            int lost = motor.stopLost();
            if (lost <= 3 || lost % 25 == 0) Log.w(tag, name + " " + what + (lost == 0 ? "" : ", stop " + lost + " lost") + ": " + e);
            if (motor.timer() < 0 && motor.running()) Log.w(tag, name + ": no stop went through and the motor is at the end of its way by now, the stop stays owed");
        }
        arm();
    }

    /** On the thread, after a call to the motor that did not go through {@link #run}: its timer as it stands now. */
    public void arm() {
        h.removeCallbacks(late);
        if (motor.timer() >= 0) h.postDelayed(late, motor.timer());
    }
}
