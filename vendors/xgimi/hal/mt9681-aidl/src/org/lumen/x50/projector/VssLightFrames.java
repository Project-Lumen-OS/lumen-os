// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.BlackFrame;
import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.DynamicLightRun;
import org.lumen.aipq.FrameStats;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * The frame source: the stats of the frame Full frame to black just captured while its session runs (one capture),
 * else a session of its own over the same class (never two at once: {@link VssFrames#open}).
 */
final class VssLightFrames implements DynamicLightRun.Frames {
    private final VssFrames own;
    private final BooleanSupplier blackFrameRuns;
    private final LongSupplier clock;
    private final DynamicLight.Tuning t;
    private boolean ownOpen;

    VssLightFrames(BlackFrame.Tuning capture, DynamicLight.Tuning t, BooleanSupplier blackFrameRuns, LongSupplier clock) {
        this(new VssFrames(capture), t, blackFrameRuns, clock);
    }

    VssLightFrames(VssFrames own, DynamicLight.Tuning t, BooleanSupplier blackFrameRuns, LongSupplier clock) {
        this.own = own;
        this.t = t;
        this.blackFrameRuns = blackFrameRuns;
        this.clock = clock;
    }

    /** The light calls of Dynamic laser over the family's one HAL client (the app layer never names it). */
    static DimHal dimHal() { return new Gmpf(); }

    @Override public boolean open() {
        VssFrames.wantStats(t.barLuma, t.subtitle);
        return true;
    }

    @Override public FrameStats next() throws Exception {
        long now = clock.getAsLong();
        if (blackFrameRuns.getAsBoolean()) {
            if (ownOpen) {
                own.close();
                ownOpen = false;
            }
            return VssFrames.lastStats(now, 3L * Math.max(t.frameMs, 100));
        }
        if (!ownOpen) ownOpen = own.open();
        if (!ownOpen) return null;
        if (own.next() < 0) return null;
        return VssFrames.lastStats(clock.getAsLong(), 3L * Math.max(t.frameMs, 100));
    }

    @Override public void close() {
        if (ownOpen) own.close();
        ownOpen = false;
        VssFrames.wantStats(-1, 0);
    }
}
