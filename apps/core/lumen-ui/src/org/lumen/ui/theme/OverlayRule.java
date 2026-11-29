// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

/** The colour rule of a window that never takes keys (a notice card, the signal card, an overlay of the menu). Pure. */
public final class OverlayRule {
    private OverlayRule() {}

    /**
     * True when the window must take touches on its own area. WindowManager draws an overlay window that lets
     * touches through at most 0.8 opaque unless it is a trusted overlay (DisplayPolicy.adjustWindowParamsLw,
     * b/218777508); a trusted overlay needs INTERNAL_SYSTEM_WINDOW. Without it the window keeps full colour by taking
     * the touches on itself (FLAG_NOT_TOUCH_MODAL: the rest of the screen still gets them).
     */
    public static boolean touchable(boolean trusted) {
        return !trusted;
    }
}
