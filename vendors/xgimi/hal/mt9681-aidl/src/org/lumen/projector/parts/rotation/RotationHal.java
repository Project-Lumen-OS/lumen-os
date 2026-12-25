// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.rotation;

import org.lumen.projector.geometry.GeometryHal;

/**
 * The vendor calls of the picture rotation (stock keystone/view/RotateWind), of the part rotation.
 */
public interface RotationHal extends GeometryHal {
    /** SystemManager 142 getScreenRotationInfo: {minAng, maxAng, curAng, startAng}, null when the vendor answers false. */
    float[] rotationInfo() throws Exception;

    /** SystemManager 134 setScreenRotation(direction 5 | 6, angle in degrees, a multiple of ROTATE_STEP). */
    boolean rotate(int direction, float angle) throws Exception;
}
