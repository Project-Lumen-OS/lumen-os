// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The English texts of the cards and the modules' rows, read from the tree's resource files (lumen-scopes and the three
 * modules) and formatted as Android formats them: a test's card says exactly what a unit in English shows.
 */
final class En implements Words {
    static final String[] FILES = {"apps/core/lumen-scopes/res/values/strings_scopes.xml",
            "apps/modules/waveform/res/values/strings.xml", "apps/modules/vectorscope/res/values/strings.xml",
            "apps/modules/picture-brightness/res/values/strings.xml"};
    static final En WORDS = new En();

    final Map<String, String> text = new HashMap<>();

    private En() {
        Pattern p = Pattern.compile("<string name=\"([a-z0-9_]+)\">(.*?)</string>");
        for (String f : FILES) {
            Matcher m = p.matcher(read(f));
            while (m.find()) text.put(m.group(1), m.group(2).replace("\\'", "'").replace("&amp;", "&"));
        }
    }

    static File tree(String path) { return new File(System.getProperty("lumen.gsi"), path); }

    static String read(String path) {
        try {
            return new String(Files.readAllBytes(tree(path).toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(path + ": " + e);
        }
    }

    @Override public String text(String key, Object... args) {
        String t = text.get(key);
        if (t == null) throw new IllegalArgumentException("no English text " + key);
        return String.format(Locale.ROOT, t, args);
    }
}
