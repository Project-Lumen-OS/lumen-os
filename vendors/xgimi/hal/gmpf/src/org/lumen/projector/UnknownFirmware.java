// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.about.XgimiFacts;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Stay;

/**
 * The card that says why nothing of the projector can be set: its firmware has an interface that this Lumen OS does not
 * know, so nothing is sent to it. Without it every press answered "not ready yet", as if waiting would help. Never two at
 * once. On the MT9681 models the picture is covered then and LumenEyeGuard says it. Main thread.
 */
final class UnknownFirmware {
    private static final String TAG = "LumenHal";

    private static DialogPanel sShown;

    private UnknownFirmware() {}

    static void show(Context app) {
        if (sShown != null) return;
        DialogPanel d = new DialogPanel(app.getString(R.string.firmware_unknown_title),
                app.getString(R.string.firmware_unknown_text, SystemProperties.get(XgimiFacts.FIRMWARE_PROP, "")),
                app.getString(R.string.firmware_unknown_ok), null, ok -> sShown = null).stays(Stay.OPEN);
        sShown = d;
        try {
            if (!OverlayHost.get(app).show(d)) sShown = null;
        } catch (Throwable t) {
            sShown = null;
            Log.w(TAG, "unknown firmware: " + t);
        }
    }
}
