// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.corners;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.CornerSteps;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.Mt9681Card;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.panel.CornerPanel;
import org.lumen.projector.panel.MenuHost;

import java.util.EnumSet;
import java.util.Set;

/** The four corners. */
public final class CornerPart implements Mt9681Part {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.KEYSTONE_MANUAL); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        if (!EyeCover.allows(app, "four corners")) return false;
        return CornerPanel.open(app, MenuHost.host(app), vendor(), R.string.lumen_fine_corner_adjustment, back);
    }

    @Override public ProjectorFeatures.CornerMoves corners(Context app) { return CornerSteps.of(app, CornerPart::vendor); }

    /** For one session. */
    private static CardVendor<CornersIo> vendor() { return new Mt9681Card<>(new Mt9681Corners(new GeometryGmpf())); }
}
