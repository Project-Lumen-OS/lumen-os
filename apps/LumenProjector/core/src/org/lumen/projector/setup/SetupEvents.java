// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.SafeHandler;
import org.lumen.remote.RemotePairing;

/**
 * The events of the {@link SetupBridgeProvider} for Lumen Setup and Lumen Home: {@value #ACTION} to these two packages only,
 * under the permission SETUP_BRIDGE, to receivers that are registered (a client that is not running costs nothing). Extras:
 * {@code what} = remote | hal | af | kst and the fields of the matching query. An event may get lost (the vendor's queue drops
 * some), so the clients also ask while they are on screen. Sent from a thread of its own, never from the HAL thread.
 */
public final class SetupEvents {
    private static final String TAG = "LumenBridge";
    public static final String ACTION = "org.lumen.projector.action.SETUP_STATE";
    private static final String[] TARGETS = {"org.lumen.setup", "org.lumen.home"};
    /** The focus events of an autofocus that starts (4, 8, 333-335) and ends (2, 5). */
    private static final int[] AF_EVENTS = {2, 4, 5, 8, 333, 334, 335};

    /** The HAL session notes that the autofocus is busy right after its listeners, so its state is read a little later. */
    private static final long AF_STATE_MS = 150;

    private static volatile Context sApp;
    private static volatile SafeHandler sWorker;

    private SetupEvents() {}

    /** The app's start, once, before the HAL connects: from now on a (re)connect sends "hal", an autofocus "af". */
    public static synchronized void install(Context ctx) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        sWorker = SafeHandler.newThread("lumen-bridge-ev");
        Hal.addConnectedListener(() -> hal(sApp));
        Hal.addFocusEventListener((type, value) -> {
            for (int t : AF_EVENTS) {
                if (t == type) {
                    sWorker.postDelayed(() -> send("af", SetupBridgeProvider.halBundle(sApp, false)), AF_STATE_MS);
                    return;
                }
            }
        });
    }

    /** RemotePairing: a remote was bonded, connected or lost. It runs, so its state is the answer on every family. */
    public static void remote(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        post(() -> send("remote", SetupBridgeProvider.remoteBundle(RemotePairing.state(app))));
    }

    public static void hal(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        post(() -> send("hal", SetupBridgeProvider.halBundle(app, false)));
    }

    public static void kst(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        post(() -> send("kst", SetupBridgeProvider.halBundle(app, false)));
    }

    private static void post(Runnable r) {
        SafeHandler w = sWorker;
        if (w != null) w.post(r);
    }

    private static void send(String what, Bundle fields) {
        Context app = sApp;
        if (app == null) return;
        for (String pkg : TARGETS) {
            try {
                Intent i = new Intent(ACTION).setPackage(pkg).putExtra("what", what)
                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
                if (fields != null) i.putExtras(fields);
                app.sendBroadcast(i, SetupBridgeProvider.PERMISSION);
            } catch (Throwable t) {
                Log.w(TAG, "event " + what + " -> " + pkg + ": " + t);
            }
        }
    }
}
