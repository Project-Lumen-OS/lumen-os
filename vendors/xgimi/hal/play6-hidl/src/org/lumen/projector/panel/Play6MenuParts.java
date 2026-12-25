// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Device;
import org.lumen.projector.host.MenuParts;

/** The shared menu on the Play 6. It has no game menu (the stock has none), and little memory for the one that it has. */
public final class Play6MenuParts implements MenuParts {
    @Override public ProjectorFeatures features(Context app) { return new Play6Features(app, Device.hasEyeProtection()); }

    /** The rows of the eye protection are there only while its reader of the vendor's file runs. */
    @Override public boolean current(ProjectorFeatures f) { return ((Play6Features) f).eyeReady() == Device.hasEyeProtection(); }

    @Override public MenuController.Pages pages(Context app, ProjectorFeatures f) { return new Play6MenuPages(app); }

    @Override public boolean kept() { return false; }

    /** BACK leads to the keystone page of the menu. */
    @Override public void corners(Context app) { Play6PanelIo.openCorners(app, () -> QuickPanel.show(app, MenuSpec.KEYSTONE)); }
}
