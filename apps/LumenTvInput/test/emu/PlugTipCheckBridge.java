// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;

/** Emulator check only: opens the package-private PlugTipWindow to the control receiver. */
public final class PlugTipCheckBridge {
    public interface Done {
        void switched(String inputId);
    }

    private PlugTipCheckBridge() {}

    public static void show(Context app, String inputId, Done d) {
        PlugTipWindow.get(app).show(inputId, d::switched);
    }
}
