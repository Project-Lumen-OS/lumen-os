// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.util;

/** Host test stand-in: android.jar's Log throws; the senders log every outcome. */
public final class Log {
    private Log() {}

    public static int d(String tag, String msg) { return 0; }
    public static int i(String tag, String msg) { return 0; }
    public static int w(String tag, String msg) { return 0; }
    public static int w(String tag, String msg, Throwable t) { return 0; }
    public static int e(String tag, String msg) { return 0; }
    public static int e(String tag, String msg, Throwable t) { return 0; }
}
