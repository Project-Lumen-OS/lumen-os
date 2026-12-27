// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.ArrayList;
import java.util.List;

/**
 * One line of a table that a module brings ({@link CoreProtocol#ROWS_ASSET}, {@link CoreProtocol#PLACES_ASSET},
 * {@link CoreProtocol#KMOD_ASSET}): its number in the file and its words, with blanks between them.
 */
public record Line(int number, String[] words) {
    /** The lines of {@code text}, none of null. What stands behind a '#' and a line without a word are left out. */
    public static List<Line> of(String text) {
        List<Line> out = new ArrayList<>();
        String[] lines = text == null ? new String[0] : text.split("\n", -1);
        for (int n = 0; n < lines.length; n++) {
            String line = lines[n].split("#", 2)[0].trim();
            if (!line.isEmpty()) out.add(new Line(n + 1, line.split("[ \t]+")));
        }
        return out;
    }

    /** The words behind the first {@code n}. */
    public List<String> after(int n) { return List.of(words).subList(Math.min(n, words.length), words.length); }
}
