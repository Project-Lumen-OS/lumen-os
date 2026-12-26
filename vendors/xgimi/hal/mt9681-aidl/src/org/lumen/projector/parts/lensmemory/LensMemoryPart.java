// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.Mt9681Parts;
import org.lumen.projector.hal.PictureGmpf;

import java.util.EnumSet;
import java.util.Set;

/** The stored lens positions: their page and the recall of the network API, over one store of Lumen's own copies. */
public final class LensMemoryPart implements Mt9681Part {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM_MEMORY); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        LensMemoryActivity.sBack = back;
        return Mt9681Parts.show(app, new Intent(app, LensMemoryActivity.class));
    }

    @Override public ProjectorFeatures.LensPositions lens(Context app) {
        return new LensRecall(LensMemory.withCopies(new LensMemoryGmpf(), new PictureGmpf(), LensMemoryActivity.store(app)));
    }
}
