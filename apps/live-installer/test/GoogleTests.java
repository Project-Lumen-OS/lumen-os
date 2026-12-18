// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.lumen.dsuinstall.DsuTests.QUIET;
import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.dir;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.hb;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;

/**
 * "Google services: yes or no" (Google.java, Erofs.java and the engine's google step): the default, the saved choice,
 * the update channel of each choice, refusals (nothing written), the add-on image, the fake HB end to end.
 * Run from DsuTests.main; DSU_ONLY=google runs only these (the mutants of tools/devices/test/dsu_google_mutate.py).
 */
final class GoogleTests {
    private GoogleTests() {}

    static final String HB_URL = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-hb-nogms.json";

    /** made-up add-on files (MindTheGapps structure: members under system/) */
    static final Map<String, byte[]> FILES = new LinkedHashMap<>();
    static {
        FILES.put("product/app/GoogleTTS/GoogleTTS.apk", bytes(9000, 1));
        FILES.put("product/priv-app/GmsCore/GmsCore.apk", bytes(20000, 2));
        FILES.put("product/etc/permissions/privapp-permissions-google-p.xml", bytes(700, 3));
        FILES.put("system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk", bytes(5000, 4));
        FILES.put("system/etc/permissions/com.google.android.maps.xml", bytes(300, 5));
        FILES.put("product/lib/libempty.so", new byte[0]);
    }

    static byte[] bytes(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (i * 31 + seed * 7);
        return b;
    }

    static byte[] zip(Map<String, byte[]> files, String extra) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry("system/" + e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
            if (extra != null) { z.putNextEntry(new ZipEntry(extra)); z.write(1); z.closeEntry(); }
        }
        return bo.toByteArray();
    }

    static String allow(byte[] zip, Map<String, byte[]> files, String url) {
        StringBuilder b = new StringBuilder("# test Google allow-list\n");
        b.append("zip=").append(Bin.hex(Bin.sha256(zip))).append(" MindTheGapps-test-arm-ATV.zip size=").append(zip.length)
                .append(" part=536870912 gmsversion=14_test url=").append(url).append('\n');
        for (Map.Entry<String, byte[]> e : files.entrySet())
            b.append(Bin.hex(Bin.sha256(e.getValue()))).append(' ').append(e.getValue().length).append(' ').append(e.getKey()).append('\n');
        return b.toString();
    }

    /** The fake HB as a no-Google image with the add-on support and its manifest URL; the zip downloaded when dl. */
    static Google.Zip kit(Scenario s, boolean dl) throws Exception {
        byte[] z = zip(FILES, null);
        String al = allow(z, FILES, "https://github.com/MindTheGapps/test/releases/download/x/MindTheGapps-test-arm-ATV.zip");
        s.put(Google.ALLOW, al.getBytes(StandardCharsets.US_ASCII));
        s.put(Google.BOOT_SCRIPT, "#!/system/bin/sh\n".getBytes(StandardCharsets.US_ASCII));
        s.d.props.put("ro.lumen.gms", "0");
        s.d.props.put("ro.lumen.ota.manifest_url", HB_URL);
        Google.Zip gz = Google.parseAllow(al).get(0);
        if (dl) s.put(Google.zipPath(gz), z);
        return gz;
    }

    static Google.Offer addon(String gapps) throws IOException {
        byte[] z = zip(FILES, null);
        return Google.offer("0", gapps, allow(z, FILES, "https://example.org/g.zip"), true);
    }

    static void all() throws Exception {
        fetch();
        // ------------------------------------------------------------------------------- the choice (pure logic)
        t("google: no-Google trial: default no, yes and no both possible", () -> {
            Google.Offer o = addon("none");
            eq(o.kind, GoogleKind.ADDON, "kind");
            check(!o.defaultOn && o.canChoose(), "default off, choosable");
            check(!Google.decide(o, "").on && Google.decide(o, "").refusal == null, "default = no");
            check(Google.decide(o, "on").on && Google.decide(o, "on").refusal == null, "yes");
            check(!Google.decide(o, "off").on && Google.decide(o, "off").refusal == null, "no");
        });
        t("google: a trial that runs with its add-on (sys.lumen.gapps_addon=ok) defaults to yes", () -> {
            Google.Offer o = addon("ok");
            check(o.defaultOn, "default on");
            check(Google.decide(o, "").on && Google.decide(o, null).on, "default = yes");
            check(!addon("bad:size").defaultOn && !addon("").defaultOn, "only ok counts");
        });
        t("google: an image with Google inside: only yes; no is refused", () -> {
            Google.Offer o = Google.offer("1", "", null, false);
            eq(o.kind, GoogleKind.BUILT_IN, "kind");
            check(o.defaultOn && !o.canChoose(), "fixed on");
            check(Google.decide(o, "").on && Google.decide(o, "on").refusal == null, "yes");
            check(Google.decide(o, "off").refusal != null, "no refused");
        });
        t("google: no add-on support: only no; yes is refused with the reason", () -> {
            for (Google.Offer o : new Google.Offer[] {Google.offer("0", "", null, true), Google.offer("0", "", "zip=x", false),
                    Google.offer("", "", null, false), Google.offer("0", "", "# empty\n", true)}) {
                eq(o.kind, GoogleKind.NONE, "kind " + o.why);
                check(!o.defaultOn, "default off");
                check(Google.decide(o, "").refusal == null && !Google.decide(o, "").on, "no is fine");
                check(Google.decide(o, "on").refusal != null && Google.decide(o, "on").refusal.contains(o.why), "yes refused");
            }
        });
        t("google: an unknown choice word is refused, never guessed", () -> {
            check(Google.decide(addon("none"), "yes").refusal != null, "yes (not on/off)");
            check(Google.decide(addon("none"), "1").refusal != null, "1");
            check(Google.decide(addon("none"), " ON ").on, "case and spaces");
        });
        t("google: the allow-list parser refuses paths outside the add-on trees, bad hashes, orphan lines", () -> {
            String z = "zip=" + "a".repeat(64) + " G.zip size=1 url=https://x/G.zip\n";
            String[] bad = {z + "a".repeat(64) + " 1 vendor/lib/x.so\n", z + "a".repeat(64) + " 1 product/../x\n",
                    z + "xyz 1 product/x\n", "a".repeat(64) + " 1 product/x\n", "zip=abc G.zip\n", z + "a".repeat(64) + " big product/x\n",
                    "zip=" + "a".repeat(64) + " ../G.zip\n"};
            for (String b : bad) {
                boolean threw = false;
                try { Google.parseAllow(b); } catch (IOException e) { threw = true; }
                check(threw, "accepted: " + b);
            }
            List<Google.Zip> ok = Google.parseAllow(z + "a".repeat(64) + " 1 product/x\n");
            eq(ok.get(0).files.size(), 1, "one file");
            eq(ok.get(0).url, "https://x/G.zip", "url");
        });
        t("google: the real HB allow-list gives the MindTheGapps arm ATV zip and its official URL", () -> {
            File f = new File(System.getProperty("gsi"), "devices/g0130/image/gapps_allow.txt");
            Google.Offer o = Google.offer("0", "", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), true);
            eq(o.kind, GoogleKind.ADDON, "kind " + o.why);
            eq(o.zip.sha256, "b8d81621106d045cb85bb7e540cb9a09eacd883fa5f1b24a67e7181d687a9623", "zip sha256");
            check(o.zip.url.startsWith("https://github.com/MindTheGapps/"), "official URL " + o.zip.url);
            check(o.zip.files.size() > 10, "files");
        });

        // ------------------------------------------------------------------------------- updates follow the choice
        t("google: updates: both choices on a no-Google image follow its no-Google channel (the add-on stays)", () -> {
            Google.Offer o = addon("none");
            eq(Google.channel(HB_URL, o, true), HB_URL, "yes");
            eq(Google.channel(HB_URL, o, false), HB_URL, "no");
            String beta = HB_URL.replace("-nogms.json", "-test.json");
            eq(Google.channel(beta, o, true), beta, "beta channel of the same edition");
            check(Google.channel(HB_URL.replace("-nogms.json", "-gms.json"), o, true) == null, "a Google edition channel is never followed");
            check(Google.channel("http://x/update-hb-nogms.json", o, true) == null, "plain http");
            check(Google.channel("", o, false) == null, "no URL");
        });
        t("google: updates: an image with Google inside follows its own channel, only with yes", () -> {
            Google.Offer o = Google.offer("1", "", null, false);
            String u = "https://example.org/update-lab-gms.json";
            eq(Google.channel(u, o, true), u, "yes");
            check(Google.channel(u, o, false) == null, "no");
            Google.Offer none = Google.offer("0", "", null, false);
            check(Google.channel(HB_URL, none, true) == null, "yes without add-on support");
            eq(Google.channel(HB_URL, none, false), HB_URL, "no without add-on support");
        });

        // ------------------------------------------------------------------------------- the app's saved choice
        t("google: the saved choice: none -> default; saved yes / no wins; a kind that cannot choose ignores it", () -> {
            File d = dir("gchoice");
            check(Google.load(d) == null, "nothing saved");
            Google.Offer o = addon("none");
            check(!Google.shown(o, Google.load(d)), "default no");
            Google.save(d, true);
            eq(Google.load(d), Boolean.TRUE, "saved yes");
            check(Google.shown(o, Google.load(d)), "shown yes");
            Google.save(d, false);
            eq(Google.load(d), Boolean.FALSE, "saved no");
            check(!Google.shown(addon("ok"), Google.load(d)), "saved no beats the default yes");
            Files.write(new File(d, Google.CHOICE_FILE).toPath(), "maybe\n".getBytes(StandardCharsets.US_ASCII));
            check(Google.load(d) == null, "garbage = not chosen");
            check(Google.shown(Google.offer("1", "", null, false), Boolean.FALSE), "built-in: always yes");
            check(!Google.shown(Google.offer("0", "", null, false), Boolean.TRUE), "no support: always no");
            check(!new File(d, Google.CHOICE_FILE + ".tmp").exists(), "no temp file left");
        });

        // ------------------------------------------------------------------------------- the add-on image
        t("google: erofs add-on: deterministic, every file checked, MANIFEST in the lumen_gapps_addon.sh format", () -> {
            byte[] z = zip(FILES, "system/build.prop");
            Google.Zip gz = Google.parseAllow(allow(z, FILES, "https://x/g.zip")).get(0);
            Erofs.Layout L = Erofs.layout(Google.items(gz));
            File zf = new File(dir("gimg"), "g.zip");
            Files.write(zf.toPath(), z);
            File a = new File(zf.getParentFile(), "a.img"), b = new File(zf.getParentFile(), "b.img");
            String ha = build(L, zf, a), hb = build(L, zf, b);
            eq(ha, hb, "same bytes twice");
            eq(a.length(), L.bytes(), "size = layout");
            eq(L.bytes() % 4096, 0L, "whole blocks");
            byte[] img = Files.readAllBytes(a.toPath());
            eq(Bin.u32le(img, 1024), 0xE0F5E1E2L, "erofs magic");
            eq(Bin.u16le(img, 1024 + 14) * 32, 1152, "root inode right after the superblock (nid 36)");
            String mf = new String(Google.manifest(gz), StandardCharsets.UTF_8);
            check(mf.contains("\nzip=" + gz.sha256 + " MindTheGapps-test-arm-ATV.zip\n"), "zip line (sha + name only)");
            check(new String(img, StandardCharsets.ISO_8859_1).contains(mf), "MANIFEST stored in the image");
            check(Google.checkZip(zf, gz) == null, "zip ok");
        });
        t("google: erofs add-on refused: a changed file, a wrong size, a missing member (no image left)", () -> {
            byte[] z = zip(FILES, null);
            Google.Zip gz = Google.parseAllow(allow(z, FILES, "https://x/g.zip")).get(0);
            Erofs.Layout L = Erofs.layout(Google.items(gz));
            File dd = dir("gbad");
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
                check(threw, "accepted a zip that differs from the allow-list (" + i + ")");
                check(!out.exists(), "a refused image is deleted");
            }
            File zf = new File(dd, "short.zip");
            Files.write(zf.toPath(), Arrays.copyOf(z, z.length - 1));
            check(Google.checkZip(zf, gz).contains("bytes"), "short zip");
            byte[] y = z.clone();
            y[10] ^= 1;
            Files.write(zf.toPath(), y);
            check(Google.checkZip(zf, gz).contains("not the allow-listed"), "changed zip");
            check(Google.checkZip(new File(dd, "none.zip"), gz).contains("not downloaded"), "missing zip");
        });

        // ------------------------------------------------------------------------------- engine, fake HB
        t("google e2e: yes = lumen_gapps_addon_b with the checked add-on image, through the new table; channel unchanged", () -> {
            Scenario s = hb("gyes");
            kit(s, true);
            s.d.props.put(Google.PROP, "on");
            String id = checkOk(s);
            eq(s.d.prop(Google.PLAN_PROP), "on", "plan holds yes");
            eq(s.d.prop(Google.KIND_PROP), "addon", "kind");
            eq(s.d.prop(Google.DEFAULT_PROP), "off", "default of this trial");
            Engine.Plan p = plan(s);
            Lp.Placement gp = p.lp.placed.get("lumen_gapps_addon_b");
            check(gp != null, "lumen_gapps_addon_b planned");
            eq(p.gappsFile.length(), p.gappsLayout.bytes(), "image size");
            byte[] img = Files.readAllBytes(p.gappsFile.toPath());
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
            byte[] sup = s.superBytes();
            Lp.Metadata nm = Lp.readSlot(sup, 1, false);
            Lp.Partition q = nm.find("lumen_gapps_addon_b");
            check(q != null && q.extents.size() == 1, "lumen_gapps_addon_b in the new table");
            eq(q.group, "default", "group default (as fastbootd creates the add-on)");
            long off = q.extents.get(0).targetData * 512;
            check(Arrays.equals(Arrays.copyOfRange(sup, (int) off, (int) off + img.length), img), "the add-on image in super");
            check(s.d.log.stream().anyMatch(l -> l.startsWith("checked through the new table: lumen_gapps_addon_b")), "read back through the table");
            eq(Google.channel(s.d.prop("ro.lumen.ota.manifest_url"), p.googleOffer, true), HB_URL, "updates: the same no-Google channel");
            check(nm.find("system_b") != null && nm.find("lumen_blobs_b") != null, "system and blobs as before");
        });
        t("google e2e: no = no lumen_gapps_addon_b, same writes as before this feature", () -> {
            Scenario s = hb("gno");
            kit(s, true);
            s.d.props.put(Google.PROP, "off");
            String id = checkOk(s);
            eq(s.d.prop(Google.PLAN_PROP), "off", "plan holds no");
            Engine.Plan p = plan(s);
            check(p.lp.placed.get("lumen_gapps_addon_b") == null && p.gappsFile == null, "no add-on planned");
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc");
            Lp.Metadata nm = Lp.readSlot(s.superBytes(), 1, false);
            check(nm.find("lumen_gapps_addon_b") == null, "no lumen_gapps_addon_b in the new table");
            check(s.d.log.stream().anyMatch(l -> l.equals("Google services: not chosen")), "said so");
            check(s.d.events.stream().noneMatch(e -> e.contains("lumen_dsu_gapps")), "no add-on device");
        });
        t("google e2e: the default (no choice sent) is the trial's own state", () -> {
            Scenario s = hb("gdef");
            kit(s, true);
            checkOk(s);
            eq(s.d.prop(Google.PLAN_PROP), "off", "no add-on in the trial = no");
            s.d.props.put("sys.lumen.gapps_addon", "ok");
            checkOk(s);
            eq(s.d.prop(Google.PLAN_PROP), "on", "the trial runs with Google = yes");
            eq(s.d.prop(Google.DEFAULT_PROP), "on", "default published");
        });
        t("google e2e refused: yes without the download, or with a damaged one: check fails, nothing written", () -> {
            for (int k = 0; k < 2; k++) {
                Scenario s = hb("gmiss" + k);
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
                eq(RootMain.run(s.d, "check", null, QUIET), 1, "check rc");
                eq(s.d.prop("sys.lumen.dsu.state"), "blocked", "blocked");
                eq(s.d.prop("sys.lumen.dsu.plan"), "", "no plan id");
                eq(s.d.prop(Google.PLAN_PROP), "on", "the choice is still yes (never silently turned to no)");
                eq(s.snapshot(), before, "partitions");
                check(Arrays.equals(sup, s.superBytes()), "super changed");
            }
        });
        t("google e2e refused: the choice changed after the check = stale plan, nothing written", () -> {
            Scenario s = hb("gstale");
            kit(s, true);
            s.d.props.put(Google.PROP, "off");
            String id = checkOk(s);
            s.d.props.put(Google.PROP, "on");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "stock safe");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super changed");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal")), "a write: " + s.d.events);
        });
        t("google e2e refused: yes on an image without add-on support, no on an image with Google inside", () -> {
            Scenario s = hb("gnone");
            s.d.props.put("ro.lumen.gms", "0");
            s.d.props.put(Google.PROP, "on");
            refused(s, "google", "cannot add Google services");
            Scenario b = hb("gbuilt");
            b.d.props.put("ro.lumen.gms", "1");
            b.d.props.put(Google.PROP, "off");
            refused(b, "google", "cannot be left out");
            b.d.props.put(Google.PROP, "on");
            checkOk(b);
            check(plan(b).lp.placed.get("lumen_gapps_addon_b") == null, "no add-on next to an image with Google inside");
        });
        t("google e2e refused: yes when the image would follow a Google edition channel", () -> {
            Scenario s = hb("gchan");
            kit(s, true);
            s.d.props.put("ro.lumen.ota.manifest_url", HB_URL.replace("-nogms.json", "-gms.json"));
            s.d.props.put(Google.PROP, "on");
            refused(s, "google", "no update channel");
        });
        t("google e2e: dry run with yes writes nothing (the add-on step is a WOULD line)", () -> {
            Scenario s = hb("gdry");
            kit(s, true);
            s.d.props.put(Google.PROP, "on");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "rc");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super changed");
            check(s.d.log.stream().anyMatch(l -> l.startsWith("WOULD: dm-linear lumen_dsu_gapps")), "WOULD line");
        });
        t("google e2e: a Lumen source slot's own add-on is replaced by the fresh one (never two)", () -> {
            Scenario s = new Scenario(dir("glumen"), true);
            kit(s, true);
            s.d.props.put(Google.PROP, "on");
            Engine.Plan p = plan(s);
            if (p.ok()) {
                Lp.Metadata nm = Lp.parse(p.lp.blob, 0, p.lp.blob.length);
                int n = 0;
                for (Lp.Partition x : nm.parts) if (x.name.startsWith("lumen_gapps_addon")) n++;
                eq(n, 1, "one lumen_gapps_addon in the new table");
                check(!p.lp.dropped.contains("lumen_gapps_addon_b"), "not listed as dropped");
            } else {
                check(DsuTests.failing(p) != null && !DsuTests.failing(p).startsWith("google:"), "refused by google: " + DsuTests.failing(p));
            }
        });
    }

    /** The download of the zip over the shared parallel download (FetchTests: a GitHub-like server on a bad line). */
    static void fetch() throws Exception { FetchTests.all(); }

    static String build(Erofs.Layout L, File zf, File out) throws IOException {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(zf)) {
            return Erofs.build(L, m -> {
                ZipEntry e = zip.getEntry(m);
                return e == null ? null : zip.getInputStream(e);
            }, out, null);
        }
    }

    /** Cli gappsimg ALLOW ZIP OUT: the add-on image of the first zip= block (test/run.sh checks it with erofs-utils). */
    static void cli(String allow, String zip, String out) throws IOException {
        Google.Zip gz = Google.parseAllow(new String(Files.readAllBytes(new File(allow).toPath()), StandardCharsets.UTF_8)).get(0);
        String bad = Google.checkZip(new File(zip), gz);
        if (bad != null) throw new IOException(bad);
        Erofs.Layout L = Erofs.layout(Google.items(gz));
        String h = build(L, new File(zip), new File(out));
        try (FileOutputStream o = new FileOutputStream(out + ".sha256")) { o.write((h + "\n").getBytes(StandardCharsets.US_ASCII)); }
        System.out.println(h + " " + L.bytes() + " " + L.inodes());
    }
}
