// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;

/** Host stub (test/keytools): KeyHook turns the key filter service on or off through it, nothing to turn here. */
final class KeyFilter {
    private KeyFilter() {}

    static void hookChanged(Context c, boolean on) { }
}
