// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.util;

/** Host stub: keeps the lines so a scenario can print them when it fails. */
public final class Log {
    public static final java.util.ArrayList<String> LINES = new java.util.ArrayList<>();
    private Log() {}
    public static int i(String tag, String msg) { LINES.add(tag + ": " + msg); return 0; }
    public static int w(String tag, String msg) { LINES.add(tag + ": " + msg); return 0; }
    public static int d(String tag, String msg) { LINES.add(tag + ": " + msg); return 0; }
    public static int e(String tag, String msg) { LINES.add(tag + ": " + msg); return 0; }
}
