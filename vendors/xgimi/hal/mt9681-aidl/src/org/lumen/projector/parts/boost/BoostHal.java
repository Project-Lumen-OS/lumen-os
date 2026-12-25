// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.boost;

import org.lumen.projector.hal.Hal;

/**
 * The switch of the stock Boost and its IMAX rule (DisplayManager 151, 127), of the part boost. Whether the Boost is on
 * ({@link Hal#lensDispMode}) is a read that the light level, the gamut and the rainbow reduction make too.
 */
public interface BoostHal extends Hal {
    /** DisplayManager 151 setLensDispMode(mode): LENS_DISP_BOOST or LENS_DISP_NORMAL only (anything else throws). */
    boolean lensDispModeSet(int mode) throws Exception;

    /** GmTvManager 127 isImaxVideoPlaying(): stock refuses the Boost while it is true. */
    boolean imaxVideoPlaying() throws Exception;
}
