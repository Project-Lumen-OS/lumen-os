// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.GoogleKit.*;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.refused;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;

/** Google services: what an image offers, the answer of the user, the add-on image and its place in the plan. */
@ExtendWith(FreshFolder.class)
final class GoogleTest {
    static Google.Offer addon(String gapps) throws IOException {
        byte[] z = zip(FILES, null);
        return Google.offer("0", gapps, allow(z, FILES, "https://example.org/g.zip"), true, "");
    }

    // ------------------------------------------------------------------------------- the choice (pure logic)
    /** no-Google trial: default no, yes and no both possible */
    @Test
    void aTrialWithoutThemStartsWithNo() throws Exception {
        Google.Offer o = addon("none");
        assertWithMessage("kind").that(o.kind).isEqualTo(GoogleKind.ADDON);
        assertWithMessage("default off, choosable").that(!o.defaultOn && o.canChoose()).isTrue();
        assertWithMessage("default = no").that(!Google.decide(o, "").on && Google.decide(o, "").refusal == null).isTrue();
        assertWithMessage("yes").that(Google.decide(o, "on").on && Google.decide(o, "on").refusal == null).isTrue();
        assertWithMessage("no").that(!Google.decide(o, "off").on && Google.decide(o, "off").refusal == null).isTrue();
    }

    /** a trial that runs with its add-on (sys.lumen.gapps_addon=ok) defaults to yes */
    @Test
    void aTrialWithThemStartsWithYes() throws Exception {
        Google.Offer o = addon("ok");
        assertWithMessage("default on").that(o.defaultOn).isTrue();
        assertWithMessage("default = yes").that(Google.decide(o, "").on && Google.decide(o, null).on).isTrue();
        assertWithMessage("only ok counts").that(!addon("bad:size").defaultOn && !addon("").defaultOn).isTrue();
    }

    /** an image with Google inside: only yes; no is refused */
    @Test
    void anImageWithThemInsideCannotLeaveThemOut() throws Exception {
        Google.Offer o = Google.offer("1", "", null, false, "");
        assertWithMessage("kind").that(o.kind).isEqualTo(GoogleKind.BUILT_IN);
        assertWithMessage("fixed on").that(o.defaultOn && !o.canChoose()).isTrue();
        assertWithMessage("yes").that(Google.decide(o, "").on && Google.decide(o, "on").refusal == null).isTrue();
        assertWithMessage("no refused").that(Google.decide(o, "off").refusal).isNotNull();
    }

    /** no add-on support: only no; yes is refused with the reason */
    @Test
    void anImageThatCannotAddThemSaysWhy() throws Exception {
        for (Google.Offer o : new Google.Offer[] {Google.offer("0", "", null, true, ""), Google.offer("0", "", "zip=x", false, ""),
                Google.offer("", "", null, false, ""), Google.offer("0", "", "# empty\n", true, "")}) {
            assertWithMessage("kind " + o.why).that(o.kind).isEqualTo(GoogleKind.NONE);
            assertWithMessage("default off").that(o.defaultOn).isFalse();
            assertWithMessage("no is fine").that(Google.decide(o, "").refusal == null && !Google.decide(o, "").on).isTrue();
            assertWithMessage("yes refused").that(Google.decide(o, "on").refusal != null && Google.decide(o, "on").refusal.contains(o.why)).isTrue();
        }
    }

    /** A projector with one half keeps them in a folder of the installed system: a trial asks nothing, takes no yes and says where they are. */
    @Test
    void anImageThatAddsThemLater() throws Exception {
        String lean = new String(Files.readAllBytes(new File(System.getProperty("lumen.root"), "release/ota/image/gapps_allow_arm32_lean.txt").toPath()), StandardCharsets.UTF_8);
        for (String gapps : new String[] {"", "none", "ok"}) {
            Google.Offer o = Google.offer("0", gapps, lean, true, Google.IN_DATA);
            assertThat(o.kind).isEqualTo(GoogleKind.LATER);
            assertThat(o.defaultOn || o.canChoose() || Google.shown(o, true)).isFalse();
            assertThat(Google.decide(o, "").refusal == null && !Google.decide(o, "").on).isTrue();
            assertThat(Google.decide(o, "on").refusal).contains("only once it is installed");
            assertThat(o.zip.files).hasSize(17);
        }
        assertThat(Google.offer("0", "", null, true, Google.IN_DATA).kind).isEqualTo(GoogleKind.NONE);
        assertThat(Google.offer("0", "", lean, true, "").kind).isEqualTo(GoogleKind.ADDON);
    }

    /** an unknown choice word is refused, never guessed */
    @Test
    void anUnknownWordIsRefused() throws Exception {
        assertWithMessage("yes (not on/off)").that(Google.decide(addon("none"), "yes").refusal).isNotNull();
        assertWithMessage("1").that(Google.decide(addon("none"), "1").refusal).isNotNull();
        assertWithMessage("case and spaces").that(Google.decide(addon("none"), " ON ").on).isTrue();
    }

    /** the allow-list parser refuses paths outside the add-on trees, bad hashes, orphan lines */
    @Test
    void theListTakesNoOtherPaths() throws Exception {
        String z = "zip=" + "a".repeat(64) + " G.zip size=1 url=https://example.org/G.zip\n";
        String[] bad = {z + "a".repeat(64) + " 1 vendor/lib/x.so\n", z + "a".repeat(64) + " 1 product/../x\n",
                z + "xyz 1 product/x\n", "a".repeat(64) + " 1 product/x\n", "zip=abc G.zip\n", z + "a".repeat(64) + " big product/x\n",
                "zip=" + "a".repeat(64) + " ../G.zip\n"};
        for (String b : bad) {
            boolean threw = false;
            try { Google.parseAllow(b); } catch (IOException e) { threw = true; }
            assertWithMessage("accepted: " + b).that(threw).isTrue();
        }
        List<Google.Zip> ok = Google.parseAllow(z + "a".repeat(64) + " 1 product/x\n");
        assertWithMessage("one file").that(ok.get(0).files.size()).isEqualTo(1);
        assertWithMessage("url").that(ok.get(0).url).isEqualTo("https://example.org/G.zip");
    }

    /** the real HB allow-list gives the MindTheGapps arm ATV zip and its official URL */
    @Test
    void theListOfTheHb() throws Exception {
        File f = new File(System.getProperty("lumen.root"), "release/ota/image/gapps_allow_arm32.txt");
        Google.Offer o = Google.offer("0", "", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), true, "");
        assertWithMessage("kind " + o.why).that(o.kind).isEqualTo(GoogleKind.ADDON);
        assertWithMessage("zip sha256").that(o.zip.sha256).isEqualTo("b8d81621106d045cb85bb7e540cb9a09eacd883fa5f1b24a67e7181d687a9623");
        assertWithMessage("official URL " + o.zip.url).that(o.zip.url.startsWith("https://github.com/MindTheGapps/")).isTrue();
        assertWithMessage("files").that(o.zip.files.size() > 10).isTrue();
    }

    // ------------------------------------------------------------------------------- the space they take
    /** they are what does not fit: said, with the numbers, for without them the same install goes */
    @Test
    void theInstallFitsWithoutThem() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "on");
        Plan p = plan(s);
        assertWithMessage("plan: " + p.checks).that(failing(p)).isNull();
        // the spare table takes what is behind the system and the files of the stock
        Sectors last = p.lp.placed.get(Google.PART + "_b");
        Lp.Geometry g = Lp.geometry(s.head);
        Lp.Metadata spare = Lp.readSlot(s.head, 2, false);
        spare.parts.add(SuperHead.part("lumen_test_fill", "default", last.start(), spare.bdevs.get(0).size / 512 - last.start()));
        Updates.writeSlot(s.head, g, 2, spare, true, true);
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.write(s.head); }
        refused(s, "super", CheckText.WITHOUT_GOOGLE);
        s.d.props.put(Google.PROP, "off");
        assertThat(failing(plan(s))).isNull();
    }

    /** the add-on and the copies of what is overwritten lie in the /data of the trial, which the user can fill */
    @Test
    void theSpaceOfTheTrialIsAskedForBeforeTheInstall() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "on");
        s.d.workFree = 64L << 20;
        refused(s, "data", "too little space in ");
        assertThat(new File(s.d.workDir(), "gapps.img").exists()).isFalse();
        s.d.workFree = 7L << 30;
        assertThat(failing(plan(s))).isNull();
        File image = new File(s.d.workDir(), "gapps.img");
        assertThat(image.exists()).isTrue();
        // no longer wanted: its space is free again
        s.d.props.put(Google.PROP, "off");
        assertThat(failing(plan(s))).isNull();
        assertThat(image.exists()).isFalse();
    }

    // ------------------------------------------------------------------------------- updates follow the choice
    /** updates: both choices on a no-Google image follow its no-Google channel (the add-on stays) */
    @Test
    void theUpdatesOfAnImageWithoutThem() throws Exception {
        Google.Offer o = addon("none");
        assertWithMessage("yes").that(Google.channel(HB_URL, o, true)).isEqualTo(HB_URL);
        assertWithMessage("no").that(Google.channel(HB_URL, o, false)).isEqualTo(HB_URL);
        String beta = HB_URL.replace("-nogms.json", "-test.json");
        assertWithMessage("beta channel of the same edition").that(Google.channel(beta, o, true)).isEqualTo(beta);
        assertWithMessage("a Google edition channel is never followed").that(Google.channel(HB_URL.replace("-nogms.json", "-gms.json"), o, true)).isNull();
        assertWithMessage("plain http").that(Google.channel("http://example.org/update-hb-nogms.json", o, true)).isNull();
        assertWithMessage("no URL").that(Google.channel("", o, false)).isNull();
    }

    /** updates: an image with Google inside follows its own channel, only with yes */
    @Test
    void theUpdatesOfAnImageWithThemInside() throws Exception {
        Google.Offer o = Google.offer("1", "", null, false, "");
        String u = "https://example.org/update-lab-gms.json";
        assertWithMessage("yes").that(Google.channel(u, o, true)).isEqualTo(u);
        assertWithMessage("no").that(Google.channel(u, o, false)).isNull();
        Google.Offer none = Google.offer("0", "", null, false, "");
        assertWithMessage("yes without add-on support").that(Google.channel(HB_URL, none, true)).isNull();
        assertWithMessage("no without add-on support").that(Google.channel(HB_URL, none, false)).isEqualTo(HB_URL);
    }

    // ------------------------------------------------------------------------------- the app's saved choice
    /** without a saved answer the image decides, a saved one wins, and an image without a choice ignores it */
    @Test
    void theSavedChoice() throws Exception {
        File d = dir();
        assertWithMessage("nothing saved").that(Google.load(d)).isNull();
        Google.Offer o = addon("none");
        assertWithMessage("default no").that(Google.shown(o, Google.load(d))).isFalse();
        Google.save(d, true);
        assertWithMessage("saved yes").that(Google.load(d)).isEqualTo(Boolean.TRUE);
        assertWithMessage("shown yes").that(Google.shown(o, Google.load(d))).isTrue();
        Google.save(d, false);
        assertWithMessage("saved no").that(Google.load(d)).isEqualTo(Boolean.FALSE);
        assertWithMessage("saved no beats the default yes").that(Google.shown(addon("ok"), Google.load(d))).isFalse();
        Files.write(new File(d, Google.CHOICE_FILE).toPath(), "maybe\n".getBytes(StandardCharsets.US_ASCII));
        assertWithMessage("garbage = not chosen").that(Google.load(d)).isNull();
        assertWithMessage("built-in: always yes").that(Google.shown(Google.offer("1", "", null, false, ""), Boolean.FALSE)).isTrue();
        assertWithMessage("no support: always no").that(Google.shown(Google.offer("0", "", null, false, ""), Boolean.TRUE)).isFalse();
        assertWithMessage("no temp file left").that(new File(d, Google.CHOICE_FILE + ".tmp").exists()).isFalse();
    }

    // ------------------------------------------------------------------------------- the add-on image
    /** erofs add-on: deterministic, every file checked, MANIFEST in the lumen_gapps_addon.sh format */
    @Test
    void theAddOnImageIsAlwaysTheSame() throws Exception {
        byte[] z = zip(FILES, "system/build.prop");
        Google.Zip gz = Google.parseAllow(allow(z, FILES, "https://example.org/g.zip")).get(0);
        Erofs.Layout L = Erofs.layout(Google.items(gz));
        File zf = new File(dir(), "g.zip");
        Files.write(zf.toPath(), z);
        File a = new File(zf.getParentFile(), "a.img"), b = new File(zf.getParentFile(), "b.img");
        String ha = build(L, zf, a), hb = build(L, zf, b);
        assertWithMessage("same bytes twice").that(ha).isEqualTo(hb);
        assertWithMessage("size = layout").that(a.length()).isEqualTo(L.bytes());
        assertWithMessage("whole blocks").that(L.bytes() % 4096).isEqualTo(0L);
        byte[] img = Files.readAllBytes(a.toPath());
        assertWithMessage("erofs magic").that(Bin.u32le(img, 1024)).isEqualTo(0xE0F5E1E2L);
        assertWithMessage("root inode right after the superblock (nid 36)").that(Bin.u16le(img, 1024 + 14) * 32).isEqualTo(1152);
        String mf = new String(Google.manifest(gz), StandardCharsets.UTF_8);
        assertWithMessage("zip line (sha + name only)").that(mf.contains("\nzip=" + gz.sha256 + " MindTheGapps-test-arm-ATV.zip\n")).isTrue();
        assertWithMessage("MANIFEST stored in the image").that(new String(img, StandardCharsets.ISO_8859_1).contains(mf)).isTrue();
        assertWithMessage("zip ok").that(Google.checkZip(zf, gz)).isNull();
    }

    /** erofs add-on refused: a changed file, a wrong size, a missing member (no image left) */
    @Test
    void aFileThatDiffersLeavesNoImage() throws Exception {
        byte[] z = zip(FILES, null);
        Google.Zip gz = Google.parseAllow(allow(z, FILES, "https://example.org/g.zip")).get(0);
        Erofs.Layout L = Erofs.layout(Google.items(gz));
        File dd = dir();
        Map<String, byte[]> changed = new LinkedHashMap<>(FILES);
        byte[] x = FILES.get("product/priv-app/GmsCore/GmsCore.apk").clone();
        x[100] ^= 1;
        changed.put("product/priv-app/GmsCore/GmsCore.apk", x);
        Map<String, byte[]> shorter = new LinkedHashMap<>(FILES);
        shorter.put("product/app/GoogleTTS/GoogleTTS.apk", Arrays.copyOf(FILES.get("product/app/GoogleTTS/GoogleTTS.apk"), 8999));
        Map<String, byte[]> missing = new LinkedHashMap<>(FILES);
        missing.remove("system/etc/permissions/com.google.android.maps.xml");
        int i = 0;
        for (Map<String, byte[]> m : Arrays.asList(changed, shorter, missing)) {
            File zf = new File(dd, "z" + i + ".zip"), out = new File(dd, "o" + i++ + ".img");
            Files.write(zf.toPath(), zip(m, null));
            boolean threw = false;
            try { build(L, zf, out); } catch (IOException e) { threw = true; }
            assertWithMessage("accepted a zip that differs from the allow-list (" + i + ")").that(threw).isTrue();
            assertWithMessage("a refused image is deleted").that(out.exists()).isFalse();
        }
        File zf = new File(dd, "short.zip");
        Files.write(zf.toPath(), Arrays.copyOf(z, z.length - 1));
        assertWithMessage("short zip").that(Google.checkZip(zf, gz).contains("bytes")).isTrue();
        byte[] y = z.clone();
        y[10] ^= 1;
        Files.write(zf.toPath(), y);
        assertWithMessage("changed zip").that(Google.checkZip(zf, gz).contains("not the allow-listed")).isTrue();
        assertWithMessage("missing zip").that(Google.checkZip(new File(dd, "none.zip"), gz).contains("not downloaded")).isTrue();
    }

    // ------------------------------------------------------------------------------- engine, fake HB
    /** google e2e: yes = lumen_gapps_addon_b with the checked add-on image, through the new table; channel unchanged */
    @Test
    void yesWritesTheAddOn() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "on");
        String id = checkOk(s);
        assertWithMessage("plan holds yes").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("on");
        assertWithMessage("kind").that(s.d.prop(Google.KIND_PROP)).isEqualTo("addon");
        assertWithMessage("default of this trial").that(s.d.prop(Google.DEFAULT_PROP)).isEqualTo("off");
        Plan p = plan(s);
        Sectors gp = p.lp.placed.get("lumen_gapps_addon_b");
        assertWithMessage("lumen_gapps_addon_b planned").that(gp).isNotNull();
        assertWithMessage("image size").that(p.gappsFile.length()).isEqualTo(p.gappsLayout.bytes());
        byte[] img = Files.readAllBytes(p.gappsFile.toPath());
        assertWithMessage("" + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        assertWithMessage("state").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("done");
        byte[] sup = s.superBytes();
        Lp.Metadata nm = Lp.readSlot(sup, 1, false);
        Lp.Partition q = nm.find("lumen_gapps_addon_b");
        assertWithMessage("lumen_gapps_addon_b in the new table").that(q != null && q.extents.size() == 1).isTrue();
        assertWithMessage("group default (as fastbootd creates the add-on)").that(q.group).isEqualTo("default");
        long off = q.extents.get(0).targetData * 512;
        assertWithMessage("the add-on image in super").that(Arrays.equals(Arrays.copyOfRange(sup, (int) off, (int) off + img.length), img)).isTrue();
        assertWithMessage("read back through the table").that(s.d.log.stream().anyMatch(l -> l.startsWith("checked through the new table: lumen_gapps_addon_b"))).isTrue();
        assertWithMessage("updates: the same no-Google channel").that(Google.channel(s.d.prop("ro.lumen.ota.manifest_url"), p.googleOffer, true)).isEqualTo(HB_URL);
        assertWithMessage("system and blobs as before").that(nm.find("system_b") != null && nm.find("lumen_blobs_b") != null).isTrue();
    }

    /** google e2e: no = no lumen_gapps_addon_b, same writes as before this feature */
    @Test
    void noWritesNoAddOn() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "off");
        String id = checkOk(s);
        assertWithMessage("plan holds no").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("off");
        Plan p = plan(s);
        assertWithMessage("no add-on planned").that(p.lp.placed.get("lumen_gapps_addon_b") == null && p.gappsFile == null).isTrue();
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(0);
        Lp.Metadata nm = Lp.readSlot(s.superBytes(), 1, false);
        assertWithMessage("no lumen_gapps_addon_b in the new table").that(nm.find("lumen_gapps_addon_b")).isNull();
        assertWithMessage("said so").that(s.d.log.stream().anyMatch(l -> l.equals("Google services: not chosen"))).isTrue();
        assertWithMessage("no add-on device").that(s.d.events.stream().noneMatch(e -> e.contains("lumen_dsu_gapps"))).isTrue();
    }

    /** google e2e: the default (no choice sent) is the trial's own state */
    @Test
    void withoutAnAnswerItStaysAsInTheTrial() throws Exception {
        Scenario s = hb();
        kit(s, true);
        checkOk(s);
        assertWithMessage("no add-on in the trial = no").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("off");
        s.d.props.put("sys.lumen.gapps_addon", "ok");
        checkOk(s);
        assertWithMessage("the trial runs with Google = yes").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("on");
        assertWithMessage("default published").that(s.d.prop(Google.DEFAULT_PROP)).isEqualTo("on");
    }

    /** google e2e refused: yes without the download, or with a damaged one: check fails, nothing written */
    @Test
    void aMissingOrDamagedPackageIsRefused() throws Exception {
        for (int k = 0; k < 2; k++) {
            Scenario s = hb();
            Google.Zip gz = kit(s, k == 1);
            if (k == 1) {
                byte[] z = Files.readAllBytes(s.d.f(Google.zipPath(gz)).toPath());
                z[z.length / 2] ^= 1;
                s.put(Google.zipPath(gz), z);
            }
            s.d.props.put(Google.PROP, "on");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            refused(s, "google", k == 0 ? "not downloaded" : "not the allow-listed");
            assertWithMessage("check rc").that(run(s, "check", null)).isEqualTo(1);
            assertWithMessage("blocked").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("blocked");
            assertWithMessage("no plan id").that(s.d.prop("sys.lumen.dsu.plan")).isEqualTo("");
            assertWithMessage("the choice is still yes (never silently turned to no)").that(s.d.prop(Google.PLAN_PROP)).isEqualTo("on");
            assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
            assertWithMessage("super changed").that(Arrays.equals(sup, s.superBytes())).isTrue();
        }
    }

    /** google e2e refused: the choice changed after the check = stale plan, nothing written */
    @Test
    void anotherAnswerIsAnotherPlan() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "off");
        String id = checkOk(s);
        s.d.props.put(Google.PROP, "on");
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("rc").that(run(s, "install", id)).isEqualTo(1);
        assertWithMessage("stock safe").that(s.d.prop("sys.lumen.dsu.state")).isEqualTo("failed_stock_safe");
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super changed").that(Arrays.equals(sup, s.superBytes())).isTrue();
        untouched(s);
    }

    /** google e2e refused: yes on an image without add-on support, no on an image with Google inside */
    @Test
    void anAnswerThatTheImageCannotGive() throws Exception {
        Scenario s = hb();
        s.d.props.put("ro.lumen.gms", "0");
        s.d.props.put(Google.PROP, "on");
        refused(s, "google", "cannot add Google services");
        Scenario b = hb();
        b.d.props.put("ro.lumen.gms", "1");
        b.d.props.put(Google.PROP, "off");
        refused(b, "google", "cannot be left out");
        b.d.props.put(Google.PROP, "on");
        checkOk(b);
        assertWithMessage("no add-on next to an image with Google inside").that(plan(b).lp.placed.get("lumen_gapps_addon_b")).isNull();
    }

    /** google e2e refused: yes when the image would follow a Google edition channel */
    @Test
    void aChannelOfTheOtherEditionIsRefused() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put("ro.lumen.ota.manifest_url", HB_URL.replace("-nogms.json", "-gms.json"));
        s.d.props.put(Google.PROP, "on");
        refused(s, "google", "no update channel");
    }

    /** google e2e: dry run with yes writes nothing (the add-on step is a WOULD line) */
    @Test
    void theDryRunWritesNoAddOn() throws Exception {
        Scenario s = hb();
        kit(s, true);
        s.d.props.put(Google.PROP, "on");
        String id = checkOk(s);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        assertWithMessage("rc").that(run(s, "dry", id)).isEqualTo(0);
        assertWithMessage("partitions").that(s.snapshot()).isEqualTo(before);
        assertWithMessage("super changed").that(Arrays.equals(sup, s.superBytes())).isTrue();
        assertWithMessage("WOULD line").that(s.d.log.stream().anyMatch(l -> l.startsWith("WOULD: dm-linear lumen_dsu_gapps"))).isTrue();
    }

    /** google e2e: a Lumen source slot's own add-on is replaced by the fresh one (never two) */
    @Test
    void theAddOnOfTheStockSlotIsReplaced() throws Exception {
        Scenario s = new Scenario(dir(), true);
        kit(s, true);
        s.d.props.put(Google.PROP, "on");
        Plan p = plan(s);
        if (p.ok()) {
            Lp.Metadata nm = Lp.parse(p.lp.blob, 0, p.lp.blob.length);
            int n = 0;
            for (Lp.Partition x : nm.parts) if (x.name.startsWith("lumen_gapps_addon")) n++;
            assertWithMessage("one lumen_gapps_addon in the new table").that(n).isEqualTo(1);
            assertWithMessage("not listed as dropped").that(p.lp.dropped.contains("lumen_gapps_addon_b")).isFalse();
        } else {
            assertWithMessage("refused by google: " + failing(p)).that(failing(p) != null && !failing(p).startsWith("google:")).isTrue();
        }
    }
}
