// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.panel.RotationPart;

/** The optional parts of the app on the Z9X HB and its sisters, the same ones that LumenProjector.parts takes. */
public final class Parts {
    public static final GmpfPart[] ALL = {
            new RotationPart()
    };

    private Parts() {}
}
