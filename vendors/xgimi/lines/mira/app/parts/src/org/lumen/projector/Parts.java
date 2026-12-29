// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.parts.corners.CornerPart;
import org.lumen.projector.parts.quiet.QuietPart;

/** The optional parts of the app on the MIRA and the AURA 3, the same ones that LumenProjector.parts takes. They are asked in this order. */
final class Parts {
    static final Mt9681Part[] ALL = {
            new CornerPart(), new QuietPart()
    };

    private Parts() {}
}
