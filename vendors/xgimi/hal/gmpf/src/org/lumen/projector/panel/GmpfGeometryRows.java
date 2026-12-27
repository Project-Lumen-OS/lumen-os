// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

import java.util.function.Consumer;

/** Where the picture stands: the projection, and what the keystone and the autofocus do at once. Their switches are {@link GmpfSettings}. */
final class GmpfGeometryRows extends GmpfRows {
    private final GmpfOwnRows own;
    private final PlacementRows placement;

    GmpfGeometryRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
        placement = own.placement();
        action(FeatureId.KEYSTONE_AK_NOW, calls("auto keystone", this::keystoneNow));
        action(FeatureId.KEYSTONE_FIT_NOW, cb -> {
            Hal.requestKeystone(app, true);
            cb.accept(Result.done(null));
        });
        action(FeatureId.FOCUS_AF_NOW, cb -> {
            Hal.requestAutofocus(app);
            cb.accept(Result.done(null));
        });
        action(FeatureId.KEYSTONE_RESTORE, calls("restore of the picture", this::restore));
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (!PlacementRows.has(f)) return false;
        menu.write(f, f + " " + v, (g, g2) -> placement.write(f, v, confirmed, g, g2), cb);
        return true;
    }

    /** The start of the keystone asks the rule again, for the keys and the voice; here whoever asked hears the answer. */
    private Result keystoneNow(GmpfClient g, Gmpf2Client g2) {
        Result no = KeystoneRule.refused(g, g2);
        if (no == null) Ui.main().post(() -> Hal.requestKeystone(app, false));
        return no;
    }

    /** HAL thread. */
    private Result restore(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (GmpfFeatures.keystoneRuns()) return Result.refusedWith(Note.of("toast_kst_busy"), null);
        boolean paused = GmpfCorners.pauseRealtime(app, g, "menu restore");
        try {
            return own.restoreKeystone(g, g2);
        } finally {
            if (paused) GmpfCorners.resumeRealtime(app, g, "menu restore");
        }
    }
}
