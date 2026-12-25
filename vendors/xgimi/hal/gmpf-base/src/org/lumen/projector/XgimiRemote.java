// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.view.InputDevice;
import android.view.KeyEvent;

/** The input devices of XGIMI: the remotes, the infrared receiver, the keypad. */
final class XgimiRemote {
    private static final int[] VENDORS = {0x000d, 0x1d5a, 0x26e3, 0x3697, 0x0001, 0x9999};

    private XgimiRemote() {}

    /** Only they move a motor: no keyboard, and no key that a program injects (it has no device). */
    static boolean sent(KeyEvent ev) {
        InputDevice d = InputDevice.getDevice(ev.getDeviceId());
        if (d == null) return false;
        for (int v : VENDORS) if (d.getVendorId() == v) return true;
        return false;
    }
}
