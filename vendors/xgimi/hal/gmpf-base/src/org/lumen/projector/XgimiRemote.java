// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.view.InputDevice;
import android.view.KeyEvent;

import org.lumen.remote.RemoteMatch;

/** The input devices of XGIMI: the remotes, the infrared receiver, the keypad (vendors/xgimi/remotes/remotes.tsv). */
final class XgimiRemote {
    private XgimiRemote() {}

    /** Only they move a motor: no keyboard, and no key that a program injects (it has no device). */
    static boolean sent(KeyEvent ev) {
        InputDevice d = InputDevice.getDevice(ev.getDeviceId());
        return d != null && RemoteMatch.isProjectorKeys(d.getVendorId());
    }
}
