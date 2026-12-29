// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Words that an app says are likely (RecognizerIntent.EXTRA_BIASING_STRINGS), as the recogniser takes them: only in the letters of its
 * language, for it refuses all of them because of one that it cannot write. Plain Java.
 */
final class Hints {
    /** Each one costs time at every step. */
    static final int MOST = 200;

    private Hints() {}

    static String of(List<String> said, Language language) {
        if (said == null) return "";
        Set<String> out = new LinkedHashSet<>();
        for (String s : said) {
            if (s == null || out.size() == MOST) continue;
            String t = s.toLowerCase(Locale.ROOT).replaceAll("[-_.,:!?]+", " ").replaceAll("\\s+", " ").trim();
            if (t.length() < 3 || !t.matches(language == Language.RU ? "[а-яё ]+" : "[a-z' ]+")) continue;
            out.add(language.capitals ? t.toUpperCase(Locale.ROOT) : t);
        }
        return String.join("/", out);
    }
}
