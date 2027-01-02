// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import java.util.Locale;

import org.lumen.privacy.LumenServers;

/**
 * The Back to the XGIMI system page of lumen-os.net: every model with its official files, sizes, checksums and steps,
 * built from the signed catalog.
 */
public final class Guide {
    private Guide() {}

    /** the page in this language (an ISO 639 code), opened at the model (G0111 = #g0111), the model list without one */
    public static String backToStock(String language, String model) {
        String anchor = model == null ? "" : model.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return LumenServers.site(language, "restore/" + (anchor.isEmpty() ? "" : "#" + anchor));
    }
}
