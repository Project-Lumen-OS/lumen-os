// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The menu's own texts as its res folders have them. */
public final class Strings {
    private static final File RES = new File(System.getProperty("lumen.root"), "apps/core/lumen-menu/res");

    private Strings() {}

    /** The texts of every language by its folder: values, values-ar ... */
    public static Map<String, Map<String, String>> all() {
        Map<String, Map<String, String>> out = new TreeMap<>();
        for (File folder : RES.listFiles((d, name) -> name.startsWith("values"))) out.put(folder.getName(), of(folder.getName()));
        return out;
    }

    public static Map<String, String> of(String folder) {
        Map<String, String> out = new HashMap<>();
        try {
            for (File file : new File(RES, folder).listFiles((d, name) -> name.endsWith(".xml"))) {
                NodeList texts = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string");
                for (int i = 0; i < texts.getLength(); i++) out.put(((Element) texts.item(i)).getAttribute("name"), texts.item(i).getTextContent());
            }
        } catch (Exception e) {
            throw new IllegalStateException(folder, e);
        }
        return out;
    }
}
