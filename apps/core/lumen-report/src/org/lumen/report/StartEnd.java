// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

/**
 * How a start ended, as image/lumen_logkeep.sh (lk_end) finds it at the next one. The kernel keeps its log in memory, where it outlives every warm
 * start. So a start whose log is gone lost its power: a pulled plug, and no fault of the system. The script writes one line for each kept start into
 * {@link #FILE}, "&lt;boot id of the kernel&gt; &lt;word&gt;". Plain Java.
 */
enum StartEnd {
    /** The log is still there: the projector froze, the kernel stopped or something restarted it. */
    KEPT,
    /** No power while the picture was on. */
    POWER,
    /** No power after the kernel had gone to sleep. The record of the app still says UP then: the MT9681 sleeps some milliseconds after the screen goes off. */
    ASLEEP,
    /** The kernel left no log, and Android had stopped writing long before the kernel did: a freeze, and then the plug. */
    SILENT,
    /** An older image, a log that is switched off, or a projector whose memory keeps no log of the kernel. The clock says more then ({@link Alive#fault}). */
    UNKNOWN;

    static final String FILE = "/data/misc/lumen_logs/ends.txt";

    /** What {@code ends}, the text of {@link #FILE}, says about the start {@code boot}. */
    static StartEnd of(String ends, String boot) {
        if (ends == null || boot == null || boot.isEmpty()) return UNKNOWN;
        for (String line : ends.split("\n")) {
            if (!line.startsWith(boot + " ")) continue;
            String word = line.substring(boot.length() + 1).trim();
            for (StartEnd e : values()) if (e.name().toLowerCase(java.util.Locale.ROOT).equals(word)) return e;
        }
        return UNKNOWN;
    }

    /** Whether something went wrong. Without power nothing did, and nobody has to read a report about it. */
    boolean fault() {
        return this != POWER && this != ASLEEP;
    }
}
