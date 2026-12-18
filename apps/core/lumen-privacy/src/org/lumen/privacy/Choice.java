// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.privacy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The statistics choice made in Lumen OS Live before a system starts for the first time, carried to that system's
 * first start so that, when it is off, nothing is sent from the first boot on:
 * <ul>
 * <li>stock side -> Lumen OS Live: the Live app's root job writes /metadata/lumen_choice (the stock system and the
 *     DSU share /metadata);</li>
 * <li>Lumen OS Live -> the installed system: the permanent install writes the same text into misc at
 *     {@link #MISC_OFFSET} (the recovery wipe after the install clears /data and /metadata, not misc).</li>
 * </ul>
 * The vendor image's lumen_carry.sh (step choice) reads the right one at post-fs-data, sets {@link #STATS_PROP} and removes the source.
 * StatisticsConsent uses that property as the default until the shared switch has a saved value.
 */
public final class Choice {
    private Choice() {}

    public static final String STATS_PROP = "persist.lumen.choice.stats";
    public static final String MAGIC = "LUMEN-CHOICE-V1\n";
    /** misc+48 KiB: in the system space of misc (32..64 KiB), after the 64-byte Virtual A/B message at 32 KiB */
    public static final int MISC_OFFSET = 48 * 1024, MISC_SIZE = 64;

    /** The statistics default of a system without a saved switch: the carried "0" / "1", else fallback. */
    public static boolean statsDefault(String carried, boolean fallback) {
        String v = carried == null ? "" : carried.trim();
        if (v.equals("0")) return false;
        if (v.equals("1")) return true;
        return fallback;
    }

    /** The text of the choice: the magic line and stats=0|1. */
    public static String text(boolean stats) {
        return MAGIC + "stats=" + (stats ? "1" : "0") + "\n";
    }

    /** The misc block: the text, zero padded to MISC_SIZE. */
    public static byte[] miscBlock(boolean stats) {
        return Arrays.copyOf(text(stats).getBytes(StandardCharsets.US_ASCII), MISC_SIZE);
    }

    /** The statistics choice of a misc block or file: Boolean, or null when it is not a choice block. */
    public static Boolean read(byte[] b) {
        if (b == null) return null;
        for (boolean s : new boolean[] {true, false}) {
            byte[] want = text(s).getBytes(StandardCharsets.US_ASCII);
            if (b.length < want.length) continue;
            if (!Arrays.equals(Arrays.copyOf(b, want.length), want)) continue;
            for (int i = want.length; i < Math.min(b.length, MISC_SIZE); i++) if (b[i] != 0 && b[i] != '\n') return null;
            return s;
        }
        return null;
    }
}
