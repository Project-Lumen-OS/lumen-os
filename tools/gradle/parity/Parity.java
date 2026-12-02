// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parity;

import java.io.FileWriter;
import java.io.IOException;

/**
 * assert_parity.py's run counter: each assertion call site K of an old harness and of its JUnit form gets its message
 * wrapped as {@code Parity.m(K, message)}, so every executed assertion is counted where it stands. The counts are
 * written to -Dparity.out at exit (old harnesses end in System.exit).
 */
public final class Parity {
    private static final int[] HITS = new int[1 << 16];

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(Parity::dump));
    }

    private Parity() {}

    public static String m(int k, String message) {
        synchronized (HITS) {
            HITS[k]++;
        }
        return message;
    }

    static void dump() {
        String out = System.getProperty("parity.out");
        if (out == null) return;
        try (FileWriter w = new FileWriter(out)) {
            for (int k = 0; k < HITS.length; k++) if (HITS[k] != 0) w.write(k + " " + HITS[k] + "\n");
        } catch (IOException e) {
            System.err.println("parity: " + e);
        }
    }
}
