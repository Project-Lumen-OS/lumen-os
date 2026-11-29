// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;

/** Emulator check only: the label of a port input as the real HdmiInputs gives it for a port with no custom name. */
final class HdmiInputs {
    private HdmiInputs() {}

    static String labelOf(Context c, String inputId) {
        return inputId != null && inputId.endsWith("HW2") ? "HDMI 2" : "HDMI 1";
    }
}
