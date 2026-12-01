// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

/**
 * The DLP controller of each model as its maker names it. Written by tools/devices/dlp_parts.py from the dlp_controller
 * keys of the registry (devices/<codename>/device.conf, with the published fact behind each one); edit the registry, never
 * this file. The unit itself cannot name it: dlp.ini DlpType is the vendor's driver, one value for several chips, and
 * the vendor never asks the chip for its ID; this table is the last fallback, the firmware comes from the chip.
 */
final class DlpParts {
    private DlpParts() {}

    /** the controller of model (TI DLPC8455), empty when no published fact names it */
    static String of(String model) {
        if (model == null) return "";
        switch (model) {
            case "G0104": return "2 x TI DLPC8555";
            case "G0100": case "G0111": case "H0061": case "H0062": case "H0063": return "TI DLPC8455";
            default: return "";
        }
    }
}
