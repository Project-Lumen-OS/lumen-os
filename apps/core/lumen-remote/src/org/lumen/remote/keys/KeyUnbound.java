// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

/** What a key a user may give an app does while no app is given (vendors/<vendor>/remotes/keys.tsv column unbound). */
enum KeyUnbound {
    /** its normal action, unchanged: the projector app's KeyReceiver, or the app in front for a keyboard key */
    HOST,
    /** the launcher's app list (the old ALL_APPS of the shortcut key) */
    ALL_APPS,
    /** asks which app it opens (stock: an unbound custom key opens its edit dialog) */
    PICK,
    /** the signal panel (key action do:signal, apps/core/lumen-signal): kept for keys a table names unbound signal (none by default) */
    SIGNAL
}
