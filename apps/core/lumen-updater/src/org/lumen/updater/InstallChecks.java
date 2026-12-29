// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/** The ordered checks before an install. The first refusal wins. */
public enum InstallChecks {
    /** An update into the other slot behind the boot gate release/ota/image/lumen_ota.sh. */
    LUMEN_GATE(Check.VBMETA, Check.STORAGE, Check.GATE_PROBE, Check.SLOT_STATE, Check.THERMAL, Check.ENGINE),
    /** The same without the questions about the storage and a fresh answer of the gate, which no unit of those models has been asked yet. */
    WITHOUT_PROBE(Check.VBMETA, Check.PENDING, Check.THERMAL, Check.ENGINE),
    /** An update into the other area of a projector with one half, behind the same gate. Its battery must last: nobody can plug in a system that is half written. */
    AREAS(Check.GATE_PROBE, Check.SLOT_STATE, Check.POWER, Check.THERMAL);

    final Check[] list;

    InstallChecks(Check... list) {
        this.list = list;
    }
}
