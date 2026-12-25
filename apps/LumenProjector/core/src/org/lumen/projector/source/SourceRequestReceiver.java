// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.system.FirstSetup;

/**
 * Does what the remote's Source key does (apps/core/lumen-source: the next input and its small card) on request of
 * org.lumen.tvinput (MENU inside its HDMI viewer), so every key that asks for the source acts the same. Not over the eye
 * protection: the HDMI viewer that the step starts would hide it. Exported, but the sender must hold
 * org.lumen.projector.permission.SHOW_SOURCE (signature: only platform-signed apps of this image). Action {@link #ACTION}.
 * Main thread, cheap. Not final: the HDMI app of older images names this receiver by the name of an older class, which an adapter keeps.
 */
public class SourceRequestReceiver extends BroadcastReceiver {
    private static final String TAG = "LumenSource";
    public static final String ACTION = "org.lumen.projector.action.SHOW_SOURCE";

    @Override
    public final void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || !ACTION.equals(intent.getAction()) || !Family.modules().ours(ctx)) return;
            if (AkOverlay.isActive() || Family.eyeCovered(ctx)) {
                Log.i(TAG, "source request ignored: " + (AkOverlay.isActive() ? "auto keystone runs" : "the eye protection is in front"));
                return;
            }
            if (!FirstSetup.done(ctx)) {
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
