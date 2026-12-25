// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.lumen.source.SourceKey;

/**
 * org.lumen.projector.action.SHOW_SOURCE (org.lumen.tvinput's HDMI viewer, MENU there). Guarded by
 * org.lumen.projector.permission.SHOW_SOURCE (signature, defined by this app on the X50 image). Does what the remote's
 * Source key does on every model (apps/core/lumen-source: the next input and its small card), past the eye cover rule
 * ({@link EyeCover}): the HDMI viewer it starts would hide the cover.
 */
public final class SourceReceiver extends BroadcastReceiver {
    static final String ACTION = "org.lumen.projector.action.SHOW_SOURCE";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !ACTION.equals(i.getAction()) || !App.isX50()) return;
        press(c, "show_source");
    }

    /** The Source key's step (KeyReceiver, this receiver). */
    static void press(Context c, String why) {
        if (EyeCover.allows(c, "source")) SourceKey.press(c, why);
    }
}
