// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** The short line the screen shows after a key or a choice. */
enum KeyNote {
    NONE,
    /** "This button cannot be changed": a key that may not be given an app was pressed */
    FIXED,
    /** "Saved" */
    SAVED
}
