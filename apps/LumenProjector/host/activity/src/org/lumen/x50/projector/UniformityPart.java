// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;

import java.util.EnumSet;
import java.util.Set;

/** The colour uniformity adjustment. */
final class UniformityPart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.KEYSTONE_COLOR_UNIFORMITY); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        ColorUniformityActivity.sBack = back;
        return ModelParts.show(app, new Intent(app, ColorUniformityActivity.class));
    }
}
