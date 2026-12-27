// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import android.view.KeyEvent;

/** An arrow key of the remote. */
public enum Arrow {
    UP, DOWN, LEFT, RIGHT;

    /** The arrow of an Android key code, null for every other key. */
    public static Arrow of(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP -> UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT -> LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT;
            default -> null;
        };
    }

    public boolean sideways() { return this == LEFT || this == RIGHT; }

    /**
     * A key between the menu's panes (card, popup, All settings rail and list) on a menu on the {@code right} side
     * (MenuLook): the panes are mirrored, so LEFT and RIGHT swap. Rows that step a value keep the plain keys.
     */
    public Arrow toward(boolean right) { return !right || !sideways() ? this : this == LEFT ? RIGHT : LEFT; }
}
