// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.GmpfMenuPages;
import org.lumen.projector.panel.ManualKeystonePanel;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.panel.QuickPanel;

import java.util.function.Function;

/** The shared menu on the gmpf families: their projector is {@link GmpfFeatures} over the stock of each. */
final class GmpfMenu implements MenuParts {
    private final Function<Context, GmpfFeatures> features;
    private final boolean cornersLeadBack;

    /** {@code cornersLeadBack}: BACK of the four corners that were not opened from the menu leads to its keystone page, as the stock of the HB; else it closes them. */
    GmpfMenu(Function<Context, GmpfFeatures> features, boolean cornersLeadBack) {
        this.features = features;
        this.cornersLeadBack = cornersLeadBack;
    }

    @Override public ProjectorFeatures features(Context app) { return features.apply(app); }

    @Override public MenuController.Pages pages(Context app, ProjectorFeatures f) { return new GmpfMenuPages(app, (GmpfFeatures) f); }

    @Override public void corners(Context app) {
        ManualKeystonePanel.open(app, cornersLeadBack ? () -> QuickPanel.show(app, MenuSpec.KEYSTONE) : null);
    }
}
