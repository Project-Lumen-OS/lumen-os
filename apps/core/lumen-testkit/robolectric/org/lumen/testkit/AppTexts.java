// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.NodeList;

/** The texts of an app as they stand in its res folder, for {@link NamedResources#texts}: a test that measures what people read. */
public final class AppTexts {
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
                .parse(new File(res, (language.isEmpty() ? "values/" : "values-" + language + "/") + file)).getElementsByTagName("string");
        for (int i = 0; i < all.getLength(); i++) {
            out.put(all.item(i).getAttributes().getNamedItem("name").getNodeValue(),
                    all.item(i).getTextContent().replace("\\'", "'").replace("\\\"", "\""));
        }
        return out;
    }
}
