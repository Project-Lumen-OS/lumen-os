// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import android.os.SystemProperties;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.parsers.DocumentBuilderFactory;

import org.json.JSONException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * What every updater does, whatever its target is, held to the facts of the target it was built with: which manifest an image reads, the switch
 * "Beta updates", what a check offers and what it never does (another edition, another projector, an older version), the rules of a
 * manifest, the first refusal of an install, the addresses of the guide and what the system knows about the app. Each target has a run
 * of its own with the classes of its updater (build.gradle.kts), and {@link Facts} has one row for each.
 */
public final class UpdaterTargetsTest {
    private static final String DOWNLOADS = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/";
    private static final String GUIDES = "https://github.com/Project-Lumen-OS/lumen-os/blob/main/";

    /** The facts of a target as an installed projector relies on them. */
    private enum Facts {
        /** The Z9X: a fixed release tag, and a beta file beside the one edition that is published. */
        Z9X("z9x", "z9x", "update-public-nogms.json", "update-public-beta.json",
                List.of("update-stable.json", "update-public.json"), "update-stable.json", true, "docs/install/hidl/", "blk_vbmeta_unknown"),
        /** The HB, the X50 line and the RS models: everything out of the image, and nothing without it. */
        NEUTRAL("hb", "z9x-hb", "update-hb-nogms.json", "update-hb-test.json",
                List.of("update-hb-lab.json", "update-x50-nogms.json"), "", false, "docs/install/", "blk_vbmeta_unknown"),
        /** The Play 6: out of the image too, and its own root side installs. The file update-play6.json is for the updaters before this one, which cannot do that. */
        PLAY6("play6", "play6", "update-play6-nogms.json", "update-play6-test.json",
                List.of("update-play6.json", "update-stable.json"), "", false, "docs/install/", "blk_probe");

        final String device, tag, stable, beta, fallback, guide, unprepared;
        /** Files of other editions that an image may name: each is read alone. */
        final List<String> alone;
        /** Without an address in the image the updater reads the published edition of its tag. */
        final boolean knowsItsManifest;

        Facts(String device, String release, String stable, String beta, List<String> alone, String fallback, boolean knowsItsManifest,
                String guide, String unprepared) {
            this.device = device;
            this.tag = DOWNLOADS + release + "/";
            this.stable = stable;
            this.beta = beta;
            this.alone = alone;
            this.fallback = fallback;
            this.knowsItsManifest = knowsItsManifest;
            this.guide = guide;
            this.unprepared = unprepared;
        }
    }

    private static final Facts F = Facts.valueOf(System.getProperty("lumen.target").toUpperCase(Locale.ROOT));
    private static final String STABLE = F.tag + F.stable, BETA = F.beta == null ? null : F.tag + F.beta;
    private static final String SHA = "0123456789abcdef".repeat(4);

    /** An installed image that reads {@code url} and is {@code version}, with the code that its release has. */
    private static void image(String url, String version) {
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put("ro.lumen.ota.device", F.device);
        if (url != null) SystemProperties.VALUES.put("ro.lumen.ota.manifest_url", url);
        SystemProperties.VALUES.put("ro.lumen.version", version);
        SystemProperties.VALUES.put("ro.lumen.version_code", String.valueOf(code(version)));
        SystemProperties.VALUES.put("ro.vendor.build.version.incremental", "v1.0.1");
    }

    private static int code(String version) { return VersionScheme.O1.code(version); }

    private static String channel(String file) { return file.substring("update-".length(), file.length() - ".json".length()); }

    /** What a check answers to a manifest of {@code file} with {@code version}: "ok" or the name of the text. */
    private static String offer(String file, String version, String... firmware) {
        Preflight.Block b = Preflight.applicable(1, F.device, channel(file), Arrays.asList(firmware), code(version), 0);
        return b == null ? "ok" : b.res;
    }

    @BeforeEach
    void aFreshStart() {
        SystemProperties.SETS.clear();
        SystemProperties.DENY.clear();
        Ota.setBeta(null);
        image(STABLE, "1.0.10");
    }

    @Test
    void theImageNamesTheManifest() {
        assertThat(Ota.device()).isEqualTo(F.device);
        for (String file : F.alone) {
            image(F.tag + file, "1.0.10");
            assertWithMessage(file).that(Ota.manifestUrl()).isEqualTo(F.tag + file);
        }
        // An address that is missing or not safe is not read.
        String without = F.knowsItsManifest ? STABLE : "";
        image(null, "1.0.10");
        assertThat(Ota.manifestUrl()).isEqualTo(without);
        image("http://example.org/" + F.stable, "1.0.10");
        assertThat(Ota.manifestUrl()).isEqualTo(without);
    }

    /** The name of the file is what a USB stick has to hold, and the channel that a manifest has to name. */
    @Test
    void theFileOfAnAddress() {
        for (String file : F.alone) assertThat(Ota.channelFile(F.tag + file)).isEqualTo(file);
        assertThat(Ota.channelFile(STABLE)).isEqualTo(F.stable);
        assertThat(Ota.channelFile(STABLE + "?x=1")).isEqualTo(F.stable);
        for (String none : new String[] {F.tag + "latest.json", F.tag, "", null})
            assertWithMessage("%s", none).that(Ota.channelFile(none)).isEqualTo(F.fallback);
    }

    @Test
    void theBetaChannelLiesBesideThePublishedEdition() {
        assertThat(Ota.channels(STABLE)).isEqualTo(BETA == null ? null : new String[] {STABLE, BETA});
        for (String file : F.alone) assertWithMessage(file).that(Ota.channels(F.tag + file)).isNull();
        assertThat(Ota.betaAvailable()).isEqualTo(BETA != null);
    }

    /** Never chosen, a beta and a candidate follow the betas and a release does not. The choice of the user wins over both. */
    @Test
    void theBuildDecidesUntilTheUserDoes() {
        for (String version : List.of("1.0.10", "1.0.11-beta1", "1.0.11-rc1")) {
            image(STABLE, version);
            for (Boolean choice : new Boolean[] {null, true, false}) {
                Ota.setBeta(choice);
                boolean on = BETA != null && (choice != null ? choice : version.contains("-"));
                String what = version + ", chosen " + choice;
                assertWithMessage(what).that(Ota.betaOn()).isEqualTo(on);
                assertWithMessage(what).that(Ota.manifestUrl()).isEqualTo(on ? BETA : STABLE);
                assertWithMessage(what).that(Channels.read()).isEqualTo(on ? new String[] {STABLE, BETA} : new String[] {STABLE});
                assertWithMessage(what).that(Channels.files()).isEqualTo(on ? new String[] {F.stable, F.beta} : new String[] {F.stable});
            }
        }
        // An edition without a beta channel has no switch, and an old choice changes nothing.
        for (String file : F.alone) {
            image(F.tag + file, "1.0.11-beta1");
            Ota.setBeta(true);
            assertWithMessage(file).that(Ota.betaAvailable() || Ota.betaOn()).isFalse();
            assertWithMessage(file).that(Channels.read()).isEqualTo(new String[] {F.tag + file});
        }
    }

    @Test
    void theHigherVersionIsOffered() {
        int none = Channels.MISSING;
        assertThat(Channels.pick(new int[] {10011, 10012})).isEqualTo(1);
        assertWithMessage("the release after its beta").that(Channels.pick(new int[] {10013, 10012})).isEqualTo(0);
        assertWithMessage("the stable one if both are the same").that(Channels.pick(new int[] {10012, 10012})).isEqualTo(0);
        assertWithMessage("no beta is published").that(Channels.pick(new int[] {10011, none})).isEqualTo(0);
        assertThat(Channels.pick(new int[] {none, 10012})).isEqualTo(1);
        assertThat(Channels.pick(new int[] {none, none})).isEqualTo(-1);
        assertThat(Channels.pick(new int[] {none})).isEqualTo(-1);
        assertThat(Channels.pick(new int[] {})).isEqualTo(-1);
    }

    @Test
    void onlyANewerVersionOfThisEditionIsAnUpdate() {
        assertThat(offer(F.stable, "1.0.11")).isEqualTo("ok");
        assertThat(offer(F.stable, "1.0.10")).isEqualTo("uptodate");
        assertThat(offer(F.stable, "1.0.9")).isEqualTo("uptodate");
        for (String file : F.alone) assertWithMessage(file).that(offer(file, "1.0.11")).isEqualTo("blk_channel");
        // The version comes first: what is not newer is never a refusal.
        for (String file : F.alone) assertWithMessage(file).that(offer(file, "1.0.9", "v9.9.9")).isEqualTo("uptodate");
        assertThat(offer(F.stable, "1.0.11", "v1.0.0", "v1.0.1")).isEqualTo("ok");
        assertThat(offer(F.stable, "1.0.11", "v9.9.9")).isEqualTo("blk_vendor");
        for (String device : List.of("z9x", "hb", "play6", "x50", "")) {
            Preflight.Block b = Preflight.applicable(1, device, channel(F.stable), Collections.emptyList(), code("1.0.11"), 0);
            assertWithMessage("a manifest for %s", device).that(b == null ? "ok" : b.res).isEqualTo(device.equals(F.device) ? "ok" : "err_signature");
        }
        assertThat(Preflight.applicable(2, F.device, channel(F.stable), Collections.emptyList(), code("1.0.11"), 0).res).isEqualTo("err_signature");
        assertThat(Preflight.applicable(1, F.device, channel(F.stable), Collections.emptyList(), code("1.0.12"), code("1.0.11")).res).isEqualTo("blk_min_version");
    }

    /** With the betas on both files count. Turned off, the installed beta stays until a release is newer. */
    @Test
    void theWayFromABetaToItsReleaseNeverGoesDown() {
        assumeTrue(BETA != null, "no beta channel");
        image(STABLE, "1.0.11-beta2");
        assertThat(offer(F.beta, "1.0.11-beta3")).isEqualTo("ok");
        assertThat(offer(F.beta, "1.0.11-beta2")).isEqualTo("uptodate");
        assertThat(offer(F.stable, "1.0.11")).isEqualTo("ok");
        for (String file : F.alone) assertWithMessage(file).that(offer(file, "1.0.11")).isEqualTo("blk_channel");
        Ota.setBeta(false);
        assertThat(offer(F.beta, "1.0.11-beta3")).isEqualTo("blk_channel");
        assertThat(offer(F.stable, "1.0.10")).isEqualTo("uptodate");
        assertThat(offer(F.stable, "1.0.11-beta1")).isEqualTo("uptodate");
        assertThat(offer(F.stable, "1.0.11-rc1")).isEqualTo("ok");
        assertThat(offer(F.stable, "1.0.11")).isEqualTo("ok");
        // An image from before the common codes: whatever has one now is newer.
        SystemProperties.VALUES.put("ro.lumen.version_code", "10013");
        assertThat(offer(F.stable, "1.0.11")).isEqualTo("ok");
    }

    /**
     * A build for the project's own projectors is offered with the number of the version that it tries, and has the one below it
     * inside. So a system of any age takes it, and from it the next trial, the way back and at last the version itself.
     */
    @Test
    void aTrialStandsInTheWayOfNothing() throws JSONException {
        image(STABLE, "1.0.11-beta2");
        String onTheStick = "1.0.11-beta3", file = BETA == null ? F.stable : F.beta;
        assertThat(offer(file, onTheStick)).isEqualTo("ok");
        image(STABLE, "1.0.11-beta3-trial1");
        SystemProperties.VALUES.put("ro.lumen.build_id", "lumen-trial");
        assertThat(Ota.currentVersionCode()).isEqualTo(code("1.0.11-beta2"));
        if (BETA != null) assertThat(Ota.manifestUrl()).isEqualTo(BETA);
        assertThat(offer(file, onTheStick)).isEqualTo("ok");
        assertThat(offer(file, "1.0.11-beta2")).isEqualTo("uptodate");
        // The stick that is still in the projector after the restart offers nothing.
        String url = F.tag + "a.zip", full = pack("full", url, 1000, payload(100, 800, url));
        String said = ",\"channel\":\"" + channel(F.stable) + "\"";
        assertThat(Preflight.applicable(manifest(1, said, full))).isNull();
        SystemProperties.VALUES.put("ro.lumen.build_id", "lumen-new");
        assertThat(Preflight.applicable(manifest(1, said, full)).res).isEqualTo("uptodate");
    }

    /** The code of a version by the table that the programs of a release are held to as well. */
    @Test
    void versionCodes() throws IOException {
        int rows = 0;
        for (String row : Files.readAllLines(tree("image-plan/contracts/version_codes.tsv"))) {
            if (row.startsWith("#")) continue;
            String[] f = row.split("\t");
            int code = f[1].equals("-") ? 0 : Integer.parseInt(f[1]);
            assertWithMessage(f[0]).that(VersionScheme.O1.code(f[0])).isEqualTo(code);
            // A code says nothing about a trial, which has that of another version.
            if (code > 0 && !f[0].contains("-trial")) assertWithMessage(f[1]).that(VersionScheme.O1.name(code)).isEqualTo(f[0]);
            rows++;
        }
        assertThat(rows).isGreaterThan(15);
        assertThat(VersionScheme.LEGACY.code("1.0.9")).isEqualTo(10009);
        assertThat(VersionScheme.LEGACY.code("1.0.9-final")).isEqualTo(0);
        // What the image says about its own code counts, and its name only without that.
        SystemProperties.VALUES.put("ro.lumen.version_code", " 10012 ");
        assertThat(Ota.currentVersionCode()).isEqualTo(10012);
        SystemProperties.VALUES.put("ro.lumen.version_code", "x");
        assertThat(Ota.currentVersionCode()).isEqualTo(Ota.versionCode("1.0.10"));
    }

    /** Whether a name is one of a beta or a candidate, on every model by the same rule. */
    @Test
    void prereleases() {
        for (String yes : List.of("1.0.10-beta21", "1.0.11-rc1", "x50-1.0.10-beta4", " 1.0.10-beta2 ", "1.0.10-beta21-trial2", "1.0.11-trial1"))
            assertWithMessage(yes).that(VersionScheme.prerelease(yes)).isTrue();
        for (String no : new String[] {"1.0.10", "titanpro-1.0.10", "hb-t1", "", "1.0.10-beta", "1.0.10-beta0", "1.0.10-dev1", "beta1", null})
            assertWithMessage("%s", no).that(VersionScheme.prerelease(no)).isFalse();
    }

    private static String pack(String type, String url, long size, String more) {
        return "{\"type\":\"" + type + "\",\"url\":\"" + url + "\",\"size\":" + size + ",\"sha256\":\"" + SHA + "\"" + more + "}";
    }

    private static String payload(long offset, long size, String metadata) {
        return F == Facts.PLAY6 ? system(8192, SHA) : ",\"payload_offset\":" + offset + ",\"payload_size\":" + size + ",\"metadata_url\":\"" + metadata + "\",\"payload_properties\":[\"FILE_HASH=x\"]";
    }

    private static String system(long size, String sha256) { return ",\"image_size\":" + size + ",\"image_sha256\":\"" + sha256 + "\""; }

    private static UpdateManifest manifest(int schema, String more, String pack) throws JSONException {
        return new UpdateManifest("{\"schema\":" + schema + ",\"device\":\"" + F.device + "\",\"version\":\"1.0.11\",\"version_code\":1001199,"
                + "\"build_id\":\"lumen-new\"" + more + ",\"packages\":[" + pack + "]}");
    }

    /** A signed manifest is still held to its rules, by what this projector does with the package. */
    @Test
    void theRulesOfAManifest() throws JSONException {
        String zip = F.tag + "a b.zip", meta = F.tag + "m.bin", full = pack("full", zip, 1000, payload(100, 800, meta));
        UpdateManifest m = manifest(1, ",\"requires\":{\"vendor_incremental\":[\"v1\"],\"blobs_set\":[\"set-1\"],\"min_version_code\":7},"
                + "\"changelog\":{\"en\":\"English\",\"ru\":\"Русский\",\"pt-BR\":\"Português\"}", full);
        assertThat(m.channel).isEqualTo("stable");
        assertThat(m.vendorIncremental).containsExactly("v1");
        assertThat(m.minVersionCode).isEqualTo(7);
        assertThat(m.full().fileName()).isEqualTo("a_b.zip");
        assertThat(m.changelogFor(new Locale("ru", "RU"))).isEqualTo("Русский");
        assertThat(m.changelogFor(new Locale("pt", "BR"))).isEqualTo("Português");
        assertThat(m.changelogFor(Locale.JAPANESE)).isEqualTo("English");
        assertWithMessage("the files for protected video are not there").that(Preflight.blobsMissing(m)).isTrue();
        SystemProperties.VALUES.put("sys.lumen.blobs", "ok");
        SystemProperties.VALUES.put("sys.lumen.blobs.set", "set-1");
        assertThat(Preflight.blobsMissing(m)).isFalse();

        assertThrows(JSONException.class, () -> new UpdateManifest("not json"));
        assertThrows(JSONException.class, () -> manifest(2, "", full));
        for (String wrong : List.of(pack("full", "http://example.org/a.zip", 1000, payload(100, 800, meta)), pack("partial", zip, 1000, payload(100, 800, meta)),
                pack("full", zip, 0, ""), pack("full", zip, 1000, payload(100, 800, meta)).replace(SHA, "xyz")))
            assertThrows(JSONException.class, () -> manifest(1, "", wrong), wrong);
        // update_engine needs to know where the payload lies in the file. The root side of an image needs to know which system is in it.
        for (String bare : F == Facts.PLAY6 ? List.of(pack("full", zip, 1000, ""), pack("full", zip, 1000, system(0, SHA)), pack("full", zip, 1000, system(8193, SHA)), pack("full", zip, 1000, system(8192, "xyz")))
                : List.of(pack("full", zip, 1000, ""), pack("full", zip, 1000, payload(900, 800, meta)), pack("full", zip, 1000, payload(0, 800, meta)),
                        pack("full", zip, 1000, payload(100, 800, "http://example.org/m.bin")))) {
            assertThrows(JSONException.class, () -> manifest(1, "", bare), bare);
        }
    }

    /** How the package gets into the system decides where it waits, and whether the projector may install it alone. */
    @Test
    void theWayOfAnInstall() {
        assertThat(Ota.T.install).isEqualTo(F == Facts.PLAY6 ? InstallKind.AREAS : InstallKind.UPDATE_ENGINE);
        assertThat(Ota.T.dir).isEqualTo(OtaDir.APP_DATA);
        assertWithMessage("Lumen OS Live leaves the update to its installer").that(Ota.T.dsuHandover).isEqualTo(F != Facts.Z9X);
        assertWithMessage("an image without its facts shows no row").that(Ota.T.hideWithoutDevice).isEqualTo(F != Facts.Z9X);
    }

    /** The app and the root side of the same package know each other by the names of the properties and by the form of the order alone. */
    @Test
    void theRootSideUnderstandsTheApp() throws Exception {
        assumeTrue(F == Facts.PLAY6);
        Class<?> root = Class.forName("org.lumen.areas.AreaMain");
        for (String name : List.of("REQUEST", "STATE", "WHY", "MESSAGE", "BEAT", "STOP", "PERCENT"))
            assertWithMessage(name).that(ViaAreas.class.getDeclaredField(name).get(null)).isEqualTo(root.getField(name).get(null));
        String init = Files.readString(tree("release/ota/image/lumen_areas.rc"));
        assertThat(init).contains("property:" + ViaAreas.REQUEST + "=update ");
        assertThat(init).contains("AreaMain update /data/user_de/0/org.lumen.updater/no_backup/ota/" + ViaAreas.ORDER + "\n");   // OtaDir.APP_DATA
        UpdateManifest.Pkg p = manifest(1, "", pack("full", F.tag + "a.zip", 1000, payload(100, 800, F.tag + "m.bin"))).full();
        Object order = Class.forName("org.lumen.areas.AreaOrder").getMethod("read", byte[].class).invoke(null, (Object) ViaAreas.order("/data/a.zip", "build-1", p, "cache").getBytes());
        assertThat(order.toString()).isEqualTo("AreaOrder[pack=/data/a.zip, size=8192, sha256=" + SHA + ", build=build-1, spare=cache]");
    }

    /** Only words that the root side says are an end that a user can do something about. */
    @Test
    void theEndsOfTheRootSide() {
        assertThat(ViaAreas.code("room")).isEqualTo(Ota.ERR_NOT_ENOUGH_SPACE);
        assertThat(ViaAreas.code("stopped")).isEqualTo(Ota.ERR_USER_CANCELED);
        for (String why : List.of("state", "package", "image", "disk", "half", "")) assertThat(ViaAreas.code(why)).isEqualTo(-1);
    }

    /** On a projector that has published nothing about its slots or its recovery no install begins. */
    @Test
    void anUnpreparedProjectorInstallsNothing() {
        Preflight.pause = ms -> {};
        assertThat(Preflight.install(null).res).isEqualTo(F.unprepared);
    }

    @Test
    void theGuideHasTheSectionsThatTheScreensOpen() throws IOException {
        assertThat(Ota.GUIDE_VBMETA_EN).isEqualTo(GUIDES + F.guide + "en.md#vbmeta");
        assertThat(Ota.GUIDE_VBMETA_RU).isEqualTo(GUIDES + F.guide + "ru.md#vbmeta");
        assertThat(Ota.GUIDE_RESCUE_EN).isEqualTo(GUIDES + F.guide + "en.md#rescue");
        assertThat(Ota.GUIDE_RESCUE_RU).isEqualTo(GUIDES + F.guide + "ru.md#rescue");
        for (String lang : List.of("en", "ru")) for (String section : List.of("vbmeta", "rescue"))
            assertThat(Files.readString(tree(F.guide + lang + ".md"))).contains("<a name=\"" + section + "\"></a>");
    }

    /** What other apps and the installed system know the updater by. It never changes, see tools/release/README.md. */
    @Test
    void whatTheSystemKnowsTheAppBy() throws Exception {
        Element app = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(System.getProperty("lumen.manifest"))).getDocumentElement();
        assertThat(app.getAttribute("package")).isEqualTo("org.lumen.updater");
        assertThat(app.getAttribute("android:sharedUserId")).isEqualTo(F == Facts.PLAY6 ? "android.uid.system" : "");
        Set<String> exported = new TreeSet<>();
        for (String kind : List.of("activity", "service", "receiver", "provider")) {
            NodeList all = app.getElementsByTagName(kind);
            for (int i = 0; i < all.getLength(); i++) {
                Element e = (Element) all.item(i);
                if (e.getAttribute("android:exported").equals("true")) exported.add(e.getAttribute("android:name"));
            }
        }
        assertThat(exported).containsExactly(".UpdaterActivity", ".CheckJob", ".BootReceiver", ".StateProvider");
        Element state = (Element) app.getElementsByTagName("provider").item(0);
        assertThat(state.getAttribute("android:authorities")).isEqualTo("org.lumen.updater");
        assertThat(state.getAttribute("android:readPermission")).isEqualTo(Ota.PERM_STATE);
        assertThat(state.getAttribute("android:writePermission")).isEqualTo(Ota.PERM_STATE);
        NodeList actions = app.getElementsByTagName("action");
        Set<String> answers = new TreeSet<>();
        for (int i = 0; i < actions.getLength(); i++) answers.add(((Element) actions.item(i)).getAttribute("android:name"));
        assertWithMessage("the entry of the system settings").that(answers).contains("android.settings.SYSTEM_UPDATE_SETTINGS");
    }

    private static Path tree(String file) { return Path.of(System.getProperty("lumen.root"), file); }
}
