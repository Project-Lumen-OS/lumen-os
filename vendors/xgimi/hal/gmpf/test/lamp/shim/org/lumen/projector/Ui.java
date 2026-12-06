// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

public final class Ui {
    private static final SafeHandler MAIN = new SafeHandler("main");
    public static int wakes;
    private Ui() {}
    public static SafeHandler main() { return MAIN; }
    public static void wakeFromDream(android.content.Context c) { wakes++; }
}
