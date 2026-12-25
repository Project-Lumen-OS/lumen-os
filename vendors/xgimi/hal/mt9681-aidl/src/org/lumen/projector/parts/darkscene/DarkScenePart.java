// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import android.content.Context;
import android.content.Intent;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.Mt9681Parts;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

import java.util.EnumSet;
import java.util.Set;

/** The dynamic black page of XGIMI v1.3.38 with its subtitle masks. */
public final class DarkScenePart implements Mt9681Part {
    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        SubtitleMaskActivity.sBack = back;
        return Mt9681Parts.show(app, new Intent(app, SubtitleMaskActivity.class).putExtra(SubtitleMaskActivity.EXTRA_REGION,
                screen == FeatureId.PICTURE_DB_SUBTITLE_TOP ? SubtitleMask.TOP : SubtitleMask.BOTTOM));
    }

    @Override public Mt9681Rows rows(RowsEnv env) { return new DynamicBlackRows(env, new DarkSceneGmpf()); }
}
