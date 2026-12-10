// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * What the cover shows (pure, host-tested). The cover itself is black; a blank notice puts one card in its middle:
 * the title and the notice text, once (no dialog over it and no second copy at the screen's edge, t13 live). The card
 * has no button: the cover only goes up while detection should run and does not, and goes away by itself once it
 * runs again or the user turns protection off in the menu (the gear key over the cover opens LumenProjector's menu on
 * its eye-protection row).
 */
final class CoverCard {
    private CoverCard() {}

    /** A card only for a real text. */
    static boolean card(String text) {
        return text != null && !text.trim().isEmpty();
    }
}
