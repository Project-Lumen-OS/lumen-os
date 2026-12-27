// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Pacing of the INFO line that every vendor call gets (AidlTransport; tag X50Proj in LumenProjector, X50Eye in
 * LumenEyeGuard): the method, its small arguments and its result or error. A call is logged when its text (arguments and
 * result) differs from the last line of that method; for a getter (get... / is...) at most once per
 * {@link #GETTER_GAP_MS} (the 500 ms angle reads change in the last digits all the time), and the same text again at
 * most once per {@link #HEARTBEAT_MS}; the number of calls skipped in between is added to the next line. So the 1 s
 * pollers and the angle reads cannot flood the log. Plain Java.
 */
public final class HalLog {
    /** the same text of one method is logged again at most this often */
    public static final long HEARTBEAT_MS = 60_000;
    /** a getter whose result changed is logged at most this often */
    public static final long GETTER_GAP_MS = 5_000;
    /** argument words shown at most (the KstPoint grid of 81 points is never printed) */
    public static final int MAX_ARGS = 4;

    /** The last line of a method, when it was, and how many calls have had none since. */
    private record Last(String text, long at, int skipped) { }

    private final Map<String, Last> lines = new HashMap<>();

    /** The line to log for this call now, or null to skip it. */
    public synchronized String line(String method, String args, String result, long now) {
        String text = "(" + args + ") -> " + result;
        Last was = lines.get(method);
        boolean getter = method.startsWith("get") || method.startsWith("is");
        if (was != null && (text.equals(was.text) ? now - was.at < HEARTBEAT_MS : getter && now - was.at < GETTER_GAP_MS)) {
            lines.put(method, new Last(was.text, was.at, was.skipped + 1));
            return null;
        }
        lines.put(method, new Last(text, now, 0));
        int n = was == null ? 0 : was.skipped;
        return "hal " + method + text + (n > 0 ? " [" + n + " skipped]" : "");
    }

    /** The argument words of a call (each parcel word an int), or ... for a long argument list. */
    public static String args(int[] words) {
        if (words == null) return "...";
        String all = Arrays.toString(words);
        return all.substring(1, all.length() - 1);
    }
}
