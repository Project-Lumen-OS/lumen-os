// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.ArrayList;
import java.util.List;

/** What a curve of the equalizer is for the {@link Vendor}: 13 bands, then on. */
final class PeqCalls {
    static final String ON = "51(1)", OFF = "51(0)";
    private static final int BANDS = 13;

    private PeqCalls() {}

    static List<String> curve(int[] hz, int... tenths) {
        List<String> out = new ArrayList<>();
        for (int b = 0; b < BANDS; b++) {
            out.add("50(" + (b + 1) + ", " + (b < hz.length ? tenths[b] + ", " + hz[b] : "0, 1000") + ", 10)");
        }
        out.add(ON);
        return out;
    }

    /** A vendor that takes every write of the equalizer. */
    static void taken() {
        Vendor.ANSWERS.put("50", 1);
        Vendor.ANSWERS.put("51", 1);
    }

    /** Only the writes among {@code calls}. */
    static List<String> writes(List<String> calls) {
        List<String> out = new ArrayList<>(calls);
        out.removeIf(c -> !c.startsWith("50(") && !c.startsWith("51("));
        return out;
    }
}
