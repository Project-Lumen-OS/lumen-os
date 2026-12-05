// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/**
 * One thing the user can give a key: an app (package and the name the launcher shows) or a projector action (do:<id>
 * and its text, KeyActions).
 */
public final class KeyApp {
    final String pkg;
    final String label;

    public KeyApp(String pkg, String label) {
        this.pkg = pkg;
        this.label = label;
    }
}
