// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;

import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Family;

import java.util.function.Supplier;

/**
 * The one gate of what the network API moves without a screen, a motor or a corner of the picture, on every projector. Nothing moves
 * while the eye protection covers the picture, while a screen of this app has the remote, the picture or the motors, while an auto keystone
 * runs, or while a motor whose stop got lost may still run.
 */
public final class NetworkSteps {
    private NetworkSteps() {}

    /** Main thread, cheap: why nothing may move now ({@link org.lumen.menu.ProjectorFeatures.LensSteps#lensBusy}), or null. */
    public static String busy(Context app) {
        if (Family.eyeCovered(app)) return LensPositions.EYE_PROTECTION;
        return GeometryOwner.taken() ? LensPositions.SCREEN_OPEN : null;
    }

    /** {@code move} on the caller's thread, which has the motors and the picture until it returns. Refused when somebody else has them. */
    public static Result run(Supplier<Result> move) {
        Object run = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.STEPS, run)) return Result.refused(LensPositions.SCREEN_OPEN, null);
        try {
            return move.get();
        } finally {
            GeometryOwner.closed(run);
        }
    }
}
