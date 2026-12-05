// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** One press of a key the user may change: the app it had at the first DOWN and whether it was held. */
final class KeyPress {
    final String app;
    boolean held;

    KeyPress(String app) {
        this.app = app;
    }
}
