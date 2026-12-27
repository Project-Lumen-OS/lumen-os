// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.parts.altitude.AltitudePart;
import org.lumen.projector.parts.corners.CornerPart;
import org.lumen.projector.parts.irislight.IrisLightPart;
import org.lumen.projector.parts.pantilt.PanTiltPart;
import org.lumen.projector.parts.rotation.RotationPart;
import org.lumen.projector.parts.zoom.ZoomPart;

/** The optional parts of the app on the Dangbei S9 Ultra Max, the same ones that LumenProjector.parts takes. They are asked in this order. */
final class Parts {
    static final Mt9681Part[] ALL = {
            new ZoomPart(), new PanTiltPart(), new CornerPart(), new RotationPart(), new AltitudePart(),
            new IrisLightPart()
    };

    private Parts() {}
}
