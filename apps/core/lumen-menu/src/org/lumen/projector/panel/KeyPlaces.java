// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.view.KeyEvent;

import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;

/**
 * The buttons of a remote that open a page of the projector's menu by themselves, the same on every projector. A menu
 * without that page opens the nearest one ({@link MenuController#show}).
 */
public final class KeyPlaces {
    private KeyPlaces() {}

    /** The place that the key {@code code} opens ({@link MenuRequest#key}: BACK closes the menu at once), null for a key that opens none. */
    public static String of(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_TV_NETWORK:                    // KEYSTONE, LENS
                return MenuRequest.key(MenuSpec.KEYSTONE);
            case KeyEvent.KEYCODE_TV_ZOOM_MODE:                  // PICTURE_MODE
                return MenuRequest.key(MenuSpec.PICTURE);
            case KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING:          // PRO_SETTING
                return MenuRequest.key(MenuRequest.PRO_PAGE);
            case KeyEvent.KEYCODE_TV_NUMBER_ENTRY:               // BRIGHTNESS
                return MenuRequest.key(MenuSpec.LAMP);
            default:
                return null;
        }
    }
}
