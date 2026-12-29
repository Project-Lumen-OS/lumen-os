// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import android.util.Log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The events of the vendor's TV service (GmTvManager, IGmTvCallback.gmTvEvent: a number and a text). The vendor keeps one
 * callback per client, so the app registers {@link #dispatch} once and every part of it that needs the events adds its
 * {@link Sink} here. The sinks are called in the order they were added. One that fails does not keep the event from the
 * others.
 */
public final class TvEvents {
    /** "status:N", the signal of the input on screen: 1 none, 2 not stable, 3 stable (HdmiLink). */
    public static final int SIGNAL = 0;
    /** "x:SOURCE,state:N", the cable of a source: 0 out, 1 in. */
    public static final int HOT_PLUG = 1;
    /** The input is off. */
    public static final int OFF = 4;
    /** "picturemode:N" */
    public static final int PICTURE_MODE = 5;
    /** The HDR type of the picture. */
    public static final int HDR = 13;
    /** The vendor's game mode. */
    public static final int GAME_MODE = 16;
    /** "status:N", the source asks for a low latency (ALLM): 1 on, 0 off. */
    public static final int ALLM = 19;
    /** The switch "ALLM" of the input. */
    public static final int ALLM_SWITCH = 20;

    private static final String TAG = "LumenTvEvents", STATUS = "status:";
    /** No vendor source. */
    static final int NO_SOURCE = -1;
    private static final List<Sink> SINKS = new CopyOnWriteArrayList<>();

    /** Gets every event on a binder thread of the vendor's call. The vendor waits for the return: a sink only posts. */
    public interface Sink {
        void onTvEvent(int type, String msg);
    }

    private TvEvents() {}

    /** App start. */
    public static void add(Sink s) {
        SINKS.add(s);
    }

    /** The vendor's callback. */
    public static void dispatch(int type, String msg) {
        for (Sink s : SINKS) {
            try {
                s.onTvEvent(type, msg);
            } catch (Throwable t) {
                Log.w(TAG, "event " + type + " \"" + msg + "\": " + t);
            }
        }
    }

    /** N of a message "status:N", -1 for any other message. */
    public static int status(String msg) {
        if (msg == null || !msg.trim().startsWith(STATUS)) return -1;
        try {
            return Integer.parseInt(msg.trim().substring(STATUS.length()).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** SOURCE of a message "x:SOURCE,state:N" that says its cable is {@code in} or out, {@link #NO_SOURCE} for any other message. */
    static int cable(String msg, boolean in) {
        String[] parts = msg == null ? new String[0] : msg.split(",");
        if (parts.length < 2) return NO_SOURCE;
        String[] dev = parts[0].split(":"), state = parts[1].split(":");
        if (dev.length < 2 || state.length < 2 || !"state".equals(state[0]) || !(in ? "1" : "0").equals(state[1])) return NO_SOURCE;
        try {
            return Integer.parseInt(dev[1]);
        } catch (NumberFormatException e) {
            return NO_SOURCE;
        }
    }
}
