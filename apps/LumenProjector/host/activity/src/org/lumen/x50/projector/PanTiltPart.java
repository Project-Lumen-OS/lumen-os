// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.OwedCalls;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The screen displacement with the pan-tilt head. */
final class PanTiltPart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM_MOVE); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        MoveActivity.sBack = back;
        return ModelParts.show(app, new Intent(app, MoveActivity.class));
    }

    @Override public List<OwedCalls.Close> owed() { return PanTiltMove.owed(new PanTiltGmpf()); }
}
