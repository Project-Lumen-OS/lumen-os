// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The texts of the Updater by language: a button is translated, the title comes from the shared texts in every
 * language, and the two Chinese scripts stay apart.
 */
public final class UpdaterTextsTest {
    private static final String OWN = "apps/core/lumen-updater/res", SHARED = "apps/core/lumen-common-strings/res";

    /** The text {@code name} of a res folder by its folder ("values", "values-de"): what aapt2 puts into the app. */
    private static Map<String, String> text(String res, String name) throws Exception {
        Map<String, String> out = new TreeMap<>();
        File[] folders = new File(System.getProperty("lumen.root"), res).listFiles((d, n) -> n.startsWith("values"));
        for (File folder : folders) {
            for (File file : folder.listFiles((d, n) -> n.endsWith(".xml"))) {
                NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string");
                for (int i = 0; i < all.getLength(); i++) {
                    Element e = (Element) all.item(i);
                    if (!name.equals(e.getAttribute("name"))) continue;
                    assertWithMessage("%s twice in %s", name, folder).that(out.put(folder.getName(), e.getTextContent())).isNull();
                }
            }
        }
        return out;
    }

    @Test
    public void theCheckButtonIsTranslated() throws Exception {
        Map<String, String> button = text(OWN, "btn_check");
        assertThat(button.get("values")).ignoringCase().contains("check");
        assertThat(button.get("values-de")).containsMatch("(?i)prüf|such");
        String english = button.remove("values");
        assertThat(button.keySet()).containsAtLeast("values-de", "values-ru", "values-zh-rCN", "values-zh-rTW");
        button.forEach((folder, text) -> {
            assertWithMessage(folder).that(text).isNotEmpty();
            assertWithMessage(folder).that(text).isNotEqualTo(english);
        });
    }

    @Test
    public void simplifiedAndTraditionalChineseStayApart() throws Exception {
        Map<String, String> button = text(OWN, "btn_check");
        assertThat(button.get("values-zh-rCN")).contains("检");
        assertThat(button.get("values-zh-rTW")).contains("檢");
        assertThat(button).doesNotContainKey("values-zh");           // one of them for both
    }

    /** An own translation of the title would hide the shared one in that language. */
    @Test
    public void theTitleIsTheSharedTextInEveryLanguage() throws Exception {
        assertThat(text(OWN, "settings_title")).containsExactly("values", "@string/lumen_lumen_os_update");
        Map<String, String> title = text(SHARED, "lumen_lumen_os_update");
        assertThat(title.get("values")).isNotEmpty();
        assertThat(title.get("values-de")).isNotEmpty();
        assertThat(title.get("values-de")).isNotEqualTo(title.get("values"));
    }
}
