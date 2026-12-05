// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.source.SourceKey;

/**
 * org.lumen.projector.action.SHOW_SOURCE (org.lumen.tvinput's HDMI viewer, MENU there). Guarded by
 * org.lumen.projector.permission.SHOW_SOURCE (signature, defined by this app on the X50 image). Does what the remote's
 * Source key does on every model (apps/core/lumen-source: the next input and its small card), past the same
 * eye-protection check as the menu.
 */
public final class SourceReceiver extends BroadcastReceiver {
    static final String ACTION = "org.lumen.projector.action.SHOW_SOURCE";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !ACTION.equals(i.getAction()) || !App.isX50()) return;
        press(c, "show_source");
    }

    /** The Source key's step (KeyReceiver, this receiver); false over eye protection. */
    static boolean press(Context c, String why) {
        String top = KeyReceiver.topPackage(c);
        if (!Menu.mayOpenOver(top)) {
            Log.i(App.TAG, "source: eye protection in front (" + top + "), no switch");
            return false;
        }
        SourceKey.press(c, why);
        return true;
    }
}
