// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.projector.ui.Page;

/**
 * The device pages of a family whose stock has no page of its own beyond the shared menu's (Family.menuPages):
 * every page the menu asks for is the shared menu's (null = none here).
 */
public final class NoFamilyPages implements MenuController.Pages {
    @Override
    public Page page(FeatureId id, MenuController menu) {
        return null;
    }
}
