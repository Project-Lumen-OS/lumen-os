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

    /** The way out of LumenEyeGuard's cover: without its window the gear key does nothing there, and only this app may open it. */
    @Test
    public void theMt9681AppHasTheWindowOfTheEyeCard() throws Exception {
        Element card = activity(WHOLE[1], ".EyeCardActivity");
        assertWithMessage("a cover under it stays on").that(of(card, "theme")).isEqualTo(of(activity(WHOLE[1], "org.lumen.projector.ui.PanelActivity"), "theme"));
        assertWithMessage("other apps").that(of(card, "exported")).isEqualTo("false");
        assertWithMessage("a task of its own").that(of(card, "taskAffinity")).isEqualTo("org.lumen.x50.projector.eye");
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

    /**
     * This app can come from the Store to an image that is older, whose framework sends the keys of the remote and whose HDMI app asks
     * for the next source by the names of these classes. Nobody else may send a key.
     */
    @Test
    public void olderImagesFindTheReceiversThatTheyName() throws Exception {
        for (String m : WHOLE) {
            List<String> receivers = names(m, "receiver");
            assertWithMessage(m).that(receivers).contains(".KeyReceiver");
            assertWithMessage(m).that(receivers).contains(m.equals(WHOLE[1]) ? ".SourceReceiver" : ".source.SourceRequestReceiver");
        }
        assertWithMessage("the package that they name").that(all(WHOLE[1], "manifest").get(0).getAttribute("package")).isEqualTo("org.lumen.x50.projector");
    }

    /** One process for every projector app, and the two boot broadcasts that it waits for. */
    @Test
    public void everyProjectorAppRunsTheOneProcess() throws Exception {
        for (String m : WHOLE) {
            String own = all(m, "manifest").get(0).getAttribute("package");
            assertWithMessage(m).that(full(own, of(all(m, "application").get(0), "name"))).isEqualTo("org.lumen.projector.App");
            assertWithMessage(m).that(of(all(m, "application").get(0), "persistent")).isEqualTo("true");
            List<String> receivers = new ArrayList<>();
            for (String r : names(m, "receiver")) receivers.add(full(own, r));
            assertWithMessage(m).that(receivers).contains("org.lumen.projector.BootReceiver");
        }
    }

    private static String full(String own, String name) { return name.startsWith(".") ? own + name : name; }

    private static List<String> names(String path, String tag) throws Exception {
        List<String> out = new ArrayList<>();
        for (Element e : all(path, tag)) out.add(of(e, "name"));
        return out;
    }

    /**
     * What the other Lumen apps ask of the projector app (lumen-system ProjectorApp). Android drops a request without a word when the
     * app that sends it does not hold the permission, or does not see the projector app: the HDMI settings opened nothing that way.
     */
    @Test
    public void theOtherAppsMayAskTheProjectorApp() throws Exception {
        String[][] asks = {{"apps/home/AndroidManifest.xml", "SHOW_PANEL", "SET_LAUNCHER"},
                {"apps/tvinput/AndroidManifest.xml", "SHOW_PANEL", "SHOW_SOURCE", "NOTIFY", "HDMI_EVENT"},
                {"apps/store/AndroidManifest.xml", "SHOW_PANEL"}, {"apps/updater/AndroidManifest.xml", "OTA_STATE"},
                {"devices/g0058/apps/updater/AndroidManifest.xml", "OTA_STATE"}};
        for (String[] a : asks) {
            List<String> holds = names(a[0], "uses-permission");
            for (int i = 1; i < a.length; i++) assertWithMessage(a[0]).that(holds).contains("org.lumen.projector.permission." + a[i]);
            boolean sees = holds.contains("android.permission.QUERY_ALL_PACKAGES");
            for (Element q : all(a[0], "queries")) {
                NodeList l = q.getElementsByTagName("action");
                for (int i = 0; i < l.getLength(); i++) sees |= of((Element) l.item(i), "name").equals(P + "SHOW_PANEL");
            }
            assertWithMessage(a[0] + ": sees the projector app").that(sees).isTrue();
        }
    }

    /** Every request arrives at one receiver, and only from an app with the signature of the image. */
    @Test
    public void theProjectorAppAnswersOnlyItsOwnFamily() throws Exception {
        for (String m : WHOLE) {
            for (String ask : new String[] {"SHOW_PANEL", "SHOW_SOURCE", "SET_LAUNCHER", "NOTIFY", "OTA_STATE", "HDMI_EVENT"}) {
                String permission = "org.lumen.projector.permission." + ask;
                int found = 0;
                for (Element r : all(m, "receiver")) {
                    NodeList l = r.getElementsByTagName("action");
                    for (int i = 0; i < l.getLength(); i++) {
                        if (!of((Element) l.item(i), "name").equals(P + ask)) continue;
                        found++;
                        assertWithMessage(m + " " + ask).that(of(r, "permission")).isEqualTo(permission);
                        assertWithMessage(m + " " + ask).that(of(r, "exported")).isEqualTo("true");
                    }
                }
                boolean always = ask.equals("SHOW_PANEL") || ask.equals("SHOW_SOURCE");
                assertWithMessage(m + " " + ask).that(found).isAnyOf(always ? 1 : 0, 1);
                if (found == 0) continue;
                for (Element d : all(m, "permission")) {
                    if (of(d, "name").equals(permission)) assertWithMessage(m + " " + ask).that(of(d, "protectionLevel")).isEqualTo("signature");
                }
                assertWithMessage(m).that(names(m, "permission")).contains(permission);
            }
        }
    }

    /** The microphone key of the remote opens Home's voice search; no app without the signature of the image can start it. */
    @Test
    public void theMicrophoneKeyReachesHome() throws Exception {
        String home = "apps/home/AndroidManifest.xml", mic = "org.lumen.home.permission.MIC";
        for (String m : WHOLE) assertWithMessage(m).that(names(m, "uses-permission")).contains(mic);
        for (String tag : new String[] {"activity-alias", "receiver"}) {
            String action = "org.lumen.home.action." + (tag.equals("receiver") ? "MIC_UP" : "VOICE_SEARCH");
            int found = 0;
            for (Element e : all(home, tag)) {
                NodeList l = e.getElementsByTagName("action");
                for (int i = 0; i < l.getLength(); i++) {
                    if (!of((Element) l.item(i), "name").equals(action)) continue;
                    found++;
                    assertWithMessage(action).that(of(e, "permission")).isEqualTo(mic);
                }
            }
            assertWithMessage(action).that(found).isEqualTo(1);
        }
    }
}
