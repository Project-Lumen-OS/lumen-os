// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import java.util.function.Consumer;

/** A broadcast that the standby hears only for a while. A receiver that was taken back hears nothing more, also what was on its way. Main thread. */
final class HeldReceiver {
    private final Context app;
    private final String name;
    private final Consumer<Intent> heard;
    private BroadcastReceiver receiver;

    HeldReceiver(Context app, String name, Consumer<Intent> heard) {
        this.app = app;
        this.name = name;
        this.heard = heard;
    }

    void on(IntentFilter filter) {
        if (receiver != null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    if (receiver == this) heard.accept(i);
                } catch (Throwable t) {
                    Log.w(StandbyController.TAG, name + ": " + t);
                }
            }
        };
        try {
            app.registerReceiver(r, filter, Context.RECEIVER_EXPORTED);
            receiver = r;
        } catch (Throwable t) {
            Log.w(StandbyController.TAG, name + " register: " + t);
        }
    }

    void off() {
        BroadcastReceiver r = receiver;
        receiver = null;
        if (r == null) return;
        try { app.unregisterReceiver(r); } catch (Throwable t) { Log.w(StandbyController.TAG, name + " unregister: " + t); }
    }
}
