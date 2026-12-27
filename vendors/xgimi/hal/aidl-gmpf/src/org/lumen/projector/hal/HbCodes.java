// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.gmpf.GmpfCodes;
import org.lumen.hal.gmpf.GmpfOp;

import java.util.List;

/**
 * The codes of the shared calls on the HB, for both clients. What is not in its list GmpfCall is not on the HB (support_3D=0, no Harman / DTS:X, no volume
 * levelling, no Ultra 120 Hz, no super resolution, AI contrast or original frame rate, the rows of banned.tsv) and throws NotOnHbException.
 */
final class HbCodes {
    private HbCodes() {}

    /** The two calls for 3D are there for Lumen Core alone (GmpfClient.enable3DRuntime): the menu sees no 3D. */
    static final GmpfCodes<GmpfCall> CODES = GmpfCodes.of(List.of(GmpfCall.values()), GmpfCall::method, GmpfOp.ENABLE_3D, GmpfOp.GET_CURRENT_3D_FORMAT);
}
