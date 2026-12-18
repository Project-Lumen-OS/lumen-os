// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.List;

/**
 * The user's consent to the copy of the XGIMI files between the root check, the app's dialog and the install request
 * (Engine.design notes, Engine.FW_CONSENT). Plain Java, host-tested with the engine.
 *
 * The check publishes how many files the plan copies, never their names: a property keeps at most
 * Device.PROP_VALUE_MAX bytes, and the list of names stopped fitting once the first boot stage joined it, so the app
 * never asked and the install stopped (G0130, 2026-11-18). The app asks unless the check said "0", and the install
 * request carries the plan id the user allowed (the root wrapper passes it to RootMain install).
 */
final class FwConsent {
    private FwConsent() {}

    /** What the check publishes for the app's dialog: the number of files the plan copies. */
    static String published(List<String> copy) { return Integer.toString(copy.size()); }

    /** Whether the app asks the user before the install: always, unless the check said nothing is copied. */
    static boolean ask(String published) { return !"0".equals(published.trim()); }

    /** What a new check leaves of an earlier consent: kept when the check gave the same plan, cleared otherwise. */
    static String kept(String consent, String planId) { return planId != null && planId.equals(consent) ? planId : ""; }

    /** The consent an install request carries: the plan id shown when the user allowed exactly that plan, else "". */
    static String request(String planId, String allowedFor) {
        return planId != null && !planId.isEmpty() && planId.equals(allowedFor) ? planId : "";
    }
}
