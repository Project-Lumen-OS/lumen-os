// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.panel.LensMemoryPart;

/** The optional parts of the app on the T10, the same ones that LumenProjector.parts takes. */
public final class Parts {
    public static final GmpfPart[] ALL = {new LensMemoryPart()};

    private Parts() {}
}
