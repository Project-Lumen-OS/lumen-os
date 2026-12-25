// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.hal.ManualFocus;
import org.lumen.projector.hal.Play6Gmpf;

/**
 * The one focus motor of the Play 6 ({@link MotorController} on the thread "p6-motor", IGmpf 300 with 17 / 1 / 0 / 2),
 * behind the start gate of the Hal facade. It is made at the first manual focus; without one there is no such thread.
 */
final class Play6Motor {
    private static MotorController sMotor;

    private Play6Motor() {}

    static synchronized MotorController get(Context ctx) {
        if (sMotor == null) {
            final Play6Gmpf g = Hal.client();
            sMotor = new MotorController(ctx.getApplicationContext(), Hal.motorWorker(), HeldMotor.Written.AFTER_THE_START, false,
                    new MotorController.Vendor() {
                        @Override public boolean ready() { return Hal.isReady() && g.isConnected(); }

                        @Override public boolean keystoneRuns() { return Hal.isKeystoneRunning(); }

                        @Override public void send(ManualFocus value) throws Exception { g.manualFocus(value); }
                    });
        }
        return sMotor;
    }

    /** Null while no manual focus needed one. */
    static synchronized MotorController peek() { return sMotor; }

    static boolean isMoving() {
        MotorController m = peek();
        return m != null && m.isMoving();
    }

    /** Key UP elsewhere, screen off, a motor limit event. */
    static void stop() {
        MotorController m = peek();
        if (m != null) m.stop();
    }

    /** p6-hal, after every IGmpf (re)connect: a move that a dead process or connection left running is stopped now. */
    static void onConnected(Context app) {
        MotorController.takeOver(app, Play6Modules.prefs(app));
        if (peek() != null || MotorController.stopOwed(app)) get(app).stop();
    }

    /** p6-hal: IGmpf died. */
    static void onHalDied() {
        MotorController m = peek();
        if (m != null) m.onHalDied();
    }
}
