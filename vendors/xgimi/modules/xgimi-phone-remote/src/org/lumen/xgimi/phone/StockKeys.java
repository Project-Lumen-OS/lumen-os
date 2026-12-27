// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import org.lumen.control.Command;
import org.lumen.control.KeyAction;
import org.lumen.control.RemoteKey;

/** The key tables of stock vcontrol, as core commands. */
final class StockKeys {
    /** Stock KeyBean.type of the one key sender stock has (KeyManager keySenderMap: "inst" = Instrumentation). */
    static final String SENDER = "inst";

    /** controlCmd mode 0 from type 1 on (XgimiKeyEvent.keyMode). */
    private static final RemoteKey[] MODE_KEYS = {RemoteKey.LEFT, RemoteKey.UP, RemoteKey.RIGHT, RemoteKey.DOWN, RemoteKey.OK, RemoteKey.BACK, RemoteKey.MENU,
            RemoteKey.HOME, RemoteKey.VOLUME_UP, RemoteKey.VOLUME_DOWN};
    /** The keys of the remote from code 1 on (KeyManager.getRealKeyCode): 11 KPPOWER and 13 POWER are both the power key, 12 is the gear MOVE_HOME. */
    private static final RemoteKey[] CODE_KEYS = {RemoteKey.LEFT, RemoteKey.RIGHT, RemoteKey.UP, RemoteKey.DOWN, RemoteKey.OK, RemoteKey.BACK, RemoteKey.MENU,
            RemoteKey.HOME, RemoteKey.VOLUME_UP, RemoteKey.VOLUME_DOWN, RemoteKey.POWER, RemoteKey.GEAR, RemoteKey.POWER, RemoteKey.FOCUS_LEFT, RemoteKey.FOCUS_RIGHT};
    /** sendKeyEvent (50036) action from 1 on: long press down, up, click. */
    private static final KeyAction[] ACTIONS = {KeyAction.DOWN, KeyAction.UP, KeyAction.CLICK};

    private StockKeys() {}

    private static <T> T from1(T[] all, int number) { return number >= 1 && number <= all.length ? all[number - 1] : null; }

    /** controlCmd mode 0, a click; null for a type stock ignores. */
    static RemoteKey keyMode(int type) { return from1(MODE_KEYS, type); }

    /** Null for an action that stock has not (stock: false). */
    static KeyAction keyAction(int action) { return from1(ACTIONS, action); }

    /** sendKeyEvent (50036) code: a key of the remote, any other code from 0 up an Android key code passed through, null for a negative one (stock: false). */
    static Command keyEvent(int code, KeyAction action) {
        RemoteKey k = from1(CODE_KEYS, code);
        if (k != null) return Command.key(k, action);
        return code < 0 ? null : Command.androidKey(code, action);
    }
}
