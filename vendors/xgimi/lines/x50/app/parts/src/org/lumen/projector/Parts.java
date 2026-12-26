// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.parts.altitude.AltitudePart;
import org.lumen.projector.parts.boost.BoostPart;
import org.lumen.projector.parts.corners.CornerPart;
import org.lumen.projector.parts.darkscene.DarkScenePart;
import org.lumen.projector.parts.irislight.IrisLightPart;
import org.lumen.projector.parts.lensmemory.LensMemoryPart;
import org.lumen.projector.parts.pantilt.PanTiltPart;
import org.lumen.projector.parts.rotation.RotationPart;
import org.lumen.projector.parts.serial.SerialPart;
import org.lumen.projector.parts.uniformity.UniformityPart;
import org.lumen.projector.parts.zoom.ZoomPart;

/** The optional parts of the app on the X50 Ultra, the Ultra Max and the TITANs, the same ones that LumenProjector.parts takes. They are asked in this order. */
public final class Parts {
    public static final Mt9681Part[] ALL = {
            new ZoomPart(), new PanTiltPart(), new LensMemoryPart(), new CornerPart(), new RotationPart(), new UniformityPart(),
            new BoostPart(), new IrisLightPart(), new DarkScenePart(), new AltitudePart(), new SerialPart()
    };

    private Parts() {}
}
