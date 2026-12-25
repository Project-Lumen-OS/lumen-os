// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.Mt9681Parts;

import java.util.EnumSet;
import java.util.Set;

/** The colour uniformity adjustment. */
public final class UniformityPart implements Mt9681Part {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.KEYSTONE_COLOR_UNIFORMITY); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        ColorUniformityActivity.sBack = back;
        return Mt9681Parts.show(app, new Intent(app, ColorUniformityActivity.class));
    }
}
