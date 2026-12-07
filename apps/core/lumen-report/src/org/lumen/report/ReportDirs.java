// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The work folders of problem reports in the app's cache (report/run&lt;N&gt; of the report screen, report_auto of the
 * automatic reports). Since a report carries the kept starts they hold folders too (boots/start-N/..., BootLogs), and
 * a folder is deleted only when it is empty: the old flat delete left boots/ behind, so the work folder stayed, the
 * next {@code mkdirs()} of the same name answered false and the report failed before it began ("report failed
 * (COLLECT): no dir .../report/run1" on the first report of every app start, LR-91FGEB and LR-M83W76; report_auto
 * never came back, so no automatic report left a unit after its first one with the kept starts). Plain Java.
 */
final class ReportDirs {
    private ReportDirs() {}

    /**
     * Deletes {@code d} and everything under it; a link is deleted itself, never followed. Returns what could not be
     * deleted (empty when {@code d} is gone or never was).
     */
    static List<File> deleteTree(File d) {
        List<File> left = new ArrayList<>();
        if (d != null) delete(d, left);
        return left;
    }

    private static void delete(File f, List<File> left) {
        if (!Files.isSymbolicLink(f.toPath())) {
            File[] in = f.listFiles();
            if (in != null) for (File x : in) delete(x, left);
        }
        if (!f.delete() && (f.exists() || Files.isSymbolicLink(f.toPath()))) left.add(f);
    }
}
