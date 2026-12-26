// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.diag;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** The last events of the vendor's focus and keystone with their times, for the diagnostics. Any thread. */
public final class FocusLog {
    private static final int KEPT = 8;

    private final ArrayDeque<String> newest = new ArrayDeque<>();

    public synchronized void add(int type, String value) {
        newest.addFirst(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + type
                + (value == null || value.isEmpty() ? "" : " \"" + value + "\""));
        if (newest.size() > KEPT) newest.removeLast();
    }

    /** The newest first, a line for each. */
    @Override public synchronized String toString() {
        return "Recent focus events:" + (newest.isEmpty() ? " none" : "\n  " + String.join("\n  ", newest));
    }
}
