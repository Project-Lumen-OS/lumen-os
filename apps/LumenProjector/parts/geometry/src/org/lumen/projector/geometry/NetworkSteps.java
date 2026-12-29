// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;

import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Family;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * The one gate of what the network API moves without a screen, a motor or a corner of the picture, on every projector. Nothing moves
 * while the eye protection covers the picture, while a screen of this app has the remote, the picture or the motors, while an auto keystone
 * runs, or while a motor whose stop got lost may still run.
 *
 * <p>The eye protection can come up in the middle of a move. So a move asks its {@code may} on whatever thread it works, right before each
 * thing that goes out: every step of a motor, and the corners. After the first no it stays no, the move only closes what it opened, and the
 * answer is {@link LensPositions#EYE_PROTECTION}, also when some of its steps are done.
 */
public final class NetworkSteps {
    private NetworkSteps() {}

    /** Main thread, cheap: why nothing may move now ({@link org.lumen.menu.ProjectorFeatures.LensSteps#lensBusy}), or null. */
    public static String busy(Context app) {
        if (Family.eyeCovered(app)) return LensPositions.EYE_PROTECTION;
        return GeometryOwner.taken() ? LensPositions.SCREEN_OPEN : null;
    }

    /** Whether the eye protection covers the picture now. Any thread. */
    public static BooleanSupplier eyes(Context app) { return () -> Family.eyeCovered(app); }

    /** {@code move} on the caller's thread, which has the motors and the picture until it returns. Refused when somebody else has them. */
    public static Result run(Context app, Function<BooleanSupplier, Result> move) { return run(eyes(app), move); }

    static Result run(BooleanSupplier covered, Function<BooleanSupplier, Result> move) {
        Object run = new Object();
        if (!GeometryOwner.take(GeometryOwner.Tool.STEPS, run)) return Result.refused(LensPositions.SCREEN_OPEN, null);
        try {
            return watched(covered, move);
        } finally {
            GeometryOwner.closed(run);
        }
    }

    /** {@code move} with its {@code may}, for one that takes the motors itself. */
    static Result watched(BooleanSupplier covered, Function<BooleanSupplier, Result> move) {
        AtomicBoolean stopped = new AtomicBoolean();
        BooleanSupplier may = () -> {
            if (!stopped.get() && covered.getAsBoolean()) stopped.set(true);
            return !stopped.get();
        };
        Result r = may.getAsBoolean() ? move.apply(may) : null;
        return stopped.get() ? Result.refused(LensPositions.EYE_PROTECTION, null) : r;
    }
}
