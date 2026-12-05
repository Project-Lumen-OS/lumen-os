// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** One row of the screen: its text, the app it shows (name and icon), the key it is about, whether it is chosen. */
final class KeyRow {
    final KeyRowKind kind;
    final String label;
    final String value;
    final String pkg;
    final int code;
    final boolean checked;

    KeyRow(KeyRowKind kind, String label, String value, String pkg, int code, boolean checked) {
        this.kind = kind;
        this.label = label;
        this.value = value;
        this.pkg = pkg;
        this.code = code;
        this.checked = checked;
    }
}
