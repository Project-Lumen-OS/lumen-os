// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The record of a native program that crashed. A report needs who it was, why and the stacks. The memory around the registers, the open files and
 * the end of the log that Android writes behind them hold whatever the program had in its hands, so they stay on the projector. Plain Java.
 */
final class Tombstone {
    private static final Pattern PROGRAM = Pattern.compile("(?m)^pid: .*>>> (\\S+) <<<");
    /** A native program of the image: SurfaceFlinger, the services of the vendor. An app is named by its package. */
    private static final Pattern OF_SYSTEM = Pattern.compile("/(system|system_ext|vendor|product|odm|apex)/.*");

    private Tombstone() {}

    /** Whether a native program of the image crashed. */
    static boolean ofSystem(String text) {
        Matcher m = PROGRAM.matcher(text);
        return m.find() && OF_SYSTEM.matcher(m.group(1)).matches();
    }

    /** {@code text} without what the program had in memory. A text that is no tombstone comes back as it is. */
    static String clean(String text) {
        if (!text.contains("\nbacktrace:") && !text.contains("\nmemory ")) return text;
        StringBuilder sb = new StringBuilder(text.length());
        boolean out = false;
        for (String line : text.split("\n", -1)) {
            if (line.startsWith("memory near ") || line.startsWith("memory map") || line.startsWith("open files:") || line.startsWith("--------- ")) {
                if (!out) sb.append("[the memory of the program is left out]\n");
                out = true;
            } else if (line.startsWith("--- --- ---") || line.startsWith("backtrace:") || line.startsWith("pid: ")) {
                out = false;
            }
            if (!out) sb.append(line).append('\n');
        }
        sb.setLength(Math.max(0, sb.length() - 1));
        return sb.toString();
    }
}
