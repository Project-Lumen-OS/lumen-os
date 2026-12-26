// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.lumen.hal.GmpfModel;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** What Android is told of the app, by its finished manifest on every model that has it. */
final class ManifestTest {
    private Element manifest;

    private interface Check { void run(); }

    private void everyModel(Check check) throws Exception {
        for (GmpfModel model : GmpfModel.all()) {
            File file = new File(System.getProperty("lumen.manifests"), model.codename + "/LumenEyeGuard.xml");
            manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getDocumentElement();
            check.run();
        }
    }

    private List<Element> all(String tag) {
        NodeList found = manifest.getElementsByTagName(tag);
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < found.getLength(); i++) out.add((Element) found.item(i));
        return out;
    }

    private static String of(Element e, String attribute) { return e.getAttribute("android:" + attribute); }

    /** The vendor waits for its boot signal while the projector still asks for the PIN, and the watch must not end with the memory of other apps. */
    @Test
    void androidStartsItBeforeTheFirstUnlockAndKeepsIt() throws Exception {
        everyModel(() -> {
            Element app = all("application").get(0);
            assertThat(of(app, "directBootAware")).isEqualTo("true");
            assertThat(of(app, "persistent")).isEqualTo("true");
        });
    }

    /** The switch and the mode of eye protection belong to the menu alone. Beside its start it may end a screensaver, which lies over any window. */
    @Test
    void itMayDoNothingButStartAndEndAScreensaver() throws Exception {
        everyModel(() -> {
            assertThat(all("permission")).isEmpty();
            List<String> asked = new ArrayList<>();
            for (Element p : all("uses-permission")) asked.add(of(p, "name"));
            assertThat(asked).containsExactly("android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.READ_DREAM_STATE",
                    "android.permission.WRITE_DREAM_STATE");
        });
    }

    @Test
    void noOtherAppOpensOrClosesTheCover() throws Exception {
        everyModel(() -> {
            List<String> open = new ArrayList<>();
            for (String kind : new String[] {"activity", "activity-alias", "service", "receiver", "provider"}) {
                for (Element c : all(kind)) if (!of(c, "exported").equals("false")) open.add(of(c, "name"));
            }
            assertThat(open).hasSize(1);
            assertThat(open.get(0)).endsWith(".BootReceiver");
        });
    }
}
