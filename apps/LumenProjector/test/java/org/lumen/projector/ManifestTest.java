// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
            KEYS = "org.lumen.remote.keys.KeyBindActivity", TEXT = "org.lumen.projector.panel.TextEditActivity",
            SUPPORT = "org.lumen.projector.panel.SupportActivity", P = "org.lumen.projector.action.";
    /** The finished manifest of the projector app of each model, as its package gets it. */
    private static final File MANIFESTS = new File(System.getProperty("projector.manifests"));
    private static final String MT9681 = "org.lumen.x50.projector";

    /** The manifests of all models, or only those of the MT9681. Models with the same one count once. */
    private static List<File> projectors(boolean mt9681) throws Exception {
        Map<String, File> out = new TreeMap<>();
        for (File model : MANIFESTS.listFiles()) {
            File m = new File(model, "LumenProjector.xml");
            if (m.isFile() && (!mt9681 || packageOf(m).equals(MT9681))) out.putIfAbsent(Files.readString(m.toPath()), m);
        }
        assertThat(out).isNotEmpty();
        return new ArrayList<>(out.values());
    }

    private static List<File> projectors() throws Exception { return projectors(false); }

    private static String packageOf(File m) throws Exception { return all(m, "manifest").get(0).getAttribute("package"); }

    private static File file(String path) { return new File(System.getProperty("lumen.root"), path); }

    private static List<Element> all(File path, String tag) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        NodeList l = f.newDocumentBuilder().parse(path).getElementsByTagName(tag);
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < l.getLength(); i++) out.add((Element) l.item(i));
        return out;
    }

    private static String of(Element e, String attribute) { return e.getAttributeNS(ANDROID, attribute); }

    private static Element activity(File path, String name) throws Exception {
        String own = packageOf(path);
        for (Element a : all(path, "activity")) if (full(own, of(a, "name")).equals(name)) return a;
        throw new AssertionError(path + " does not declare " + name);
    }

    @Test
    public void everyProjectorAppHasTheScreensThatTheMenuStarts() throws Exception {
        for (File m : projectors()) {
            Element back = activity(m, RETURN);
            assertWithMessage(m + ": BACK has to come back to it").that(of(back, "noHistory")).isNotEqualTo("true");
            assertWithMessage(m + ": a new system language must not restart it").that(of(back, "configChanges").split("\\|")).asList().contains("locale");
            assertWithMessage(m + ": a task of its own").that(of(back, "taskAffinity")).isEqualTo("org.lumen.projector.screenreturn");
            assertWithMessage(m + ": a task of its own, BACK leads to the menu").that(of(activity(m, KEYS), "taskAffinity")).isEqualTo("org.lumen.remote.keybind");
            activity(m, TEXT);
            activity(m, SUPPORT);
        }
    }

    /** The way out of LumenEyeGuard's cover: without its window the gear key does nothing there, and only this app may open it. */
    @Test
    public void theMt9681AppHasTheWindowOfTheEyeCard() throws Exception {
        for (File m : projectors(true)) {
            Element card = activity(m, "org.lumen.projector.eye.EyeCardActivity");
            assertWithMessage("a cover under it stays on").that(of(card, "theme")).isEqualTo(of(activity(m, "org.lumen.projector.ui.PanelActivity"), "theme"));
            assertWithMessage("other apps").that(of(card, "exported")).isEqualTo("false");
            assertWithMessage("a task of its own").that(of(card, "taskAffinity")).isEqualTo("org.lumen.x50.projector.eye");
        }
    }

    /** The actions of the remote's keys arrive where the menu requests do; each family has one receiver for both. */
    @Test
    public void theReceiverOfTheMenuRequestsTakesTheKeysToo() throws Exception {
        for (File m : projectors()) {
            int found = 0;
            for (Element r : all(m, "receiver")) {
                List<String> actions = new ArrayList<>();
                NodeList l = r.getElementsByTagName("action");
                for (int i = 0; i < l.getLength(); i++) actions.add(of((Element) l.item(i), "name"));
                if (!actions.contains(P + "SHOW_PANEL")) continue;
                found++;
                assertWithMessage(m.getPath()).that(actions).containsAtLeast(P + "PICTURE_PRO", P + "BRIGHTNESS", P + "GAME_MODE", P + "GAME_MENU");
                assertWithMessage(m.getPath()).that(of(r, "permission")).isEqualTo("org.lumen.projector.permission.SHOW_PANEL");
            }
            assertWithMessage(m.getPath()).that(found).isEqualTo(1);
        }
    }

    /**
     * This app can come from the Store to an image that is older, whose framework sends the keys of the remote and whose HDMI app asks
     * for the next source by the names of these classes. Nobody else may send a key.
     */
    @Test
    public void olderImagesFindTheReceiversThatTheyName() throws Exception {
        for (File m : projectors()) {
            List<String> receivers = names(m, "receiver");
            boolean mt9681 = packageOf(m).equals(MT9681);
            assertWithMessage(m.getPath()).that(receivers).contains(packageOf(m) + ".KeyReceiver");
            assertWithMessage(m.getPath()).that(receivers).contains(mt9681 ? MT9681 + ".SourceReceiver" : "org.lumen.projector.source.SourceRequestReceiver");
            assertWithMessage(m.getPath()).that(packageOf(m)).isAnyOf(MT9681, "org.lumen.projector");
        }
        assertThat(projectors(true)).isNotEmpty();
    }

    /** One process for every projector app, and the two boot broadcasts that it waits for. */
    @Test
    public void everyProjectorAppRunsTheOneProcess() throws Exception {
        for (File m : projectors()) {
            assertWithMessage(m.getPath()).that(full(packageOf(m), of(all(m, "application").get(0), "name"))).isEqualTo("org.lumen.projector.App");
            assertWithMessage(m.getPath()).that(of(all(m, "application").get(0), "persistent")).isEqualTo("true");
            assertWithMessage(m.getPath()).that(names(m, "receiver")).contains("org.lumen.projector.BootReceiver");
        }
    }

    private static String full(String own, String name) { return name.startsWith(".") ? own + name : name; }

    /** The names of all {@code tag}, a class in full. */
    private static List<String> names(File path, String tag) throws Exception {
        List<String> out = new ArrayList<>();
        String own = packageOf(path);
        for (Element e : all(path, tag)) out.add(full(own, of(e, "name")));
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
                {"devices/g0058/apps/updater/AndroidManifest.xml", "OTA_STATE"}, {"apps/setup/AndroidManifest.xml", "SETUP_BRIDGE"}};
        for (String[] a : asks) {
            List<String> holds = names(file(a[0]), "uses-permission");
            for (int i = 1; i < a.length; i++) assertWithMessage(a[0]).that(holds).contains("org.lumen.projector.permission." + a[i]);
            boolean sees = holds.contains("android.permission.QUERY_ALL_PACKAGES");
            for (Element q : all(file(a[0]), "queries")) {
                NodeList l = q.getElementsByTagName("action");
                for (int i = 0; i < l.getLength(); i++) sees |= of((Element) l.item(i), "name").equals(P + "SHOW_PANEL");
            }
            assertWithMessage(a[0] + ": sees the projector app").that(sees).isTrue();
        }
    }

    /** Every request arrives at one receiver, and only from an app with the signature of the image. */
    @Test
    public void theProjectorAppAnswersOnlyItsOwnFamily() throws Exception {
        for (File m : projectors()) {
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
                boolean always = ask.equals("SHOW_SOURCE");
                assertWithMessage(m + " " + ask).that(found).isAnyOf(always ? 1 : 0, 1);
                if (found == 0) continue;
                for (Element d : all(m, "permission")) {
                    if (of(d, "name").equals(permission)) assertWithMessage(m + " " + ask).that(of(d, "protectionLevel")).isEqualTo("signature");
                }
                assertWithMessage(m.getPath()).that(names(m, "permission")).contains(permission);
            }
        }
    }

    /**
     * Lumen Setup hears of the remote and has the home screen switched under this one address, whoever made the projector. The first images for the JMGO had
     * nothing there: the setup said "Remote not found" to a user who steered it with that remote, and at its end that the home screen could not be switched.
     */
    @Test
    public void everyProjectorAppAnswersTheFirstSetup() throws Exception {
        String permission = "org.lumen.projector.permission.SETUP_BRIDGE";
        for (File m : projectors()) {
            int found = 0;
            for (Element p : all(m, "provider")) {
                if (!Arrays.asList(of(p, "authorities").split(";")).contains("org.lumen.projector.setupbridge")) continue;
                found++;
                assertWithMessage(m.getPath()).that(of(p, "permission")).isEqualTo(permission);
                assertWithMessage(m.getPath()).that(of(p, "exported")).isEqualTo("true");
                assertWithMessage(m.getPath()).that(of(p, "enabled")).isNotEqualTo("false");
            }
            assertWithMessage(m + ": the bridge of the first setup").that(found).isEqualTo(1);
            for (Element d : all(m, "permission")) {
                if (of(d, "name").equals(permission)) assertWithMessage(m.getPath()).that(of(d, "protectionLevel")).isEqualTo("signature");
            }
            assertWithMessage(m.getPath()).that(names(m, "permission")).contains(permission);
        }
    }

    /** The microphone key of the remote opens Home's voice search; no app without the signature of the image can start it. */
    @Test
    public void theMicrophoneKeyReachesHome() throws Exception {
        File home = file("apps/home/AndroidManifest.xml");
        String mic = "org.lumen.home.permission.MIC";
        for (File m : projectors()) assertWithMessage(m.getPath()).that(names(m, "uses-permission")).contains(mic);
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
