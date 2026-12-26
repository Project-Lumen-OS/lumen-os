// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * The modes of newAutoKst that the stock uses: 9 the settings button and the tile of the panel ("misckey"), 10 the retry from the "angle too large" notice
 * of the manual keystone, 11 the curtain fitted again (OK in the dialog of event 120), 12 "Continue" (OK) in the hint of the fit to the screen (stock SystemUI
 * AuxiliaryCurtainAlignDialog.onKeyUp, the same on the RS 20 v1.6.52 and the Z9X HB). Never 24 (tilt shift only) or a factory mode.
 */
public enum AutoKstMode {
    MISCKEY(9), RETRY_ANGLE(10), CURTAIN_REFIT(11), CURTAIN_ALIGN(12);
    final int wire;
    AutoKstMode(int v) { wire = v; }
}
