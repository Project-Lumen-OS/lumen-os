// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

/** Double of lumen-cec CecSettings: no HdmiControlManager on the host (System Audio reads off). */
final class CecSettings {
    static android.hardware.hdmi.HdmiControlManager hm(android.content.Context c) { return null; }
}
