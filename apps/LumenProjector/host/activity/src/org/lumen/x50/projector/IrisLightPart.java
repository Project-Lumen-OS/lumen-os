// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

/** The option "Allow lowering brightness at F5.5 and F7" ({@link IrisLight}). */
final class IrisLightPart implements ModelPart {
    @Override public void start(Context app) {
        IrisLight.use(new PictureHoldStore(app));
        PictureChecks.use(IrisLight.LIGHT);
    }

    @Override public NarrowLight narrowLight() { return IrisLight.LIGHT; }
}
