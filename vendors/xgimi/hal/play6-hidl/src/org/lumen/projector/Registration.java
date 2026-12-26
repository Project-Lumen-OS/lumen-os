// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.hal.ReplyException;

/**
 * A callback of the app at the vendor: one call connects its manager, a second one sets the listener, as stock does. Each of them reaches
 * the vendor at most once per connection: a call that arrived, also one with a bad reply, is never sent again, and only one that did
 * not arrive is tried once more ({@value #TRIES} times in all, 1 s apart). p6-hal thread but for the two answers.
 */
final class Registration {
    interface Call { void send() throws Exception; }

    private static final int TRIES = 3;
    private static final long AGAIN_MS = 1_000;

    private final String tag, connect, listen, killSwitch;
    private final Call first, second;
    private boolean sentFirst, sentSecond;
    private int tries;
    private long connection;
    /** Why the vendor does not send its events, null: it does. */
    private volatile String missing = "not registered yet";

    /** {@code connect} and {@code listen}: the two calls by their codes; {@code killSwitch}: a property that turns it off with "0", or null. */
    Registration(String tag, String connect, Call first, String listen, Call second, String killSwitch) {
        this.tag = tag;
        this.connect = connect;
        this.first = first;
        this.listen = listen;
        this.second = second;
        this.killSwitch = killSwitch;
    }

    /** The app is connected to the vendor, for the {@code connection}th time. */
    void connected(long connection) {
        this.connection = connection;
        missing = "not registered yet";
        sentFirst = sentSecond = false;
        tries = 0;
        send();
    }

    /** The vendor died: nobody sends events until the next connection. */
    void lost() { missing = "IGmpf died, waiting for the reconnect"; }

    /** Both calls returned normally on this connection. Any thread. */
    boolean done() { return missing == null; }

    /** Why it is not there, null when it is. Any thread. */
    String missing() { return missing; }

    private void send() {
        if (off()) {
            missing = "off (" + killSwitch + "=0)";
            Log.i(tag, "listener not registered: " + killSwitch + "=0");
            return;
        }
        try {
            if (!sentFirst) {
                first.send();
                sentFirst = true;
            }
            if (!sentSecond) {
                second.send();
                sentSecond = true;
            }
            missing = null;
            Log.i(tag, "listener registered (" + connect + ", " + listen + ")");
        } catch (ReplyException e) {                            // it reached the vendor
            String code = sentFirst ? listen : connect;
            if (!sentFirst) sentFirst = true; else sentSecond = true;
            missing = code + " delivered with a bad reply";
            Log.w(tag, "listener: " + code + " delivered, bad reply (not repeated): " + e.getMessage());
            if (!sentSecond) again();
        } catch (Throwable t) {
            missing = "failed: " + t;
            Log.w(tag, "listener failed (" + (tries + 1) + "/" + TRIES + "): " + t);
            if (++tries < TRIES) again();
        }
    }

    /** Later, but only on the connection it was made for. */
    private void again() {
        final long made = connection;
        Hal.worker().postDelayed(() -> { if (Hal.connectedAs(made)) send(); }, AGAIN_MS);
    }

    private boolean off() {
        if (killSwitch == null) return false;
        try { return "0".equals(SystemProperties.get(killSwitch, "1").trim()); } catch (Throwable t) { return false; }
    }
}
