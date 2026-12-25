// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.OwedCalls;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The zoom and the lens shift. */
final class ZoomPart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        return ModelParts.show(app, new Intent(app, LensActivity.class).putExtra(LensActivity.EXTRA_FROM_MENU, back != null));
    }

    @Override public List<OwedCalls.Close> owed() { return LensOpen.owed(new ZoomGmpf()); }

    /** On LensActivity's thread, with the motors of its page (DirectLens). */
    @Override public ProjectorFeatures.Result lensStep(String motor, String dir, int steps) { return LensActivity.direct(motor, dir, steps); }
}
