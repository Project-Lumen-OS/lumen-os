// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The optional parts of the app on the Flagships of the RS30, the same ones that LumenProjector.parts takes. They are asked in this order. */
final class Parts {
    static final ModelPart[] ALL = {
            new ZoomPart(), new LensMemoryPart(), new PanTiltPart(), new CornerPart(), new RotationPart()
    };

    private Parts() {}
}
