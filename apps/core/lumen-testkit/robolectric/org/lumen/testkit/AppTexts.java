// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.NodeList;

/** The texts of an app as they stand in its res folder, for {@link NamedResources#texts}: a test that measures what people read. */
public final class AppTexts {
    private static final String ALIAS = "@string/";
    private static final Pattern VALUE = Pattern.compile("%(\\d+\\$)?[sd]");

    private AppTexts() {}

    /** The languages that have {@code file}: "" is values/, "pt-rBR" values-pt-rBR/. */
    public static List<String> languages(File res, String file) {
        List<String> out = new ArrayList<>();
        for (File d : res.listFiles()) {
            if (new File(d, file).isFile()) out.add(d.getName().replaceFirst("^values-?", ""));
        }
        out.sort(null);
        return out;
    }

    /** The texts of {@code file} in {@code language}, and nothing in place of one that it does not have. */
    public static Map<String, String> of(File res, String file, String language) throws Exception {
        Map<String, String> out = new TreeMap<>();
        NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File(folder(res, language), file)).getElementsByTagName("string");
        for (int i = 0; i < all.getLength(); i++) {
            out.put(all.item(i).getAttributes().getNamedItem("name").getNodeValue(),
                    all.item(i).getTextContent().replace("\\'", "'").replace("\\\"", "\""));
        }
        return out;
    }

    /** Every text of an app made of these res folders as Android shows it in {@code language}: aliases followed, English for what is missing. */
    public static Map<String, String> shown(String language, File... res) throws Exception {
        Map<String, String> all = new TreeMap<>();
        for (String l : language.isEmpty() ? List.of("") : List.of("", language)) {
            for (File r : res) {
                File[] files = folder(r, l).listFiles((d, name) -> name.endsWith(".xml"));
                if (files == null) continue;
                Arrays.sort(files);
                for (File f : files) all.putAll(of(r, f.getName(), l));
            }
        }
        for (Map.Entry<String, String> e : all.entrySet()) {
            for (int n = 0; n < 5 && e.getValue().startsWith(ALIAS); n++) {
                String text = all.get(e.getValue().substring(ALIAS.length()));
                if (text == null) throw new IllegalArgumentException(e.getKey() + " is " + e.getValue() + ", which none of the folders has");
                e.setValue(text);
            }
        }
        return all;
    }

    /** The name of each text in place of its words, with the values that it is given: "files_free_of 38 GB, 95 GB", for a test that asks what is said. */
    public static Map<String, String> names(Map<String, String> texts) {
        Map<String, String> out = new TreeMap<>();
        for (Map.Entry<String, String> e : texts.entrySet()) {
            TreeSet<String> values = new TreeSet<>();
            for (Matcher m = VALUE.matcher(e.getValue()); m.find(); ) values.add(m.group());
            out.put(e.getKey(), values.isEmpty() ? e.getKey() : e.getKey() + " " + String.join(", ", values));
        }
        return out;
    }

    private static File folder(File res, String language) { return new File(res, language.isEmpty() ? "values" : "values-" + language); }
}
