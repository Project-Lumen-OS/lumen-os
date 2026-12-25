// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.RotateIo;
import org.lumen.projector.panel.RotatePanel;

import java.util.EnumSet;
import java.util.Set;

/** The picture rotation. Nobody knows how long this vendor takes to read its angle, so the card reads it once after the keys and not around every one. */
final class RotationPart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.KEYSTONE_ROTATION); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        if (!EyeCover.allows(app, "rotation")) return false;
        return RotatePanel.open(app, MenuHost.host(app), new Mt9681Card<RotateIo>(new Mt9681RotateIo(new RotationGmpf())), true, back);
    }
}
