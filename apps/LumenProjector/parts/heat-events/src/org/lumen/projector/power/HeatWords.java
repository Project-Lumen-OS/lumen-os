// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import java.util.ArrayList;
import java.util.List;

/**
 * The events of a vendor's guard over the heat that end in the projector turning off: heat_events.tsv of the maker, where each row has its place in the stock. An event is one of them only
 * letter by letter, as the stock compares it. Every other one, also one of a newer firmware, turns nothing off.
 */
final class HeatWords {
    /** What the word means, and the seconds until the projector turns off. */
    record End(HeatFault fault, int seconds) { }

    /** {@code type} null: whatever the number of the event is. */
    private record Row(Integer type, String text, End end) { }

    private static final String HEAD = "type\ttext\tfault\tseconds\tsource", ANY = "-";
    private static final int COLUMNS = 5, LONGEST = 60;

    private final List<Row> rows;

    private HeatWords(List<Row> rows) { this.rows = rows; }

    /** IllegalArgumentException for a row that it does not understand: a table with a hole in it would leave a hot projector on. */
    static HeatWords parse(String table) {
        List<Row> rows = new ArrayList<>();
        boolean head = false;
        for (String line : table.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (!head) {
                if (!line.equals(HEAD)) throw new IllegalArgumentException("the columns are not " + HEAD + ": " + line);
                head = true;
                continue;
            }
            String[] c = line.split("\t", -1);
            if (c.length != COLUMNS || c[1].isEmpty() || c[4].isEmpty()) throw new IllegalArgumentException("not " + COLUMNS + " cells: " + line);
            int seconds = Integer.parseInt(c[3]);
            if (seconds < 1 || seconds > LONGEST) throw new IllegalArgumentException("seconds: " + line);
            Integer type = c[0].equals(ANY) ? null : Integer.valueOf(c[0]);
            for (Row r : rows) if (r.text.equals(c[1])) throw new IllegalArgumentException("twice: " + line);
            rows.add(new Row(type, c[1], new End(HeatFault.valueOf(c[2]), seconds)));
        }
        if (rows.isEmpty()) throw new IllegalArgumentException("no events");
        return new HeatWords(rows);
    }

    /** Null for an event that ends nothing. */
    End of(int type, String text) {
        for (Row r : rows) if (r.text.equals(text) && (r.type == null || r.type == type)) return r.end;
        return null;
    }
}
