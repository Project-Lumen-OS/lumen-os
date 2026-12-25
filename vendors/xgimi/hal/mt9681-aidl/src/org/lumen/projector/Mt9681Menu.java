// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.eye.EyeCardActivity;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.Mt9681MenuPages;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.PanelHost;

/** The shared menu on the MT9681 family: its windows are activities, and nothing of it opens over the eye protection. */
public final class Mt9681Menu implements MenuParts {
    @Override public ProjectorFeatures features(Context app) { return MenuHost.newFeatures(app); }

    @Override public MenuController.Pages pages(Context app, ProjectorFeatures f) { return new Mt9681MenuPages(app); }

    @Override public PanelHost windows(Context app) { return MenuHost.host(app); }

    /** Over the cover its card opens in place of the menu, whatever was asked for. */
    @Override public boolean mayOpen(Context app) {
        if (EyeCover.front(app) != EyeCover.Front.COVER) return EyeCover.allows(app, "menu");
        EyeCardActivity.open(app);
        return false;
    }

    /** Their screen opens only from its row, which knows what the model has: the keystone page. */
    @Override public void corners(Context app) { QuickPanel.show(app, MenuSpec.KEYSTONE); }
}
