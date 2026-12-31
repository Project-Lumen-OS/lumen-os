// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

/**
 * The calls of the option "Dynamic laser (beta)" (org.lumen.aipq.DynamicLight) on the MT9681
 * projectors, implemented by {@code PictureGmpf} and faked by the host tests. The light: DisplayManager 116
 * setUserLumensModeAndLevel, always runtime only; what pauses the rule: HDR, 3D, game mode, the light off, a light of the vendor's own, the
 * vendor's own dynamic black. Off the main thread only.
 */
public interface DimHal {
    /** DisplayManager 7 getDlpLumensLevel: the user's stored level 0..10. */
    int lightLevel() throws Exception;

    /** DisplayManager 5 getDlpLumensMode: the lumens mode now (the call's mode must be it). */
    int lightMode() throws Exception;

    /**
     * DisplayManager 116 setUserLumensModeAndLevel(mode, {the step of the light row unset, permille, colour levels unset, white
     * balance and low power kept, bSave 0}): {@code permille} 0..1000 of the light's scale. The user's level n is 100 n.
     */
    boolean userLight(int mode, int permille) throws Exception;

    /** Why the lasers have a light of the vendor's own now and not the level of the user (PicturePageSequences.ownLight, a word of light.state), null while they have his. */
    String ownLight() throws Exception;

    /** GmTvManager 78 getHdrType: the HDR type of the signal now (StereoGmpf.HDR_SDR, 0). */
    int hdrType() throws Exception;

    /** DisplayManager 24 getCurrent3DFormat: the 3D format now. 2D is a format too, and not 0 (StereoGmpf.FORMAT_OFF, 1). */
    int format3d() throws Exception;

    /** The game mode properties (GameState.running). */
    int[] gameProp() throws Exception;

    /**
     * DisplayManager 175 getDynamicBlackLevel: the user's dynamic black level (3 high, else low), only on a firmware with
     * the level row (the transport's firmware guard throws everywhere else; DbleStrength then reads the vendor's ini).
     */
    int dynamicBlackLevel() throws Exception;

    /** DisplayManager 28 getScreenOnOff: false = the light is off (Full frame to black, Turn off screen). */
    boolean screenOn() throws Exception;
}
