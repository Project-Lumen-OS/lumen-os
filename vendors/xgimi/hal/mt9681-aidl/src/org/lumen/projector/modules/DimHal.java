// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

/**
 * The calls of the option "Dynamic laser (beta)" (org.lumen.aipq.DynamicLight) on the MT9681
 * projectors, implemented by {@code PictureGmpf} and faked by the host tests. The light: DisplayManager 116
 * setUserLumensModeAndLevel, always runtime only; what pauses the rule: HDR, 3D, game mode, the light off, the vendor's
 * own dynamic black. Off the main thread only.
 */
public interface DimHal {
    /** DisplayManager 7 getDlpLumensLevel: the user's stored level 0..10. */
    int lightLevel() throws Exception;

    /** DisplayManager 5 getDlpLumensMode: the lumens mode now (the call's mode must be it). */
    int lightMode() throws Exception;

    /**
     * DisplayManager 116 setUserLumensModeAndLevel(mode, {sys, all, colour levels -1, white balance and low power kept,
     * bSave 0}): {@code sys} -1 with {@code all} 0..1000, or {@code sys} 0..10 with {@code all} 0 (the user's level).
     */
    boolean userLight(int mode, int sys, int all) throws Exception;

    /** The HDR type of the signal now (0 = SDR). */
    int hdrType() throws Exception;

    /** The 3D format now (0 = 2D). */
    int format3d() throws Exception;

    /** The game mode properties (GameState.running). */
    int[] gameProp() throws Exception;

    /** The vendor's dynamic black (DBLE) read: PicturePageSequences.dynamicBlackOn. */
    int dynamicBlack() throws Exception;

    /** The vendor's dynamic black on or off. */
    boolean dynamicBlackSet(boolean on) throws Exception;

    /**
     * DisplayManager 175 getDynamicBlackLevel: the user's dynamic black level (3 high, else low), only on a firmware with
     * the level row (the transport's firmware guard throws everywhere else; DbleStrength then reads the vendor's ini).
     */
    int dynamicBlackLevel() throws Exception;

    /** DisplayManager 28 getScreenOnOff: false = the light is off (Full frame to black, Turn off screen). */
    boolean screenOn() throws Exception;
}
