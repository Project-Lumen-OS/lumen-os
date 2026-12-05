// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** The three steps of "Remote buttons". */
enum KeyScreenMode {
    /** "Assign a button", the keys that have an app, "Reset all" */
    LIST,
    /** "Press a button on the remote": waits for the key */
    CAPTURE,
    /** the app list of one key, "As before" first */
    PICK
}
