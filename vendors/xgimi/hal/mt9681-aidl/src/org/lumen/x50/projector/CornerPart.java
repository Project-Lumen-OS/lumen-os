// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.panel.CornerPanel;

import java.util.EnumSet;
import java.util.Set;

/** The four corners. */
final class CornerPart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.KEYSTONE_MANUAL); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        if (!EyeCover.allows(app, "four corners")) return false;
        Gmpf g = new Gmpf();
        return CornerPanel.open(app, MenuHost.host(app), new Mt9681Card<CornersIo>(new Mt9681Corners(g, g)), R.string.lumen_fine_corner_adjustment, back);
    }
}
