// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.SafeHandler;
import org.lumen.remote.RemotePairing;
import org.lumen.remote.RemoteState;

/**
 * What the projector app tells Lumen Setup and Lumen Home by itself: {@value #ACTION} to these two packages only, under the
 * permission of the {@link SetupBridge}, to receivers that are registered (a client that is not running costs nothing).
 * Extras: {@code what} = remote | hal | af | kst and the fields of the matching query of the bridge. An event may get lost, so
 * the clients also ask while they are on screen. Sent from a thread of its own.
 */
public final class SetupState {
    private static final String TAG = "LumenBridge";
    public static final String ACTION = "org.lumen.projector.action.SETUP_STATE";
    private static final String[] TARGETS = {"org.lumen.setup", "org.lumen.home"};

    private static SafeHandler sWorker;

    private SetupState() {}

    static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("lumen-bridge-ev");
        return sWorker;
    }

    /** RemotePairing: a remote was bonded, connected or lost. It runs, so its state is the answer on every family. */
    public static void remote(Context c) {
        Context app = c.getApplicationContext();
        worker().post(() -> send(app, "remote", remote(RemotePairing.state(app))));
    }

    /** The fields of remote_state, without the word that the query succeeded. */
    static Bundle remote(RemoteState st) {
        Bundle b = st.bundle();
        b.remove("ok");
        return b;
    }

    static void send(Context app, String what, Bundle fields) {
        for (String pkg : TARGETS) {
            try {
                app.sendBroadcast(new Intent(ACTION).setPackage(pkg).putExtra("what", what).putExtras(fields)
                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY), SetupBridge.PERMISSION);
            } catch (Throwable t) {
                Log.w(TAG, "event " + what + " -> " + pkg + ": " + t);
            }
        }
    }
}
