// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * What the shared menu starts by its class has to be declared by every projector app: Android refuses the rest, and the
 * user reads "could not do that". The Play 6 had no ScreenReturnActivity, and no Android page opened from its menu.
 */
public final class ManifestTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android", RETURN = "org.lumen.projector.ui.ScreenReturnActivity",
            KEYS = "org.lumen.remote.keys.KeyBindActivity", TEXT = "org.lumen.projector.panel.TextEditActivity", P = "org.lumen.projector.action.";
    /** The manifests that are whole files, and the patches of the first one. */
    private static final String[] WHOLE = {"apps/LumenProjector/core/AndroidManifest.xml", "apps/LumenProjector/host/activity/AndroidManifest.xml",
            "devices/g0058/app/LumenProjector.manifest.xml"};
    private static final String[] PATCHES = {"vendors/xgimi/lines/hb/app/LumenProjector.manifest.diff", "devices/kd11cn/app/LumenProjector.manifest.diff"};

    private static File file(String path) { return new File(System.getProperty("lumen.gsi"), path); }

    private static List<Element> all(String path, String tag) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        NodeList l = f.newDocumentBuilder().parse(file(path)).getElementsByTagName(tag);
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < l.getLength(); i++) out.add((Element) l.item(i));
        return out;
    }

    private static String of(Element e, String attribute) { return e.getAttributeNS(ANDROID, attribute); }

    private static Element activity(String path, String name) throws Exception {
        for (Element a : all(path, "activity")) if (of(a, "name").equals(name)) return a;
        throw new AssertionError(path + " does not declare " + name);
    }

    @Test
    public void everyProjectorAppHasTheScreensThatTheMenuStarts() throws Exception {
        for (String m : WHOLE) {
            Element back = activity(m, RETURN);
            assertWithMessage(m + ": BACK has to come back to it").that(of(back, "noHistory")).isNotEqualTo("true");
            assertWithMessage(m + ": a new system language must not restart it").that(of(back, "configChanges").split("\\|")).asList().contains("locale");
            assertWithMessage(m + ": a task of its own").that(of(back, "taskAffinity")).isEqualTo("org.lumen.projector.screenreturn");
            assertWithMessage(m + ": a task of its own, BACK leads to the menu").that(of(activity(m, KEYS), "taskAffinity")).isEqualTo("org.lumen.remote.keybind");
            activity(m, TEXT);
        }
        for (String m : PATCHES) {
            for (String line : Files.readAllLines(file(m).toPath())) {
                for (String name : new String[] {RETURN, KEYS, TEXT}) {
                    assertWithMessage(m).that(line.startsWith("-") && line.contains(name)).isFalse();
                }
            }
        }
    }

    /** The actions of the remote's keys arrive where the menu requests do; each family has one receiver for both. */
    @Test
    public void theReceiverOfTheMenuRequestsTakesTheKeysToo() throws Exception {
        for (String m : WHOLE) {
            int found = 0;
            for (Element r : all(m, "receiver")) {
                List<String> actions = new ArrayList<>();
                NodeList l = r.getElementsByTagName("action");
                for (int i = 0; i < l.getLength(); i++) actions.add(of((Element) l.item(i), "name"));
                if (!actions.contains(P + "SHOW_PANEL")) continue;
                found++;
                assertWithMessage(m).that(actions).containsAtLeast(P + "PICTURE_PRO", P + "BRIGHTNESS", P + "GAME_MODE", P + "GAME_MENU");
                assertWithMessage(m).that(of(r, "permission")).isEqualTo("org.lumen.projector.permission.SHOW_PANEL");
            }
            assertWithMessage(m).that(found).isEqualTo(1);
        }
    }
}
