// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.gmpf.GmpfCodes;
import org.lumen.hal.gmpf.GmpfOp;

/** The codes of the shared calls on the HIDL gmpf family. A call that the firmware does not have is not in the lists of HalCodes, and so not here. */
final class OpCodes {
    private OpCodes() {}

    /** The user has no picture modes of their own here. */
    static final GmpfCodes<HidlCode> GMPF = GmpfCodes.of(HalCodes.IGMPF, c -> c.method, GmpfOp.SET_CUSTOM_PICTURE_MODE);
    static final GmpfCodes<HidlCode> GMPF2 = GmpfCodes.of(HalCodes.IGMPF2, c -> c.method);
}
