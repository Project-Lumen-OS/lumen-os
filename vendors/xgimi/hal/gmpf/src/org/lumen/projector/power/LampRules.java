// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/**
 * Which lamp levels (1..10) Lumen may write back. Lumen lowers the level in two places (dream/DreamLamp for a
 * screensaver, TimerLamp before the sleep timer fires) and gives the user's level back only when the level it reads
 * is one it produced itself, so a level the user or the vendor set meanwhile is never overwritten. Plain Java.
 */
public final class LampRules {
    private LampRules() {}

    /** The screensaver dim: a level at or below the dim level is ours (the sleep-timer fade may have lowered it more). */
    public static boolean dreamOwns(int level, int dimLevel) {
        return level >= 1 && level <= dimLevel;
    }

    /** The sleep-timer fade: a level inside [target, saved) is one of its steps. */
    public static boolean fadeOwns(int level, int target, int saved) {
        return level >= target && level < saved;
    }
}
