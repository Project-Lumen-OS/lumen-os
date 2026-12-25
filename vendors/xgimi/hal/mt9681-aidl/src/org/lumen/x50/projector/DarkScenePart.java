// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;

import java.util.EnumSet;
import java.util.Set;

/** The dynamic black page of XGIMI v1.3.38 with its subtitle masks. */
final class DarkScenePart implements ModelPart {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        SubtitleMaskActivity.sBack = back;
        return ModelParts.show(app, new Intent(app, SubtitleMaskActivity.class).putExtra(SubtitleMaskActivity.EXTRA_REGION,
                screen == FeatureId.PICTURE_DB_SUBTITLE_TOP ? SubtitleMask.TOP : SubtitleMask.BOTTOM));
    }

    @Override public X50Rows rows(X50RowsEnv env) { return new X50DynamicBlackRows(env, new DarkSceneGmpf()); }
}
