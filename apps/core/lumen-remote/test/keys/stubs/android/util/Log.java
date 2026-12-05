// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.util;

public final class Log {
    public static boolean quiet = true;

    public static int i(String t, String m) { if (!quiet) System.out.println("I " + t + ": " + m); return 0; }

    public static int w(String t, String m) { if (!quiet) System.out.println("W " + t + ": " + m); return 0; }

    public static int e(String t, String m, Throwable e) { return 0; }
}
