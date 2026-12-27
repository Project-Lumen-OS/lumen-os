// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.diag.DiagnosticsText;

/** What the shared settings ask of a gmpf family (Z9X, RS 20, HB): the text of the diagnostics. */
public final class SettingsDevice {
    private SettingsDevice() {}

    /** The diagnostics of the {@link HalController}. */
    public static DiagnosticsRow diagnostics(Context app) {
        return new DiagnosticsRow(app, cb -> HalController.get(app).readDiagnostics(text -> cb.accept(text + "\n" + DiagnosticsText.appVersion(app))));
    }
}
