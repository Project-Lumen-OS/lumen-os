// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What a part of the app has to say in every report by itself, such as what the guard over the heat has found: a file of the report, and who writes its text when one is
 * made. The parts and the reports share the process. Any thread.
 */
public final class ReportTexts {
    private static final Map<String, Supplier<String>> ALL = Collections.synchronizedMap(new LinkedHashMap<>());

    private ReportTexts() {}

    /** {@code file}: its name in the report, such as heat.txt. {@code text} is asked on the thread that makes the report. */
    public static void add(String file, Supplier<String> text) { ALL.put(file, text); }

    /** One that fails is a line of the summary and keeps nothing from the others. */
    static void into(ReportDraft r) {
        Map<String, Supplier<String>> all;
        synchronized (ALL) {
            all = new LinkedHashMap<>(ALL);
        }
        all.forEach((file, text) -> {
            try {
                r.text(file, text.get());
            } catch (RuntimeException e) {
                r.note(file + ": failed (" + e.getClass().getSimpleName() + ")");
            }
        });
    }
}
