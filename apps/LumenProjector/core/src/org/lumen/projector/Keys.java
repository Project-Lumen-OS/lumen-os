// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.view.KeyEvent;

import org.lumen.menu.LampOffKey;

/**
 * The keys of the remotes as they reach {@link KeyReceiver}: the key layouts of the image give a button its code, and the
 * framework's list of global keys (res/xml/global_keys.xml of its overlay) brings the code here. A code that no layout of an
 * image sends never comes. The keys that open a page of the menu are in lumen-menu KeyPlaces.
 */
final class Keys {
    private Keys() {}

    /** The gear of the settings (stock MOVE_HOME, which any input device may send: GearEvent). */
    static final int GEAR = KeyEvent.KEYCODE_SETTINGS;
    /**
     * The gear held, as a remote reports it by itself: one press of the stock MENU scancode (Bluetooth 127, infrared and
     * keypad 139). A code of its own, because keyboards and other remotes keep MENU for apps.
     */
    static final int GEAR_HOLD = KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU;
    static final int SOURCE = KeyEvent.KEYCODE_TV_INPUT;
    /** The microphone (HID F5), and the AI key. */
    static final int VOICE = KeyEvent.KEYCODE_SEARCH;
    /** The focus key pressed (stock FOCUS_AUTO) and held (FOCUS_MAN_NEW, which the remote sends by itself). */
    static final int AUTOFOCUS = KeyEvent.KEYCODE_FOCUS;
    static final int MANUAL_FOCUS = KeyEvent.KEYCODE_TV_CONTENTS_MENU;
    /** The focus step keys of some remotes and keypads (stock FOCUS_LEFT, FOCUS_RIGHT). */
    static final int FOCUS_STEP_LEFT = KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD;
    static final int FOCUS_STEP_RIGHT = KeyEvent.KEYCODE_MEDIA_STEP_FORWARD;
    /** The screensaver, on the Play 6 the remote's shortcut key too (KeyActions.isShortcut). */
    static final int AMBIENT = KeyEvent.KEYCODE_TV_SATELLITE_SERVICE;
    /** Stock MUSIC_SOUNDERMODE: the projector as a Bluetooth speaker. */
    static final int SPEAKER = KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION;
    /** The keys of the stock's own apps, slot 1 first (stock VIDEO0 to VIDEO4). */
    private static final int[] APP_SLOTS = {KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG, KeyEvent.KEYCODE_TV_TERRESTRIAL_DIGITAL,
            KeyEvent.KEYCODE_TV_SATELLITE, KeyEvent.KEYCODE_TV_SATELLITE_BS, KeyEvent.KEYCODE_TV_SATELLITE_CS};

    static boolean focusStep(int code) { return code == FOCUS_STEP_LEFT || code == FOCUS_STEP_RIGHT; }

    /** The slot of an app key, 0 for any other. */
    static int appSlot(int code) {
        for (int i = 0; i < APP_SLOTS.length; i++) if (APP_SLOTS[i] == code) return i + 1;
        return 0;
    }

    /** What a key is to the shared "Turn off screen". */
    static LampOffKey lampOffKey(int code) {
        if (code == KeyEvent.KEYCODE_STB_POWER) return LampOffKey.POWER;
        return code == AUTOFOCUS || code == MANUAL_FOCUS || focusStep(code) ? LampOffKey.FOCUS : LampOffKey.OTHER;
    }
}
