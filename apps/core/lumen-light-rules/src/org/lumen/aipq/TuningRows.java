// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.List;
import java.util.function.Predicate;

/** The "key value" rows of a tuning file, # starts a comment. A missing, unknown or out of range value keeps its default. */
final class TuningRows {
    /** What the value of a key may be. */
    record Key(String name, int min, int max) { }

    private final String file;
    private final List<String> bad;

    /** What is wrong in {@code file} goes to {@code bad}. */
    TuningRows(String file, List<String> bad) {
        this.file = file;
        this.bad = bad;
    }

    void bad(String what) { bad.add(file + ": " + what); }

    /** Reads {@code rows} into {@code values}, in the order of {@code keys}; {@code other} takes a row (its words) of its own kind. */
    int[] read(Iterable<String> rows, List<Key> keys, int[] values, Predicate<String[]> other) {
        for (String raw : rows) {
            String row = raw.replaceAll("#.*", "").trim();
            if (row.isEmpty()) continue;
            String[] kv = row.split("\\s+");
            if (other.test(kv)) continue;
            int i = 0;
            while (i < keys.size() && !keys.get(i).name.equals(kv[0])) i++;
            if (i == keys.size() || kv.length != 2) {
                bad(row);
                continue;
            }
            try {
                int n = Integer.parseInt(kv[1]);
                if (n < keys.get(i).min || n > keys.get(i).max) bad(kv[0] + " out of range: " + n);
                else values[i] = n;
            } catch (NumberFormatException e) {
                bad(row);
            }
        }
        return values;
    }

    /** The numbers behind the kind and the name of a row "kind name n n ..", null (and a line in {@link #bad}) when it is no such row. */
    int[] numbers(String[] kv, int count) {
        if (kv.length == count + 2 && kv[1].matches("[a-z_]+")) {
            try {
                int[] out = new int[count];
                for (int i = 0; i < count; i++) out[i] = Integer.parseInt(kv[i + 2]);
                return out;
            } catch (NumberFormatException e) {
                // named below
            }
        }
        bad(String.join(" ", kv));
        return null;
    }
}
