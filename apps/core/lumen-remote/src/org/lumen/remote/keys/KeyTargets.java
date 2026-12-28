// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;

/** What a key is given: an app (its package) or a projector action (do:<id>, KeyActions). */
final class KeyTargets {
    private KeyTargets() {}

    /** An app that is still installed, or an action of the table or the app's run-time ones (never goes away). */
    static boolean usable(Context c, String value) {
        return KeyActions.isAction(value) ? KeyActions.known(value) : KeyApps.installed(c, value);
    }

    /** Opens the app or runs the action; false = an app that cannot start (gone). A failed action stays given. */
    static boolean open(Context c, String value) {
        if (!KeyActions.isAction(value)) return KeyApps.launch(c, value);
        KeyActions.run(c, value);
        return true;
    }

    static String label(Context c, String value) {
        return KeyActions.isAction(value) ? KeyActions.label(c, value) : KeyApps.label(c, value);
    }

    /** Bound, and not to be run for now (KeyActions.More#off). */
    static boolean off(Context c, String value) { return value != null && KeyActions.isAction(value) && KeyActions.off(c, value); }
}
