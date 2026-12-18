// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * newAutoKst modes used by stock (FS 2.1): 9 = settings button / panel tile ("misckey"),
 * 10 = retry from the "angle too large" notice of manual keystone, 11 = curtain re-fit
 * (event 120 dialog OK), 12 = "Continue" (OK) on the fit-to-screen hint window (stock SystemUI
 * AuxiliaryCurtainAlignDialog.onKeyUp, the same on the RS 20 v1.6.52 and the Z9X HB). Never 24 (tilt-shift only) or
 * any factory mode.
 *
 * <p>The Z9X values of GmpfClient (each device app has its own value list of this name).
 */
public enum AutoKstMode {
    MISCKEY(9), RETRY_ANGLE(10), CURTAIN_REFIT(11), CURTAIN_ALIGN(12);
    final int wire;
    AutoKstMode(int v) { wire = v; }
}
