// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.content.Context;

import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.PanelHost;

/** What a family of projectors puts into the shared menu (Family.menu()). The menu itself is kept by panel.ProjectorMenu. Main thread. */
public interface MenuParts {
    /** The projector under the menu. */
    ProjectorFeatures features(Context app);

    /** False: the projector offers other things now than {@code f} says, so the values and the menu are made anew. */
    default boolean current(ProjectorFeatures f) { return true; }

    /** The family's own pages, null without any. */
    default MenuController.Pages pages(Context app, ProjectorFeatures f) { return null; }

    /** The windows of the menu, null: its own overlay windows. */
    default PanelHost windows(Context app) { return null; }

    /** False: little memory, so the menu goes with its last window and is built again when it opens. */
    default boolean kept() { return true; }

    /** The menu may open over what is in front. Else the family has said why, or shown what belongs there. */
    default boolean mayOpen(Context app) { return true; }

    /** The screen of the four corners, opened from outside the menu. */
    default void corners(Context app) {}
}
