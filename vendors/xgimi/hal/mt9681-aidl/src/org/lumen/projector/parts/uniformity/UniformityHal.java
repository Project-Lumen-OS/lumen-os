// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import org.lumen.projector.geometry.Keystone;

/**
 * The vendor calls of the colour uniformity adjustment (DisplayManager 217..223, XGIMI v1.2.64 and v1.3.38, the TITAN
 * v1.2.99: org.lumen.hal.GmpfFirmware.COLOR_UNIFORMITY) and the keystone reads its entry check needs. Gmpf sends them
 * behind its firmware guard, the tests use a fake. Values and parcels: {@link ColorUniformity}.
 */
public interface UniformityHal {
    /** 217 getUserColorUniformityInfo: {result, supported, activeMode, rows, cols, minGain, maxGain, hasUserData} */
    int[] uniformityInfo() throws Exception;

    /** 218 getUserColorUniformityCell(mode, row, col): {result, row, col, r, g, b, hasUserData} */
    int[] uniformityCell(int mode, int row, int col) throws Exception;

    /** 219 setUserColorUniformityCell(mode, {row, col, gain}): true when the vendor answers 0 */
    boolean uniformityCellSet(int mode, int row, int col, int[] rgb) throws Exception;

    /** 220 getUserColorUniformityGrid(mode) */
    ColorUniformity.Grid uniformityGrid(int mode) throws Exception;

    /** 221 setUserColorUniformityGrid(mode, grid): the mode's cells row by row; true when the vendor answers 0 */
    boolean uniformityGridSet(int mode, int[][] values) throws Exception;

    /** 222 switchUserColorUniformityMode(mode): 0 = done */
    int uniformityMode(int mode) throws Exception;

    /** 223 resetUserColorUniformity(mode, scope): 0 = done */
    int uniformityReset(int mode, int scope) throws Exception;

    /** DisplayManager 207 isKeystoneAdjusted(kstMode): {result, adjusted}, null without an answer */
    boolean[] keystoneAdjusted(int kstMode) throws Exception;

    /** DisplayManager 16 getCorrectKeystoneFullPiont in the four-point mode */
    Keystone.Grid keystoneGet() throws Exception;

    /** DisplayManager 57 getOutputTimingInfo: {disp_width, disp_height} */
    int[] outputSize() throws Exception;
}
