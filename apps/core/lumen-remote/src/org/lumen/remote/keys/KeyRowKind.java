// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** What a row of the screen does on OK. */
enum KeyRowKind {
    /** "Assign a button": waits for a key */
    ASSIGN,
    /** a key that has an app: its app list */
    BINDING,
    /** "Reset all": every key as before */
    RESET_ALL,
    /** "As before": the key without an app */
    AS_BEFORE,
    /** a projector action for the key (KeyActions) */
    ACTION,
    /** an app for the key */
    APP
}
