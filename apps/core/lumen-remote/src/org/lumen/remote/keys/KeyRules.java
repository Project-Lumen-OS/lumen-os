// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/**
 * Which keys a user may give an app ("Remote buttons"), from the generated KeyTable (vendors/<vendor>/remotes/keys.tsv and
 * fixed_keys.tsv). A key is offered only when the table offers it: the control keys, power and volume never are, and
 * neither is any key the table does not name (letters, digits, media and picture keys). Pure: no Android calls.
 */
public final class KeyRules {
    private KeyRules() {}

    private static int index(int code) {
        for (int i = 0; i < KeyTable.CODES.length; i++) if (KeyTable.CODES[i] == code) return i;
        return -1;
    }

    /** A key the user may give an app. */
    public static boolean bindable(int code) {
        return !fixed(code) && index(code) >= 0;
    }

    /** One of the keys that never change (arrows, OK, Home, Back, gear, microphone, focus, power, volume). */
    public static boolean fixed(int code) {
        for (int c : KeyTable.FIXED) if (c == code) return true;
        return false;
    }

    /** A remote key (reaches the projector app as a global key); false for keyboard keys and unknown keys. */
    public static boolean remote(int code) {
        int i = index(code);
        return i >= 0 && KeyTable.REMOTE[i];
    }

    /** What the key does while no app is given; HOST for a key the table does not offer. */
    static KeyUnbound unbound(int code) {
        int i = index(code);
        return i < 0 ? KeyUnbound.HOST : KeyTable.UNBOUND[i];
    }

    /** Name of the key on the screen: string lumen_remote_keys_name_<name>, null for a key the table does not offer. */
    static String name(int code) {
        int i = index(code);
        return i < 0 ? null : KeyTable.NAME[i];
    }

    /** The number in the key's name (App button 3, F7), 0 = none. */
    static int number(int code) {
        int i = index(code);
        return i < 0 ? 0 : KeyTable.NUMBER[i];
    }

    /** KEYCODE_ name for logs. */
    static String label(int code) {
        int i = index(code);
        return i < 0 ? String.valueOf(code) : KeyTable.LABELS[i];
    }

    /** Every key the user may give an app, in table order. */
    static int[] codes() {
        return KeyTable.CODES.clone();
    }
}
