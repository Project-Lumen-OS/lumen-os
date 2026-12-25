// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.os.Handler;
import android.util.Log;

/**
 * The thread of a {@link HeldMotor}: its calls in key order and, after each, its timer as it stands now. A call that
 * throws goes to the log, a lost stop only now and then: it is sent until the vendor takes it.
 */
public final class MotorThread {
    public interface Job { void run() throws Exception; }

    private final Handler h;
    private final HeldMotor motor;
    private final String tag, name;
    private final Runnable late;

    /** {@code timeUp}: what the owner does when the motor's timer is over, {@link HeldMotor#timeUp} and what follows a stop. */
    public MotorThread(Handler h, HeldMotor motor, String tag, String name, Job timeUp) {
        this.h = h;
        this.motor = motor;
        this.tag = tag;
        this.name = name;
        this.late = () -> {
            if (motor.stopLost() == 0) Log.w(tag, name + ": no key repeat and no key up, stopping");
            run("stop", timeUp);
        };
        GeometryOwner.add(motor);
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
        }
        arm();
    }

    /** On the thread, after a call to the motor that did not go through {@link #run}: its timer as it stands now. */
    public void arm() {
        h.removeCallbacks(late);
        if (motor.timer() >= 0) h.postDelayed(late, motor.timer());
    }
}
