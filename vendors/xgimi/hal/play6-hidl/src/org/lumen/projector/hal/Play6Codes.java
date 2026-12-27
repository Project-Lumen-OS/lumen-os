// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.gmpf.GmpfCodes;
import org.lumen.hal.gmpf.GmpfOp;

/** The codes of the shared calls on the Play 6, by the numbers of v1.7.116 (Play6Gmpf2Wire has those of v1.1.67). What is not in the lists of HalCodes is not on the Play 6. */
final class Play6Codes {
    private Play6Codes() {}

    /** Without the calls that Play6Gmpf makes in its own way, and picture modes of the user. */
    static final GmpfCodes<HidlCode> GMPF = GmpfCodes.of(HalCodes.IGMPF, c -> c.method, GmpfOp.GET_GAME_MODE_OPTION, GmpfOp.SET_GAME_MODE_OPTION,
            GmpfOp.GET_SIGNAL_STATUS, GmpfOp.SET_AUDIO_LISTENER, GmpfOp.SET_CUSTOM_PICTURE_MODE);
    static final GmpfCodes<HidlCode> GMPF2 = GmpfCodes.of(HalCodes.IGMPF2, c -> c.method);
}
