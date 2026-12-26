// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.view.KeyEvent;

import org.lumen.ui.KeySound;

/** What a key means on every screen of Home. */
public final class Keys {
    private Keys() {}

    /** OK of a remote, Enter of a keyboard, A of a gamepad. */
    public static boolean ok(int key) {
        return KeySound.isOk(key) || key == KeyEvent.KEYCODE_BUTTON_A;
    }
}
