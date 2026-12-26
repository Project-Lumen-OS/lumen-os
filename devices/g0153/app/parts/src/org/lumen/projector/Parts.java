// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.parts.altitude.AltitudePart;
import org.lumen.projector.parts.rotation.RotationPart;

/** The optional parts of the app on the Dangbei S9 Ultra Max, the same ones that LumenProjector.parts takes. They are asked in this order. */
final class Parts {
    static final Mt9681Part[] ALL = {
            new RotationPart(), new AltitudePart()
    };

    private Parts() {}
}
