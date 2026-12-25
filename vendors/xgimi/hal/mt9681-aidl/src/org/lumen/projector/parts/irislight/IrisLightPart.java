// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import android.content.Context;

import org.lumen.projector.Mt9681Part;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.picture.PictureChecks;
import org.lumen.projector.picture.PictureHoldStore;

/** The option "Allow lowering brightness at F5.5 and F7" ({@link IrisLight}). */
public final class IrisLightPart implements Mt9681Part {
    @Override public void start(Context app) {
        IrisLight.use(new PictureHoldStore(app));
        PictureChecks.use(IrisLight.LIGHT);
    }

    @Override public NarrowLight narrowLight() { return IrisLight.LIGHT; }
}
