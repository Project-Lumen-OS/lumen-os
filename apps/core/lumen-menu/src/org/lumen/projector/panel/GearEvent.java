// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.view.KeyEvent;

import org.lumen.menu.GearPress;

/**
 * A global key event as the projector apps' KeyReceivers read it: the stock gear (KEYCODE_MOVE_HOME from any input
 * device, {@link GearPress#STOCK_GEAR}) becomes Lumen's gear (KEYCODE_SETTINGS) with the same times, repeat count,
 * flags (a canceled UP stays canceled), device and source; every other event is returned as it is.
 */
public final class GearEvent {
    private GearEvent() {}

    public static KeyEvent of(KeyEvent e) {
        if (e == null) return null;
        int code = GearPress.code(e.getKeyCode());
        if (code == e.getKeyCode()) return e;
        return new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), code, e.getRepeatCount(), e.getMetaState(),
                e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource());
    }
}
