// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.view.KeyEvent;

import org.lumen.menu.FeatureId;
import org.lumen.menu.GearPress;
import org.lumen.menu.MenuProfile;

/**
 * What a key does while the eye protection window or its key layer is up ({@link EyeGuard}). No key opens anything behind
 * them. A press that began before the window came up is only eaten. Main thread.
 */
final class EyeKeys {
    enum Act {
        /** Nothing but eaten. */
        EAT,
        /** The picture back. */
        PICTURE,
        /** The picture back and eye protection off. */
        PICTURE_AND_OFF
    }

    /** When the gear key also turns eye protection off. */
    enum GearOff {
        /** Never: the model has no switch of eye protection in Lumen. */
        NEVER,
        /** Held, as on the Z9X and the Play 6. */
        HELD,
        /** At any press, as the stock of the Z9X HB. */
        PRESS;

        /**
         * By the menu profile of the model: its row of eye protection and keys.eye_gear_short (restore_off: stock SystemUI
         * EyeProjectionDialog, the UP of key 82). A profile that cannot be read keeps eye protection on.
         */
        static GearOff of(MenuProfile p) {
            if (!p.has(FeatureId.EYE)) return NEVER;
            return p.eyeGearShortOff() ? PRESS : HELD;
        }
    }

    private final GearPress gear = new GearPress();
    /** The key that went down on the window, 0 when none. */
    private int down;

    /** The window came up. */
    void reset() {
        gear.reset();
        down = 0;
    }

    /**
     * A global key (KeyReceiver). The gear key comes as itself; a remote that finds a held gear by itself sends
     * TV_MEDIA_CONTEXT_MENU once in place of it.
     */
    Act global(KeyEvent ev, GearOff off) {
        boolean first = ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0;
        switch (ev.getKeyCode()) {
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:
                return act(gear.hold(first, false, ev.getEventTime()), off);
            case KeyEvent.KEYCODE_SETTINGS:
                return act(ev.getAction() == KeyEvent.ACTION_DOWN ? gear.down(ev.getRepeatCount(), ev.getDownTime())
                        : gear.up(ev.getDownTime(), ev.getEventTime(), ev.isCanceled()), off);
            default:
                return Act.EAT;
        }
    }

    private static Act act(GearPress.Press press, GearOff off) {
        switch (press) {
            case SHORT: return off == GearOff.PRESS ? Act.PICTURE_AND_OFF : Act.PICTURE;
            case LONG: return off == GearOff.NEVER ? Act.PICTURE : Act.PICTURE_AND_OFF;
            default: return Act.EAT;
        }
    }

    /** A key of the window itself: Back, and with {@code okToo} OK, give the picture back when they go up. */
    Act window(KeyEvent ev, boolean okToo) {
        int code = ev.getKeyCode();
        if (!givesBack(code, okToo)) return Act.EAT;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            if (ev.getRepeatCount() == 0) down = code;
            return Act.EAT;
        }
        if (ev.getAction() != KeyEvent.ACTION_UP) return Act.EAT;
        boolean pressed = down == code && !ev.isCanceled();
        down = 0;
        return pressed ? Act.PICTURE : Act.EAT;
    }

    private static boolean givesBack(int code, boolean okToo) {
        switch (code) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return okToo;
            default:
                return false;
        }
    }
}
