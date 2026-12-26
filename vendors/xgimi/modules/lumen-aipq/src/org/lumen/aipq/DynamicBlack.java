// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The dynamic black of a stock that has it as one row of four steps (image_mode_set_dynamic_state: 0 off, 1 low, 2 medium, 3 high) with a slider that
 * tunes its level (image_mode_vibrant_correct). Lumen shows the switch, and the three levels and the slider under it. Plain Java.
 */
public final class DynamicBlack {
    /** The levels 1, 2 and 3 of the vendor. */
    private static final String[] LEVELS = {"low", "medium", "high"};
    public static final int LOW = 1, MEDIUM = 2, HIGH = 3;
    /** The ends of the slider, and its steps in one unit of the vendor's number: -0.02 to 0.02. */
    public static final int TUNING_MIN = -40, TUNING_MAX = 40;
    private static final double TUNING_SCALE = 2000.0;

    private DynamicBlack() {}

    /** The option of a level, null for one that is none. */
    public static String token(int level) { return isLevel(level) ? LEVELS[level - LOW] : null; }

    /** The level of an option, -1 for a word that is none. */
    public static int level(String token) {
        for (int i = 0; i < LEVELS.length; i++) if (LEVELS[i].equals(token)) return LOW + i;
        return -1;
    }

    public static boolean isLevel(int level) { return level >= LOW && level <= HIGH; }

    /** The place of the slider for the vendor's number, null for one outside of it. */
    public static Integer tuning(double vendor) {
        double at = vendor * TUNING_SCALE;
        return at > TUNING_MIN - 0.5 && at < TUNING_MAX + 0.5 ? (Integer) (int) Math.round(at) : null;
    }

    public static boolean isTuning(int step) { return step >= TUNING_MIN && step <= TUNING_MAX; }

    /** The vendor's number for a place of the slider. */
    public static double vendor(int step) { return step / TUNING_SCALE; }

    /** Whether the vendor may be sent this number. */
    public static boolean isVendor(double v) { return v >= vendor(TUNING_MIN) && v <= vendor(TUNING_MAX); }
}
