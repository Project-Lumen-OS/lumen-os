// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.ArrayList;
import java.util.List;

/**
 * The notes of an offer (the manifest's changelog) as the update screen lists them: one item per line, a list mark
 * typed by the author (-, *, a bullet) dropped, blank lines skipped. A text of one line stays one paragraph. Pure.
 */
final class Changelog {
    private Changelog() {}

    /** The most notes lines the screen shows; the card ends with an ellipsis after them. */
    static final int MAX_LINES = 10;

    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String l : text.split("\r?\n")) {
            String t = l.trim();
            while (!t.isEmpty() && (t.charAt(0) == '-' || t.charAt(0) == '*' || t.charAt(0) == '\u2022')) {   // lumen-icons: not an icon (an author's list mark)
                t = t.substring(1).trim();
            }
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}
