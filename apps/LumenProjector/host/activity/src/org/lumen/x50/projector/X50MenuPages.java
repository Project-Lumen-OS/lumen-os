// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.Page;

/**
 * The X50 page inside the shared quick menu D (MenuController.Pages): settings.cec, the shared HDMI-CEC page
 * (apps/core/lumen-cec) over the X50 driver X50Cec, its calls on the menu's HAL thread. Built once per menu (X50Menu
 * rebuilds the menu on a locale change).
 */
public final class X50MenuPages implements MenuController.Pages {
    private final Context app;
    private Page cec;

    public X50MenuPages(Context c) {
        app = c.getApplicationContext();
    }

    @Override
    public Page page(FeatureId id, MenuController menu) {
        return id == FeatureId.SETTINGS_CEC ? cec(menu) : null;
    }

    /** The shared HDMI-CEC page (apps/core/lumen-cec) with the stock X50 rows of its driver X50Cec. */
    private Page cec(MenuController menu) {
        if (cec == null) {
            cec = CecPage.build(app, new CecPage.Host() {
                @Override public void refreshPage(Page page) { menu.refreshPage(page); }
                @Override public void closeThen(Runnable r) { menu.closeThen(r); }
                @Override public void openHdmiOptions() { menu.showHdmiPage(); }
                @Override public boolean setupDone(String what) { return menu.setupDone(what); }
            }, new X50Cec(X50Menu.halThread()));
        }
        return cec;
    }
}
