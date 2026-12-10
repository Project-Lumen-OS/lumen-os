// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.projector.KeyReceiver;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkOverlay;

/**
 * Does what the remote's Source key does (apps/core/lumen-source: the next input and its small card) on request of
 * org.lumen.tvinput (MENU inside its HDMI viewer), so every key that asks for the source acts the same.
 * Exported, but the sender must hold org.lumen.projector.permission.SHOW_SOURCE (signature: only
 * platform-signed apps of this image). Action {@link #ACTION}. Main thread, cheap.
 */
public final class SourceRequestReceiver extends BroadcastReceiver {
    private static final String TAG = "LumenSource";
    public static final String ACTION = "org.lumen.projector.action.SHOW_SOURCE";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || !ACTION.equals(intent.getAction())) return;
            if (AkOverlay.isActive()) {
                Log.i(TAG, "source request ignored: AK overlay active");
                return;
            }
            if (!KeyReceiver.isSetupComplete(ctx)) {
                Log.i(TAG, "source request ignored: setup not complete");
                Ui.toast(ctx, R.string.toast_setup_running);
                return;
            }
            org.lumen.source.SourceKey.press(ctx, "show_source");
        } catch (Throwable t) {
            Log.e(TAG, "source request", t);
        }
    }
}
