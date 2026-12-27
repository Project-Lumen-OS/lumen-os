// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import java.util.concurrent.Callable;

/**
 * The light as it is found by a part of Lumen that lowers it for a while: the screensaver (dream/DreamLamp) and the end of the sleep timer
 * ({@link TimerLamp}). Null: nobody could read it. Plain Java.
 */
public record LightNow(int level, Boolean boost, Boolean dynamicBlack) {
    private static final int LOWEST = 1, HIGHEST = 10;

    /** An answer of the vendor, null when it did not come. */
    public static Boolean known(Callable<Boolean> read) {
        try {
            return read.call();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Why nobody may write its level now, null when it is free. In the user's Boost the level means nothing, and any write of it turns the dynamic black
     * off for good (vendor libxgimi DB_OFF:setlumenslevel). What is not known counts as on.
     */
    public String held() {
        if (!Boolean.FALSE.equals(boost)) return "Boost " + (boost == null ? "unknown" : "on");
        if (!Boolean.FALSE.equals(dynamicBlack)) return "dynamic black " + (dynamicBlack == null ? "unknown" : "on");
        return null;
    }

    /** There is something to lower: the level is one of the vendor's, and above {@code target}. */
    public boolean isAbove(int target) { return level > target && level >= LOWEST && level <= HIGHEST; }

    /** The nearest level that the vendor takes. */
    public static int level(int wanted) { return Math.max(LOWEST, Math.min(HIGHEST, wanted)); }
}
