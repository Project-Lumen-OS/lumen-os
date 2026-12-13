// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.util;

import java.util.ArrayList;
import java.util.List;

/** Host stub for EdidBridgeTest: keeps every line so the test can read what was said. */
public final class Log {
    public static final List<String> LINES = new ArrayList<>();

    private Log() {}

    public static int i(String tag, String msg) { LINES.add("I " + msg); return 0; }

    public static int w(String tag, String msg) { LINES.add("W " + msg); return 0; }

    public static int e(String tag, String msg) { LINES.add("E " + msg); return 0; }
}
