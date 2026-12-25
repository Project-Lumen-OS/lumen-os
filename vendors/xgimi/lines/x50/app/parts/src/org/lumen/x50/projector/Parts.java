// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The optional parts of the app on the X50 Ultra, the Ultra Max and the TITANs, the same ones that LumenProjector.parts takes. They are asked in this order. */
final class Parts {
    static final ModelPart[] ALL = {
            new ZoomPart(), new LensMemoryPart(), new CornerPart(), new RotationPart(), new UniformityPart(),
            new BoostPart(), new IrisLightPart(), new DarkScenePart(), new AltitudePart(), new SerialPart()
    };

    private Parts() {}
}
