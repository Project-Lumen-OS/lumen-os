// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The subtitle masks of the dynamic black page (DisplayManager 233..235, XGIMI v1.3.38), of the part dark-scene. The page that draws a mask
 * reads and saves it through DarkSceneGmpf.
 */
interface SubtitleMaskHal {
    /** DisplayManager 235 resetDynamicBlackSubtitleRegion (v1.3.38): 0 = done (stock dynamic_black_reset). */
    int subtitleMaskReset() throws Exception;
}
