// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The calls of a vendor as one stock firmware numbers them, out of a folder of vendors/xgimi/hal-tables: what a number means to that vendor. */
public final class StockCalls {
    private static final Map<String, StockCalls> READ = new ConcurrentHashMap<>();

    /** "GmTvManager 33" to "setPictureMode". */
    public final Map<String, String> names = new HashMap<>();
    /** The hash that the interface gives, or the SHA-256 of a library whose interface gives none. */
    public final String answer;

    /** {@code firmware}: a line in the firmwares.tsv of the folder {@code table}. */
    public static StockCalls of(String table, String firmware) { return READ.computeIfAbsent(table + " " + firmware, x -> new StockCalls(table, firmware)); }

    private StockCalls(String table, String firmware) {
        String[] own = lines(table, "firmwares.tsv").stream().filter(l -> l[0].equals(firmware)).findFirst().orElseThrow(() -> new IllegalArgumentException(table + " has no firmware " + firmware));
        answer = own[2];
        List<String[]> calls = lines(table, "codes.tsv");
        int number = Arrays.asList(calls.get(0)).indexOf(own[1]);
        for (String[] w : calls.subList(1, calls.size())) if (!w[number].equals("-")) names.put(w[0] + " " + w[number], w[1]);
    }

    /** The first one has the names of the columns. */
    private static List<String[]> lines(String table, String file) {
        try {
            return Files.readAllLines(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/hal-tables", table, file)).stream().filter(l -> !l.startsWith("#")).map(l -> l.split("\t")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
