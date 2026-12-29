// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.host.KeyActions;

import java.util.Collections;
import java.util.Set;

/**
 * The lens steps of the Z9X, Z9X HB and RS 20 families and the Play 6 (ProjectorFeatures.LensSteps): the focus
 * motor steps exactly as the remote's focus step keys move it (KeyActions.focusStep: the motor's owner with its persisted
 * moving flag, its 700 ms watchdog, its refusals while an auto keystone runs; motorStop: the stop), held for
 * the stock settings' focus step (LensPulse.FOCUS_MS). The steps of a zoom lens are its adapter's (GmpfZoom). Shared by
 * GmpfFeatures and Play6Features.
 */
public final class MotorSteps {
    private MotorSteps() {}

    /** The motors these families step: the focus. */
    public static final Set<String> MOTORS = Collections.singleton(ProjectorFeatures.LensSteps.FOCUS);

    /** The stock direction of a focus step (stock LEFT 1 = nearer, RIGHT 0 = farther), -1 for any other word. */
    static int focusDir(String dir) {
        return ProjectorFeatures.LensSteps.NEAR.equals(dir) ? 1 : ProjectorFeatures.LensSteps.FAR.equals(dir) ? 0 : -1;
    }

    /** {@code steps} focus steps on the caller's thread (never the main thread): DONE once the last stop went out. */
    public static ProjectorFeatures.Result step(Context ctx, String motor, String dir, int steps) {
        int d = focusDir(dir);
        if (!ProjectorFeatures.LensSteps.FOCUS.equals(motor) || d < 0) return ProjectorFeatures.Result.failed(null);
        final Context app = ctx.getApplicationContext();
        KeyActions keys = Family.keys();
        if (keys.focusStepRefused(app, false)) return ProjectorFeatures.Result.notReady();   // no notice off the main thread
        return NetworkSteps.run(app, may -> {
            try {
                int n = LensPulse.run(new LensPulse.Motor() {
                    @Override public boolean start() {
                        if (!may.getAsBoolean()) return false;
                        keys.focusStep(app, d, true);
                        return true;
                    }

                    @Override public void stop() { keys.motorStop(app); }
                }, steps, LensPulse.FOCUS_MS, LensPulse.THREAD);
                return n == steps ? ProjectorFeatures.Result.done(null) : ProjectorFeatures.Result.failed(null);
            } catch (Exception e) {
                return ProjectorFeatures.Result.failed(null);
            }
        });
    }
}
