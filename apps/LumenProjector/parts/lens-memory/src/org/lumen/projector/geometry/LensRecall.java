// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.ProjectorFeatures.LensList;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** The stored lens positions for the menu's callers without a screen (the network API): what the list page reads and does. */
public final class LensRecall implements LensPositions {
    private final LensMemory lens;
    private final BooleanSupplier covered;

    /** {@code covered}: {@link NetworkSteps#eyes}. */
    public LensRecall(LensMemory lens, BooleanSupplier covered) {
        this.lens = lens;
        this.covered = covered;
    }

    /** The two reads of the list page when it opens; null when unread. */
    @Override public LensList lensList() {
        try {
            List<Integer> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (LensMemory.Entry e : lens.list()) {
                ids.add(e.id);
                names.add(e.name);
            }
            return new LensList(ids, names, lens.current(), LensMemory.moving());
        } catch (Exception e) {
            return null;
        }
    }

    /** Who else holds the motors is known to the adapter alone. */
    @Override public String lensBusy() { return null; }

    /**
     * OK on that position's row of the list page ({@link LensMemory#recall}): the vendor's own, or Lumen's restore where the
     * position's option "restore without autofocus" is on; one move at a time. Done also when the vendor's recall had to
     * bring the lens there with its autofocus.
     */
    @Override public Result lensRecall(int id) { return NetworkSteps.watched(covered, may -> recall(id, may)); }

    private Result recall(int id, BooleanSupplier may) {
        try {
            switch (lens.recall(id, may)) {
                case DONE:
                case WITH_AUTOFOCUS: return Result.done(null);
                case BUSY: return Result.refused(MOVING, null);
                default: return Result.failed(null);
            }
        } catch (Exception e) {
            return Result.failed(null);
        }
    }
}
