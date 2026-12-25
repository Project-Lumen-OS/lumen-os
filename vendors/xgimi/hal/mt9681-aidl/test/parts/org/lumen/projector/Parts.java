// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.parts.altitude.AltitudePart;
import org.lumen.projector.parts.boost.BoostPart;
import org.lumen.projector.parts.corners.CornerPart;
import org.lumen.projector.parts.darkscene.DarkScenePart;
import org.lumen.projector.parts.irislight.IrisLightPart;
import org.lumen.projector.parts.lensmemory.LensMemoryPart;
import org.lumen.projector.parts.rotation.RotationPart;
import org.lumen.projector.parts.serial.SerialPart;
import org.lumen.projector.parts.uniformity.UniformityPart;
import org.lumen.projector.parts.zoom.ZoomPart;

/** The optional parts of the app in a test: those of the X50 Ultra, until a test puts those of another recipe in their place (Mt9681Unit). */
final class Parts {
    static final Mt9681Part[] X50 = {
            new ZoomPart(), new LensMemoryPart(), new CornerPart(), new RotationPart(), new UniformityPart(),
            new BoostPart(), new IrisLightPart(), new DarkScenePart(), new AltitudePart(), new SerialPart()
    };
    static Mt9681Part[] ALL = X50;

    private Parts() {}
}
