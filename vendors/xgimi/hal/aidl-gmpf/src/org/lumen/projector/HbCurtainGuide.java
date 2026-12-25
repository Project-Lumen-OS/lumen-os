// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayHost;

/**
 * The stock CurtainGuideDialog of the Z9X HB (SystemUI FocusUIV2, event 120 -> CurtainAdaptManager.show): a card with the
 * stock title, text and one button; the button is "Fit to screen now" (newAutoKst(11) after the motor interlock). Never two
 * cards at once. When it may come is HalController's rule. Main thread.
 */
final class HbCurtainGuide {
    private static final String TAG = "LumenHal";

    private static DialogPanel sShown;

    private HbCurtainGuide() {}

    static void show(Context app) {
        if (sShown != null) return;                             // stock: not while the dialog is showing
        DialogPanel d = new DialogPanel(app.getString(R.string.hb_curtain_guide_title), app.getString(R.string.hb_curtain_guide_desc),
                app.getString(R.string.hb_curtain_guide_btn), null, ok -> {
                    sShown = null;
                    Log.i(TAG, "curtain guide: " + (ok ? "start (fit to screen now)" : "closed"));
                    if (ok) Hal.requestKeystone(app, true);
                });
        sShown = d;
        try {
            if (!OverlayHost.get(app).show(d)) sShown = null;
        } catch (Throwable t) {
            sShown = null;
            Log.w(TAG, "curtain guide: " + t);
        }
    }
}
