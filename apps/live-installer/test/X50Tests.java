// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.lumen.dsuinstall.DsuTests.QUIET;
import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.dir;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.failing;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;
import static org.lumen.dsuinstall.DsuTests.viaTable;

/**
 * The X50 family open for the install from the trial (2026-11-13, gsi-stock analysis): the X50
 * Ultra G0111 and the X50 Ultra Max G0100 on the fake X50 of {@link Scenario} (model "x50": the G0111 dump, stock
 * 1.2.64, slot a, AIDL boot HAL, VNDK v34 .apex, the eye-protection drawer, optee / owl / satf / xgimiconfig /
 * vbmeta_system with the same image and another tail in slot b). The table rows, the profile data, check, dry run,
 * real install (the stock slot byte for byte untouched but vbmeta_a, the stock vbmeta with flags 3 after the switch:
 * every image of the family carries the updater, whose updates go to slot a), every refusal with
 * nothing written, and the write guard. Every case name starts with "x50" (the mutants of
 * tools/devices/test/dsu_x50_mutate.py run -Donly=x50).
 */
final class X50Tests {
    private X50Tests() {}

    /** what the install may change on the X50: the copies (differ in the fake), vbmeta_b, misc. Never a byte of slot a. */
    static final List<String> WRITTEN = Arrays.asList("optee_b", "owl_b", "satf_b", "xgimiconfig_b", "vbmeta_system_b", "vbmeta_b", "vbmeta_a", "misc");

    /** the X50 family models of the fake: model code, image codename, stock product */
    static final String[][] FAMILY = {{"G0111", "g0111", "Product_dianapro"}, {"G0100", "g0100", "Product_dianamax"},
            {"H0061", "h0061", "Product_dianahy"}, {"H0062", "h0062", "Product_dianahypro"}, {"H0063", "h0063", "Product_dianahymax"}};

    /** the TITAN Noir line: model code, profile id, name, image codename, stock product */
    static final String[][] TITANS = {{"H0061", "titannoir", "XGIMI TITAN Noir", "h0061", "Product_dianahy"},
            {"H0062", "titanpro", "XGIMI TITAN Noir Pro", "h0062", "Product_dianahypro"},
            {"H0063", "titanmax", "XGIMI TITAN Noir Max", "h0063", "Product_dianahymax"}};

    /** the fake X50 as model code m (a FAMILY row, else the Ultra's image and product) on stock version v ("" = unknown) */
    static Scenario at(String n, String m, String v) throws Exception {
        Scenario s = new Scenario(dir(n), false, "x50");
        s.d.props.put("ro.boot.xgimi.modelname", m);
        String[] f = FAMILY[0];
        for (String[] r : FAMILY) if (r[0].equals(m)) f = r;
        s.d.props.put("ro.lumen.device", f[1]);
        if (v.isEmpty()) s.d.props.remove("ro.vendor.build.version.incremental");
        else s.d.props.put("ro.vendor.build.version.incremental", "v" + v);
        s.d.props.put("ro.vendor.xgimi.product.name", f[2]);
        return s;
    }

    static Scenario x50(String n) throws Exception { return at(n, "G0111", "1.2.64"); }

    /**
     * The maintainer switch of beta1..beta3 (a root-only property and a plan file with the plan id): gone from the engine;
     * the cases set it to prove it opens nothing and changes nothing.
     */
    static void oldSwitch(Scenario s, String id) throws Exception {
        s.d.props.put("ro.lumen.dsu_install.stock_write", "1");
        Files.write(new File(s.d.workDir(), "owner_write.plan").toPath(), id.getBytes(StandardCharsets.US_ASCII));
    }

    static byte[] read(Scenario s, String part) throws Exception { return Files.readAllBytes(s.d.f(s.d.byName(part)).toPath()); }

    /** a real install on s; returns the plan; asserts what changed and what did not */
    static Engine.Plan install(Scenario s, boolean google) throws Exception {
        String id = checkOk(s);
        eq(s.d.prop("sys.lumen.dsu.live"), "1", "published live");
        eq(s.d.prop("sys.lumen.dsu.gate"), "live", "published gate");
        Engine.Plan p = plan(s);
        eq(p.id, id, "plan id stable");
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes();
        byte[] misc0 = read(s, "misc"), va0 = read(s, "vbmeta_a");
        eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
        eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
        Map<String, String> after = s.snapshot();
        for (String k : before.keySet()) {
            boolean changed = !before.get(k).equals(after.get(k));
            check(changed == WRITTEN.contains(k), k + (changed ? " changed" : " did not change"));
        }
        for (String n : new String[] {"optee", "owl", "satf", "xgimiconfig", "vbmeta_system"}) eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
        for (String k : before.keySet()) if (k.endsWith("_a") && !k.equals("vbmeta_a")) eq(after.get(k), before.get(k), k + " (the stock slot) untouched");
        eq(after.get("vbmeta_system_a"), before.get("vbmeta_system_a"), "vbmeta_system_a untouched");
        eq(Avb.flags(va0), 0L, "the fake stock vbmeta_a had flags 0");
        check(Arrays.equals(read(s, "vbmeta_b"), Avb.withFlags(va0, 3)), "vbmeta_b = the stock vbmeta_a with flags 3");
        check(Arrays.equals(read(s, "vbmeta_a"), Avb.withFlags(va0, 3)), "vbmeta_a = the stock vbmeta with flags 3 (updates boot from slot a)");
        int iAct = -1, iVa = -1;
        for (int i = 0; i < s.d.log.size(); i++) {
            if (s.d.log.get(i).startsWith("slot b active")) iAct = i;
            if (s.d.log.get(i).startsWith("written: vbmeta_a")) iVa = i;
        }
        check(iAct >= 0 && iVa > iAct, "vbmeta_a only after the verified switch: " + iAct + " / " + iVa);
        byte[] misc = read(s, "misc");
        check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "no wipe request");
        eq(Misc.decode(Arrays.copyOfRange(misc, 2048, 2080)).describe(),
                "a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0", "A/B block: b first with tries, a the fallback");
        check(Arrays.equals(Arrays.copyOfRange(misc, 2080, misc.length), Arrays.copyOfRange(misc0, 2080, misc0.length)), "misc beyond the two blocks");
        byte[] sup = s.superBytes();
        List<long[]> ok = new ArrayList<>();
        for (Lp.Placement pl : p.lp.placed.values()) ok.add(new long[] {pl.offsetBytes(), pl.offsetBytes() + pl.bytes()});
        ok.add(new long[] {p.lp.primaryOffset, p.lp.primaryOffset + p.lp.metadataMaxSize});
        ok.add(new long[] {p.lp.backupOffset, p.lp.backupOffset + p.lp.metadataMaxSize});
        for (int i = 0; i < sup.length; i += 4096) {
            if (Arrays.equals(Arrays.copyOfRange(sup, i, i + 4096), Arrays.copyOfRange(sup0, i, i + 4096))) continue;
            boolean in = false;
            for (long[] r : ok) if (i >= r[0] && i < r[1]) in = true;
            check(in, "super changed outside the plan at byte " + i);
        }
        byte[] head = Arrays.copyOf(sup, s.head.length);
        eq(Lp.readSlot(head, 0, false).sha256, Lp.readSlot(s.head, 0, false).sha256, "slot a table");
        eq(Lp.readSlot(head, 0, true).sha256, Lp.readSlot(s.head, 0, true).sha256, "slot a backup table");
        Lp.Metadata nb = Lp.readSlot(head, 1, false);
        eq(nb.sha256, p.lp.newTableSha256, "slot b primary");
        eq(Lp.readSlot(head, 1, true).sha256, p.lp.newTableSha256, "slot b backup");
        List<String> names = new ArrayList<>();
        for (Lp.Partition q : nb.parts) names.add(q.name);
        for (String q : names) check(q.endsWith("_b"), "slot b table names " + q);
        eq(names.contains("lumen_gapps_addon_b"), google, "lumen_gapps_addon_b in the table");
        for (String part : new String[] {"vendor", "product", "system_ext"})
            eq(nb.find(part + "_b").extents.get(0).targetData, Lp.readSlot(s.head, 0, false).find(part + "_a").extents.get(0).targetData, part + " shared");
        byte[] img = Files.readAllBytes(s.system.toPath());
        eq(Bin.hex(Bin.sha256(viaTable(sup, nb.find("system_b"), img.length))), Bin.hex(Bin.sha256(img)), "system_b = the running image");
        byte[] blobs = viaTable(sup, nb.find("lumen_blobs_b"), 16 << 20);
        check(Arrays.equals(blobs, p.blobsImage), "lumen_blobs_b content");
        Map<String, byte[]> tar = Blobs.untar(blobs);
        check(tar.containsKey("bin/nativeui") && Arrays.equals(tar.get("bin/nativeui"), s.files.get("bin/nativeui")), "eye-protection drawer in the blobs");
        check(new String(tar.get("MANIFEST"), StandardCharsets.US_ASCII).startsWith("set=" + Revisions.X50_BLOBS_SET + "\n"), "manifest set");
        if (google) {
            byte[] g = viaTable(sup, nb.find("lumen_gapps_addon_b"), (int) p.gappsLayout.bytes());
            eq(Bin.hex(Bin.sha256(g)), p.gappsSha, "lumen_gapps_addon_b = the checked add-on");
        }
        check(s.d.gsiCalls.contains("wipe"), "DSU wiped " + s.d.gsiCalls);
        List<String> ev = s.d.events;
        int unb = ev.indexOf("hal setUnbootable 1"), act = ev.indexOf("hal setActive 1"), first = -1, miscW = -1;
        for (int i = 0; i < ev.size(); i++) {
            String e = ev.get(i);
            if (first < 0 && e.startsWith("write-open") && !e.contains("lumen_dsu/")) first = i;
            if (e.equals("write-open /dev/block/by-name/misc")) miscW = i;
            check(!e.equals("hal setUnbootable 0") && !e.equals("hal setActive 0"), "a HAL call on the stock slot: " + e);
            check(!e.startsWith("write-open /dev/block/by-name/") || e.endsWith("_b") || e.endsWith("/misc") || e.endsWith("/super")
                            || e.endsWith("/vbmeta_a"), "write-open outside slot b, misc, super and the stock vbmeta: " + e);
            check(!e.startsWith("write-open /dev/block/by-name/vbmeta_system_a"), "vbmeta_system_a opened for writing: " + e);
        }
        check(unb >= 0 && unb < first && miscW >= 0 && miscW < act, "order: unbootable first, wipe request before the switch: " + ev);
        eq(RootMain.run(s.d, "reboot", null, QUIET), 0, "reboot");
        check(ev.contains("reboot reboot,recovery"), "restart into the recovery wipe");
        return p;
    }

    static void all() throws Exception {
        // ------------------------------------------------------------------------------- the table and the profiles
        t("x50: the table: G0111 and G0100 LIVE on 1.2.64, 1.3.38 and 1.2.66, both DRY on 1.2.54, every other version refused", () -> {
            eq(Revisions.live("x50").toString(), "[G0111 1.2.64, G0111 1.3.38, G0111 1.2.66]",
                    "X50 Ultra LIVE rows (2026-11-13, 1.3.38 after the live trials 2026-11-21, 1.2.66: the 1.2.64 dump's inputs)");
            eq(Revisions.live("x50max").toString(), "[G0100 1.2.64, G0100 1.3.38, G0100 1.2.66]", "X50 Ultra Max LIVE rows (2026-11-24)");
            check(Revisions.G0100_LIVE, "G0100_LIVE is on (2026-11-24: install on the Ultra Max)");
            eq(Revisions.liveVersions("G0111").toString(), "[1.2.64, 1.3.38, 1.2.66]", "versions that install on the G0111");
            eq(Revisions.liveVersions("G0100").toString(), "[1.2.64, 1.3.38, 1.2.66]", "versions that install on the G0100");
            eq(Revisions.models("x50").toString(), "[G0111]", "X50 Ultra codes");
            eq(Revisions.models("x50max").toString(), "[G0100]", "X50 Ultra Max codes");
            for (String[] pm : new String[][] {{"x50", "G0111", "Product_dianapro", "LIVE"}, {"x50max", "G0100", "Product_dianamax", "LIVE"}}) {
                eq(Revisions.lookup(pm[0], pm[1], "1.2.54").verdict, RevisionVerdict.DRY, pm[1] + " 1.2.54 check and dry run");
                eq(Revisions.lookup(pm[0], pm[1], "1.3.38").verdict, RevisionVerdict.valueOf(pm[3]), pm[1] + " 1.3.38 as 1.2.64");
                // stock 1.2.66 (stock analysis): the 1.2.64 inputs, one object for both models
                eq(Revisions.lookup(pm[0], pm[1], "1.2.66").verdict, RevisionVerdict.valueOf(pm[3]), pm[1] + " 1.2.66 as 1.2.64");
                eq(Revisions.lookup(pm[0], pm[1], "1.2.66").product, pm[2], pm[1] + " 1.2.66 stock product");
                for (String v : new String[] {"1.2.70", "1.2.53", "1.2.65", "1.2.67", "1.2.660", "1.3.37", "1.3.380", "6.15.58", ""})
                    eq(Revisions.lookup(pm[0], pm[1], v).verdict, RevisionVerdict.REFUSE, pm[1] + " version '" + v + "'");
                eq(Revisions.lookup(pm[0], pm[1], "1.2.64").verdict, RevisionVerdict.valueOf(pm[3]), pm[1] + " 1.2.64");
                for (Revisions.Row r : Revisions.TABLE) {
                    if (!r.profile.equals(pm[0])) continue;
                    check(r.model.equals(pm[1]) && r.note.contains("X50_INSTALL_OPEN.md") && r.label.startsWith("XGIMI X50 Ultra"), "row text " + r);
                    if (r.verdict != RevisionVerdict.REFUSE) {
                        eq(r.product, pm[2], "stock product (xgimiconfig system.ini ProductName) " + r);
                        eq(r.blobsSet, Revisions.X50_BLOBS_SET, "blobs set " + r);
                    }
                }
                check(Revisions.lookup("hb", pm[1], "1.2.64") == null && Revisions.lookup("z9x", pm[1], "1.2.64") == null, pm[1] + " never in an HB or Z9X row");
            }
            eq(Revisions.X50_BLOBS_SET, "x50-v1264-c", "the set of devices/g0111/image/x50_blobs_allow.txt");
            check(Profile.of("G0111") == Profile.X50 && Profile.of("G0100") == Profile.X50MAX, "model codes -> X50 profiles");
            check(Profile.refusal("G0111") == null && Profile.refusal("G0100") == null, "not refused by model");
            check(Profile.of("G0112") == null, "another model of the same firmware build (RS 50 G0112) is not supported");
        });
        t("x50: profile data: shared vendor/product/system_ext, the XGIMI set of the Z9X, 16 MiB blobs, updates to the stock slot, eye switch", () -> {
            Profile x = Profile.X50;
            eq(x.share.toString(), "[vendor, product, system_ext]", "shared (installer x50 KEEP)");
            eq(x.drop.toString(), "[lumen_gapps_addon]", "dropped");
            // the XGIMI set (vendors/xgimi/modules/lumen-fwcopy): what XGIMI's own update writes, copied from the running slot
            eq(FwSet.of(FwModel.of(x.model), null).copy().toString(), "[boot, bootdata, dtbo, mboot, optee, owl, satf, tvconfig, tvservice, vbmeta_system, xgimiconfig, rom_emmc_boot]", "copied when different, the first stage last");
            // the Z9X set (one partition layout) without xgimiconfig, which the updater copies itself as the last step
            // on the X50 (the vendor writes it at run time: an earlier change, FwModel.lastCopy)
            List<String> z9x = new ArrayList<>(FwSet.updateNames(FwModel.Z9X));
            z9x.remove("xgimiconfig");
            eq(FwSet.updateList(FwModel.of(x.model)), String.join(",", z9x),
                    "the Z9X set without the last copy (one partition layout)");
            eq(FwSet.lastList(FwModel.of(x.model)), "xgimiconfig", "xgimiconfig copied last by the updater");
            check(FwSet.of(FwModel.of(x.model), null).names(org.lumen.fwcopy.Verdict.KEEP_EQUAL).isEmpty(), "nothing kept out on the X50");
            eq(x.blobsSize, 16 << 20, "blobs size (installer x50 BLOBS_SIZE)");
            eq(x.hal, "aidl", "boot HAL");
            eq(x.dataFs, "f2fs", "data fs");
            eq(x.allowList, "/system/etc/lumen/x50_blobs_allow.txt", "allow-list");
            check(x.eyeSwitch, "eye switch");
            check(!Profile.HB.eyeSwitch && !Profile.Z9X.eyeSwitch, "HB / Z9X unchanged");
            Profile m = Profile.X50MAX;
            eq(m.id + " " + m.model + " " + m.name, "x50max G0100 XGIMI X50 Ultra Max", "identity");
            eq(m.share + " " + m.drop + " " + FwModel.of(m.model).family + " " + m.blobsSize + " " + m.hal + " " + m.dataFs + " " + m.allowList
                            + " " + m.eyeSwitch,
                    x.share + " " + x.drop + " " + FwModel.of(x.model).family + " " + x.blobsSize + " " + x.hal + " " + x.dataFs + " " + x.allowList
                            + " " + x.eyeSwitch, "the Ultra Max = the X50 data (one firmware build)");
            check(!Profile.LIVE_MODELS.contains("G0111") && !Profile.LIVE_MODELS.contains("G0100"), "opened by the table, not the legacy list");
        });

        // ------------------------------------------------------------------------------- check, dry run, install
        for (String m : new String[] {"G0111", "G0100"}) {
            boolean live = true;   // G0111 and G0100 (Revisions.G0100_LIVE, 2026-11-24): LIVE rows on 1.2.64
            t("x50: check on the fake " + m + " 1.2.64: ready, " + (live ? "live" : "check only") + ", plan id, vbmeta_a only after the switch; the check writes nothing", () -> {
                Scenario s = at("x50check" + m, m, "1.2.64");
                Map<String, String> before = s.snapshot();
                byte[] sup = s.superBytes();
                String id = checkOk(s);
                eq(id.length(), 64, "plan id");
                eq(s.d.prop("sys.lumen.dsu.model"), m, "model");
                eq(s.d.prop("sys.lumen.dsu.stock"), "1.2.64", "stock");
                eq(s.d.prop("sys.lumen.dsu.gate"), live ? "live" : "dry", "gate");
                eq(s.d.prop("sys.lumen.dsu.live"), live ? "1" : "0", "live");
                Engine.Plan p = plan(s);
                eq(p.copy.toString(), "[optee, owl, satf, vbmeta_system, xgimiconfig]", "copied");
                eq(p.same.toString(), "[boot, bootdata, dtbo, mboot, tvconfig, tvservice, rom_emmc_boot]", "equal (the first stage: both areas hold the vendor's file)");
                eq(p.lp.placed.get("lumen_blobs_b").bytes(), 16L << 20, "blobs 16 MiB");
                eq(p.lp.shared.toString(), "[vendor_b, product_b, system_ext_b]", "shared");
                eq(p.halKind, "aidl", "hal");
                check(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3, "vbmeta_a with flags 3 in the plan");
                Engine.Check vb = p.checks.stream().filter(c -> c.id.equals("vbmeta")).findFirst().orElse(null);
                check(vb != null && vb.level == Engine.OK && vb.text.contains("only after the slot switch"), "vbmeta line " + vb);
                check(p.checks.stream().noneMatch(c -> c.id.equals("owner")), "no owner line any more");
                check(p.checks.stream().anyMatch(c -> c.id.equals("eye") && c.level == Engine.OK), "eye line");
                check(p.checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Engine.OK), "product line");
                check(p.checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Engine.OK && c.text.contains(m)), "config line");
                eq(s.snapshot(), before, "partitions");
                check(Arrays.equals(sup, s.superBytes()), "super");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in check " + s.d.events);
            });
            t("x50: dry run on the " + m + ": nothing written; WOULD lines name only slot b, super, misc, the stock vbmeta and the boot HAL", () -> {
                Scenario s = at("x50dry" + m, m, "1.2.64");
                String id = checkOk(s);
                Map<String, String> before = s.snapshot();
                byte[] sup = s.superBytes();
                eq(RootMain.run(s.d, "dry", id, QUIET), 0, "rc " + s.d.log);
                eq(s.d.prop("sys.lumen.dsu.state"), "dry_done", "state");
                eq(s.snapshot(), before, "partitions");
                check(Arrays.equals(sup, s.superBytes()), "super");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in dry run: " + s.d.events);
                TreeSet<String> targets = new TreeSet<>();
                for (String l : s.d.log) {
                    if (!l.startsWith("WOULD: ")) continue;
                    check(!l.startsWith("WOULD: copy ") || l.matches("WOULD: copy (\\w+)_a -> \\1_b .*"),
                            "a copy not from slot a into slot b: " + l);
                    check(!l.contains("of vbmeta_system_a") && !l.contains("-> vbmeta_system_a"), "a WOULD line writing vbmeta_system_a: " + l);
                    check(!l.contains("vbmeta_a") || l.startsWith("WOULD: write vbmeta_a"), "a WOULD line on the stock vbmeta: " + l);
                    int k = l.indexOf(" of /dev/block/by-name/");
                    if (k > 0) targets.add(l.substring(k + 23, l.length() - 1));
                    if (l.startsWith("WOULD: copy ")) targets.add(l.substring(l.indexOf(" -> ") + 4, l.indexOf(" (")));
                    if (l.startsWith("WOULD: dm-linear ")) targets.add("super");
                    if (l.startsWith("WOULD: zero the first 4 KiB of ")) targets.add(l.substring(31));
                    if (l.startsWith("WOULD: boot HAL ")) check(l.contains("(1)") && !l.contains("(0)"), "a boot HAL call on the stock slot: " + l);
                }
                eq(targets.toString(), "[misc, optee_b, owl_b, satf_b, super, vbmeta_a, vbmeta_b, vbmeta_system_b, xgimiconfig_b]", "partitions the dry run would write");
                for (String x : targets) check(!x.endsWith("_a") || x.equals("vbmeta_a"), "a write on the stock slot: " + x);
            });
            if (live)
                t("x50: real install on the fake " + m + " 1.2.64, Google services no: only the planned writes, the stock slot byte for byte", () -> install(at("x50real" + m, m, "1.2.64"), false));
        }
        t("x50: real install on the fake G0100 1.3.38 (2026-11-24, the Ultra Max open): only the planned writes, the stock slot byte for byte", () ->
                install(at("x50real1338G0100", "G0100", "1.3.38"), false));

        t("x50: real install on the fake G0111 with Google services yes: the checked add-on in lumen_gapps_addon_b", () -> {
            Scenario s = x50("x50google");
            Z9xTests.googleKit(s);
            Engine.Plan p = install(s, true);
            check(p.google.on && p.gappsFile != null, "google on");
        });
        t("x50: an old maintainer switch (property + plan file) changes nothing: 1.2.64 installs as without it, 1.2.54 stays closed", () -> {
            Scenario s = x50("x50oldsw");
            String id = checkOk(s);
            oldSwitch(s, id);
            eq(checkOk(s), id, "same plan with the old switch set");
            Scenario d = at("x50oldsw54", "G0111", "1.2.54");
            String did = checkOk(d);
            oldSwitch(d, did);
            eq(RootMain.run(d.d, "check", null, QUIET), 0, "check rc");
            eq(d.d.prop("sys.lumen.dsu.live"), "0", "1.2.54 not live with the old switch");
            Map<String, String> before = d.snapshot();
            eq(RootMain.run(d.d, "install", did, QUIET), 1, "real install rc");
            eq(d.snapshot(), before, "written");
        });

        // ------------------------------------------------------------------------------- refusals, nothing written
        for (String[] mv : new String[][] {{"G0111", "1.2.54"}, {"G0100", "1.2.54"}}) {
            String m = mv[0], fw = mv[1];
            t("x50: " + m + " on stock " + fw + ": check and dry run; a real install is refused with nothing written", () -> {
                Scenario s = at("x50v" + fw.replace(".", "") + m, m, fw);
                Engine.Plan p = plan(s);
                eq(failing(p), null, "plan");
                checkOk(s);
                eq(s.d.prop("sys.lumen.dsu.live"), "0", "not live");
                eq(s.d.prop("sys.lumen.dsu.gate"), "dry", "gate");
                Map<String, String> before = s.snapshot();
                byte[] sup = s.superBytes();
                eq(RootMain.run(s.d, "install", p.id, QUIET), 1, "real install rc");
                eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
                eq(s.snapshot(), before, "written");
                check(Arrays.equals(sup, s.superBytes()), "super written");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write-open")), "HAL or write: " + s.d.events);
                eq(RootMain.run(s.d, "dry", p.id, QUIET), 0, "dry rc");
            });
            for (String v : new String[] {"1.2.70", "1.2.53", ""})
                t("x50: " + m + " on stock " + (v.isEmpty() ? "of unknown version" : v) + " refused at the check", () -> refused(at("x50v" + m, m, v), "revision", null));
            t("x50: " + m + " with the eye protection off: refused", () -> {
                Scenario s = at("x50eye" + m, m, "1.2.64");
                s.d.props.put(Engine.EYE_PROP, "0");
                refused(s, "eye", "off");
            });
        }
        for (String v : new String[] {"1.2.64", "1.3.38"}) {
            t("x50: eye protection on (any mode, the projector app's copy 1) on stock " + v + ": the eye line passes", () -> {
                Scenario s = at("x50eyeon" + v.replace(".", ""), "G0111", v);
                s.d.props.put(Engine.EYE_PROP, "1");
                RootMain.run(s.d, "check", null, QUIET);
                String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
                check(rep.contains("0\teye\teye protection (stock switch) is on"), v + ": " + rep);
            });
            t("x50: eye protection off on stock " + v + ": refused, the reason names the gear key", () -> {
                Scenario s = at("x50eyeoff" + v.replace(".", ""), "G0111", v);
                s.d.props.put(Engine.EYE_PROP, "0");
                refused(s, "eye", "gear key > Eye protection (any mode)");
            });
        }
        t("x50: the check report is whole on disk when the state turns final (live 1.3.38 trial: the app read no report)", () -> {
            for (String[] c : new String[][] {{"1.3.38", "0", "blocked", "2\teye\t"}, {"1.2.64", "1", "ready", "0\teye\t"}}) {
                Scenario s = at("x50rep" + c[0], "G0111", c[0]);
                s.d.props.put(Engine.EYE_PROP, c[1]);
                File rep = new File(s.d.workDir(), "report.txt");
                Files.write(rep.toPath(), "0\told\ta report of an earlier run\n".getBytes(StandardCharsets.UTF_8));
                String[] seen = {null};
                s.d.onProp = (k, v) -> {
                    if (k.equals("sys.lumen.dsu.state") && !v.equals("checking")) {
                        try { seen[0] = v + "|" + new String(Files.readAllBytes(rep.toPath()), StandardCharsets.UTF_8); }
                        catch (Exception e) { seen[0] = v + "|" + e; }
                    }
                };
                RootMain.run(s.d, "check", null, QUIET);
                check(seen[0] != null && seen[0].startsWith(c[2] + "|"), c[0] + ": final state " + seen[0]);
                check(seen[0].contains("\n" + c[3]) && seen[0].contains("\nPART\t"), c[0] + ": the report at the final state lacks the check lines: " + seen[0].substring(0, Math.min(200, seen[0].length())));
                check(!seen[0].contains("earlier run"), c[0] + ": the app would read the report of an earlier run");
                check(!new File(rep.getPath() + ".part").exists(), c[0] + ": a .part file left behind");
                if (c[2].equals("ready")) {
                    String id = s.d.prop("sys.lumen.dsu.plan");
                    seen[0] = null;
                    eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
                    check(seen[0] != null && seen[0].startsWith("dry_done|") && seen[0].contains("WOULD: "), "dry: report at dry_done " + seen[0]);
                }
            }
        });
        t("x50: a cross-flashed unit (the stock product of the other model) refused, both ways", () -> {
            Scenario s = x50("x50prod");
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dianamax");
            refused(s, "product", "expected Product_dianapro");
            Scenario m = at("x50prodmax", "G0100", "1.2.64");
            m.d.props.put("ro.vendor.xgimi.product.name", "Product_dianapro");
            refused(m, "product", "expected Product_dianamax");
        });
        t("x50: no config folder of the model in the stock vendor: refused", () -> {
            Scenario s = at("x50cfg", "G0100", "1.2.64");
            Files.delete(s.d.f(Profile.XGIMICONFIG + "/G0100/system.ini").toPath());
            refused(s, "config", "G0100");
        });
        t("x50: the image of the other X50 model, an X50 build without a model, a Z9X image: refused", () -> {
            Scenario s = at("x50img", "G0100", "1.2.64");
            s.d.props.put("ro.lumen.device", "g0111");
            refused(s, "image", "Ultra Max");
            Scenario u = x50("x50imgu");
            u.d.props.put("ro.lumen.device", "g0100");
            refused(u, "image", "X50");
            u.d.props.put("ro.lumen.device", "");
            refused(u, "image", null);
            u.d.props.put("ro.lumen.image_family", "z9x");
            u.d.props.put("ro.lumen.version", "1.0.9");
            refused(u, "image", null);
        });
        t("x50: an image with the updater (channel x50-test) installs: vbmeta_a of stock opens after the switch", () -> {
            Scenario s = x50("x50chan");
            s.d.props.put("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-x50-test.json");
            String id = checkOk(s);
            Engine.Plan p = plan(s);
            eq(p.id, id, "plan id");
            check(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3, "vbmeta_a with flags 3 in the plan");
            check(p.checks.stream().noneMatch(c -> c.id.equals("channel")), "no channel line");
            install(s, false);
        });
        t("x50: TITAN Noir, Pro and Max images with the updater (channel <wire id>-test, titan-open-1129) install on 1.3.38: vbmeta_a of stock opens after the switch", () -> {
            for (String[] ti : TITANS) {
                Scenario s = at("titanchan" + ti[0], ti[0], "1.3.38");
                s.d.props.put("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-" + ti[1] + "-test.json");
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.id, id, ti[0] + " plan id");
                check(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3, ti[0] + ": vbmeta_a with flags 3 in the plan");
                check(p.checks.stream().noneMatch(c -> c.id.equals("channel")), ti[0] + ": no channel line");
                Engine.WriteGuard g = new Engine(s.d, null).new WriteGuard(p);
                check(g.why("/dev/block/by-name/vbmeta_a", 0, 4096) != null, ti[0] + ": vbmeta_a refused before the switch");
                g.switched = true;
                eq(g.why("/dev/block/by-name/vbmeta_a", 0, p.vbmetaStockNew.length), null, ti[0] + ": vbmeta_a after the switch");
                install(s, false);
            }
        });
        t("x50: a stock vbmeta_a that already has flags 3 is not planned, and the guard refuses it after the switch too", () -> {
            for (String[] ti : TITANS) {
                Scenario s = at("titanva3" + ti[0], ti[0], "1.3.38");
                s.d.props.put("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-" + ti[1] + "-test.json");
                java.nio.file.Path pa = s.d.f(s.d.byName("vbmeta_a")).toPath();
                Files.write(pa, Avb.withFlags(Files.readAllBytes(pa), 3));
                checkOk(s);
                Engine.Plan p = plan(s);
                check(p.vbmetaStockNew == null, ti[0] + ": vbmeta_a planned although it has flags 3");
                Engine.WriteGuard g = new Engine(s.d, null).new WriteGuard(p);
                g.switched = true;
                check(g.why("/dev/block/by-name/vbmeta_a", 0, 4096) != null, ti[0] + ": vbmeta_a with flags 3 already written after the switch");
            }
        });
        for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"})
            t("x50: " + n + "_b differs from " + n + "_a (another build after an XGIMI update): copied from slot a with the consent, read back, slot a untouched", () -> {
                Scenario s = x50("x50s" + n);
                byte[] b = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                b[100] ^= 1;
                b[b.length - 1] ^= 1;
                s.put(s.d.byName(n + "_b"), b);
                String id = checkOk(s);
                check(plan(s).copy.contains(n), "copied: " + plan(s).copy);
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
                Map<String, String> after = s.snapshot();
                eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
                for (String k : before.keySet()) if (k.endsWith("_a") && !k.equals("vbmeta_a")) eq(after.get(k), before.get(k), k + " (the stock slot) untouched");
                check(!new java.io.File(s.d.workDir(), "fwcopy.state").isFile()
                        || new String(Files.readAllBytes(new java.io.File(s.d.workDir(), "fwcopy.state").toPath())).contains("state=verified"), "journal verified");
            });
        for (String[] mv : new String[][] {{"G0111", "1.2.64"}, {"G0100", "1.2.64"}, {"H0061", "1.2.99"}, {"H0062", "1.2.99"}, {"H0063", "1.2.99"}})
            t("x50: " + mv[0] + " on " + mv[1] + ", the other slot holds another stock build after XGIMI's own update (every pair differs, the MBoot "
                    + "too): not refused, the whole set is in the copy plan, nothing kept as the other slot's own", () -> {
                Scenario s = at("x50other" + mv[0], mv[0], mv[1]);
                List<String> set = FwSet.of(FwModel.of(mv[0]), null).copy();
                set.removeAll(FwSet.postNames(FwModel.of(mv[0])));   // one first stage in both areas here (its own cases: DsuTests.firstStage)
                for (String n : set) {
                    byte[] b = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                    b[100] ^= 1;
                    b[b.length - 1] ^= 1;
                    s.put(s.d.byName(n + "_b"), b);
                }
                Engine.Plan p = plan(s);
                check(p.ok() && p.id != null, "check " + DsuTests.failing(p));
                eq(p.copy.toString(), set.toString(), "copied");
                check(set.contains("mboot") && set.contains("boot") && !set.contains("vbmeta") && !set.contains("rom_emmc_boot"), "the set " + set);
                check(p.kept.isEmpty() && p.otherStock == null, "kept as the other slot's own: " + p.kept + " " + p.otherStock);
                check(Profile.of(mv[0]).marks.isEmpty(), "no slot-set rule in the X50 family");
            });
        t("x50: the XGIMI files differ and the user did not allow the copy (or allowed another plan): refused, nothing written", () -> {
            for (String consent : new String[] {"", "0000000000000000000000000000000000000000000000000000000000000000"}) {
                Scenario s = x50("x50noconsent" + consent.length());
                String id = checkOk(s);
                check(!s.d.prop(Engine.FW_PLAN).isEmpty(), "the app is told what is copied: " + s.d.prop(Engine.FW_PLAN));
                s.d.props.put(Engine.FW_CONSENT, consent);
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
                eq(s.snapshot(), before, "written");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write")), "touched: " + s.d.events);
            }
        });
        t("x50: fwcopy (read only, any system): the set, both slots, the dry run; nothing written", () -> {
            Scenario s = x50("x50fwdry");
            Map<String, String> before = s.snapshot();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            eq(RootMain.run(s.d, "fwcopy", null, new java.io.PrintStream(bo)), 0, "rc");
            String out = bo.toString();
            check(out.contains("SET\tvbmeta\tLEFT_OUT") && out.contains("FW\tboot\tsame") && out.contains("FW\toptee\tcopy")
                    && out.contains("WOULD: copy optee_a -> optee_b") && out.contains("dry run: dry run: "), out);
            eq(s.snapshot(), before, "written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write")), "touched: " + s.d.events);
        });
        t("x50: a stale plan (xgimiconfig_a changed after the check) writes nothing", () -> {
            Scenario s = x50("x50stale");
            String id = checkOk(s);
            s.put(s.d.byName("xgimiconfig_a"), s.random(1 << 20));
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.snapshot(), before, "written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal")), "HAL called");
        });
        t("x50: the boot HAL refuses the switch: stock active again, wipe request and slot-b table taken back, slot a untouched", () -> {
            Scenario s = x50("x50noact");
            String id = checkOk(s);
            byte[] misc0 = read(s, "misc"), sup0 = s.superBytes();
            Map<String, String> before = s.snapshot();
            s.d.failSetActive = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            byte[] misc = read(s, "misc");
            check(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048)), "wipe request taken back");
            Misc.Bcab b = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            eq(b.slots[0].toString(), "priority 15, tries 2, successful 1", "stock slot");
            eq(b.slots[1].tries, 0, "slot b unbootable (tries 0: AOSP keeps the priority)");
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            eq(Lp.readSlot(head, 1, false).sha256, Lp.readSlot(sup0, 1, false).sha256, "slot-b table restored");
            Map<String, String> after = s.snapshot();
            for (String k : before.keySet()) if (k.endsWith("_a")) eq(after.get(k), before.get(k), k + " untouched");
        });

        // ------------------------------------------------------------------------------- the write guard
        t("x50: guard: the stock slot is refused before and after the switch, vbmeta_a only after it (updates go there), the planned writes accepted", () -> {
            Scenario s = x50("x50guard");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            eq(failing(p), null, "plan");
            Engine.WriteGuard g = e.new WriteGuard(p);
            String bn = "/dev/block/by-name/";
            int vb = (int) s.d.size(s.d.byName("vbmeta_b"));
            eq(g.why(bn + "misc", 0, 2048), null, "BCB");
            eq(g.why(bn + "vbmeta_b", 0, vb), null, "vbmeta_b");
            for (String c : new String[] {"optee_b", "owl_b", "satf_b", "xgimiconfig_b", "vbmeta_system_b"}) eq(g.why(bn + c, 0, 4096), null, c);
            check(g.why(bn + "optee_b", 0, (int) s.d.size(s.d.byName("optee_b")) + 4096) != null, "a write past the planned copy");
            eq(g.why(bn + "super", p.lp.primaryOffset, p.lp.blob.length), null, "slot b primary metadata");
            eq(g.why(bn + "super", p.lp.backupOffset, p.lp.metadataMaxSize), null, "slot b backup metadata");
            String[] never = {"boot_a", "boot_b", "dtbo_a", "dtbo_b", "mboot_a", "mboot_b", "vendor_a", "vendor_b", "recovery", "uenv",
                    "xgimidatabase", "xgimisps", "xgimicri", "persist", "project_id", "tvcertificate", "tvconfig_a", "tvconfig_b", "tvservice_a",
                    "tvservice_b", "bootdata_a", "bootdata_b", "rom_emmc_boot_a", "rom_emmc_boot_b", "mmcblk0", "mmcblk0boot0", "mmcblk0boot1",
                    "userdata", "metadata", "frp", "cache", "vbmeta_system_a", "optee_a", "owl_a", "satf_a",
                    "xgimiconfig_a", "system_a", "system_b", "product_a", "product_b", "system_ext_a", "system_ext_b"};
            for (String n : never) check(g.why(bn + n, 0, 4096) != null, "before the switch: write to " + n + " accepted");
            check(g.why(bn + "vbmeta_a", 0, vb) != null, "before the switch: write to vbmeta_a accepted");
            check(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3, "the plan opens the stock vbmeta (flags 3)");
            g.switched = true;
            for (String n : never) check(g.why(bn + n, 0, 4096) != null, "after the switch: write to " + n + " accepted");
            eq(g.why(bn + "vbmeta_a", 0, vb), null, "vbmeta_a after the switch (the planned stock vbmeta with flags 3)");
            boolean threw = false;
            try { g.unbootable(0); } catch (Engine.Failure f) { threw = true; }
            check(threw, "marking the stock slot unbootable accepted");
        });
        t("x50: the Ultra Max plan equals the Ultra plan but the model, product and image (one firmware build)", () -> {
            Engine.Plan u = plan(at("x50pu", "G0111", "1.2.64")), m = plan(at("x50pm", "G0100", "1.2.64"));
            eq(failing(u), null, "Ultra plan");
            eq(failing(m), null, "Ultra Max plan");
            eq(m.copy + " " + m.same + " " + m.lp.shared + " " + m.lp.dropped + " " + (m.vbmetaStockNew == null),
                    u.copy + " " + u.same + " " + u.lp.shared + " " + u.lp.dropped + " " + (u.vbmetaStockNew == null), "same writes");
            check(!u.id.equals(m.id), "the plan id names the model");
        });

        // ---------------------------------------- TITAN Noir H0061, Pro H0062 and Max H0063: LIVE on 1.3.38 and 1.3.44 only
        for (String[] ti : TITANS) {
            final String mc = ti[0], id = ti[1], name = ti[2], img = ti[3], prod = ti[4];
            final Profile tp = Profile.of(mc);
            t("x50: " + name + " " + mc + ": own rows, LIVE on 1.3.38 (2026-11-29) and 1.3.44 only, DRY on 1.2.99 and 1.2.54, every other version refused", () -> {
                eq(Revisions.models(id).toString(), "[" + mc + "]", name + " codes");
                eq(Revisions.live(id).toString(), "[" + mc + " 1.3.38, " + mc + " 1.3.44]", "LIVE rows (1.3.38 2026-11-29, 1.3.44 research/gsi/H0063_FW_1.3.44.md)");
                eq(Revisions.liveVersions(mc).toString(), "[1.3.38, 1.3.44]", "versions that install on the " + mc);
                for (String v : new String[] {"1.2.99", "1.2.54"}) eq(Revisions.lookup(id, mc, v).verdict, RevisionVerdict.DRY, mc + " " + v);
                eq(Revisions.lookup(id, mc, "1.3.38").verdict, RevisionVerdict.LIVE, mc + " 1.3.38");
                eq(Revisions.lookup(id, mc, "1.3.44").verdict, RevisionVerdict.LIVE, mc + " 1.3.44");
                for (String v : new String[] {"1.2.64", "1.2.92", "1.2.100", "1.3.37", "1.3.39", "1.3.43", "1.3.45", "6.15.58", ""})
                    eq(Revisions.lookup(id, mc, v).verdict, RevisionVerdict.REFUSE, mc + " version '" + v + "'");
                for (Revisions.Row r : Revisions.TABLE) {
                    check(!r.model.equals(mc) || r.profile.equals(id), mc + " only in its own rows: " + r);
                    if (!r.profile.equals(id)) continue;
                    check(r.verdict != RevisionVerdict.LIVE || r.version.equals("1.3.38") || r.version.equals("1.3.44"), "a LIVE TITAN row " + r);
                    check(r.label.equals(name) && r.note.contains("H0062_TITAN_NOIR.md"), "row text " + r);
                    check(!r.version.equals("1.3.38") || r.note.contains("H0063_FW_1.3.38.md"), "the 1.3.38 row names its OTA evidence " + r);
                    check(!r.version.equals("1.3.44") || r.note.contains("H0063_FW_1.3.44.md"), "the 1.3.44 row names its OTA evidence " + r);
                    if (r.verdict != RevisionVerdict.REFUSE) {
                        eq(r.product, prod, "stock product (xgimiconfig/" + mc + "/system.ini ProductName) " + r);
                        eq(r.blobsSet, Revisions.X50_BLOBS_SET, "blobs set " + r);
                    }
                }
                check(tp != null && tp.model.equals(mc) && Profile.refusal(mc) == null, mc + " -> its own profile");
                for (String other : new String[] {"H0060", "H0064", "H0006", "h0061", "h0062", "h0063"}) check(Profile.of(other) == null, other + " is not supported");
                Profile x = Profile.X50;
                eq(tp.id + " " + tp.model + " " + tp.name + " " + tp.familyImage, id + " " + mc + " " + name + " " + img, "identity");
                eq(tp.share + " " + tp.drop + " " + FwModel.of(tp.model).family + " " + tp.blobsSize + " " + tp.hal + " " + tp.dataFs + " " + tp.allowList
                                + " " + tp.arm64 + " " + tp.eyeSwitch,
                        x.share + " " + x.drop + " " + FwModel.of(x.model).family + " " + x.blobsSize + " " + x.hal + " " + x.dataFs + " " + x.allowList
                                + " " + x.arm64 + " " + x.eyeSwitch, "the X50 data (one firmware line)");
                check(!Profile.LIVE_MODELS.contains(mc), "not in the legacy list");
                check(Profile.ALL.contains(tp), "known to the installer");
            });
            for (String v : new String[] {"1.2.99", "1.2.54"}) {
                t("x50: " + name + " " + mc + " on stock " + v + ": check and dry run with the " + img + " image; a real install is refused with nothing written", () -> {
                    Scenario s = at(img + "v" + v.replace(".", ""), mc, v);
                    Engine.Plan p = plan(s);
                    eq(failing(p), null, "plan");
                    checkOk(s);
                    eq(s.d.prop("sys.lumen.dsu.model"), mc, "model");
                    eq(s.d.prop("sys.lumen.dsu.live"), "0", "not live");
                    eq(s.d.prop("sys.lumen.dsu.gate"), "dry", "gate");
                    check(p.checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Engine.OK && c.text.contains(mc)), "config line");
                    check(p.checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Engine.OK), "product line");
                    Map<String, String> before = s.snapshot();
                    byte[] sup = s.superBytes();
                    eq(RootMain.run(s.d, "install", p.id, QUIET), 1, "real install rc");
                    eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
                    eq(s.snapshot(), before, "written");
                    check(Arrays.equals(sup, s.superBytes()), "super written");
                    check(s.d.events.stream().noneMatch(e -> e.startsWith("hal") || e.startsWith("write-open")), "HAL or write: " + s.d.events);
                    eq(RootMain.run(s.d, "dry", p.id, QUIET), 0, "dry rc");
                    eq(s.snapshot(), before, "written by the dry run");
                });
            }
            t("x50: " + name + " " + mc + ": the other family images and a Z9X image are refused on it, its image on the other models", () -> {
                Scenario s = at(img + "img", mc, "1.2.99");
                for (String other : new String[] {"g0111", "g0100", "g0155", "h0061", "h0062", "h0063", "goat_elegant", ""}) {
                    if (other.equals(img)) continue;
                    s.d.props.put("ro.lumen.device", other);
                    refused(s, "image", other.isEmpty() ? null : name.substring("XGIMI ".length()));
                }
                s.d.props.put("ro.lumen.image_family", "z9x");
                s.d.props.put("ro.lumen.version", "1.0.11");
                refused(s, "image", null);
                for (String m : new String[] {"G0111", "G0100", "H0061", "H0062", "H0063"}) {
                    if (m.equals(mc)) continue;
                    Scenario o = at(img + "on" + m, m, m.startsWith("H") ? "1.2.99" : "1.2.64");
                    o.d.props.put("ro.lumen.device", img);
                    refused(o, "image", null);
                }
                Scenario z = at(img + "onz9x", mc, "1.2.99");
                for (Profile other : Profile.ALL) {
                    if (other != tp) check(other.imageMismatch(z.d) != null, "the " + img + " image is refused by the " + other.id + " profile");
                }
                check(tp.imageMismatch(z.d) == null, "the " + img + " image accepted by its own profile");
            });
            t("x50: " + name + " " + mc + ": a cross-flashed unit or a vendor without the " + mc + " folder is refused", () -> {
                Scenario s = at(img + "prod", mc, "1.2.99");
                s.d.props.put("ro.vendor.xgimi.product.name", "Product_dianapro");
                refused(s, "product", "expected " + prod);
                Scenario c = at(img + "cfg", mc, "1.2.54");
                Files.delete(c.d.f(Profile.XGIMICONFIG + "/" + mc + "/system.ini").toPath());
                refused(c, "config", mc);
            });
        }

        // ------------------------------------------- TITAN Noir H0061, Pro H0062 and Max H0063 on stock 1.3.38: open (2026-11-29)
        for (String[] ti : TITANS) {
            final String mc = ti[0], name = ti[2], img = ti[3], low = mc.toLowerCase();
            t("x50: " + name + " " + mc + " on stock 1.3.38: check green and live with the " + img + " image, the dry run writes only slot b, misc, super and, after the switch, vbmeta_a", () -> {
                Scenario s = at(low + "1338dry", mc, "1.3.38");
                Engine.Plan p = plan(s);
                eq(failing(p), null, "plan");
                String id = checkOk(s);
                eq(p.id, id, "plan id");
                eq(s.d.prop("sys.lumen.dsu.model"), mc, "model");
                eq(s.d.prop("sys.lumen.dsu.live"), "1", "live");
                eq(s.d.prop("sys.lumen.dsu.gate"), "live", "gate");
                check(p.checks.stream().anyMatch(c -> c.id.equals("config") && c.level == Engine.OK && c.text.contains(mc)), "config line");
                check(p.checks.stream().anyMatch(c -> c.id.equals("product") && c.level == Engine.OK), "product line");
                check(p.vbmetaStockNew != null && Avb.flags(p.vbmetaStockNew) == 3, "the images carry the updater: vbmeta_a with flags 3 in the plan");
                Map<String, String> before = s.snapshot();
                eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
                eq(s.snapshot(), before, "written by the dry run");
                check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in dry run: " + s.d.events);
                TreeSet<String> targets = new TreeSet<>();
                int iAct = -1, iVa = -1;
                for (int i = 0; i < s.d.log.size(); i++) {
                    String l = s.d.log.get(i);
                    if (!l.startsWith("WOULD: ")) continue;
                    check(!l.startsWith("WOULD: copy ") || l.matches("WOULD: copy (\\w+)_a -> \\1_b .*"), "a copy not from slot a into slot b: " + l);
                    check(!l.contains("of vbmeta_system_a") && !l.contains("-> vbmeta_system_a"), "a WOULD line writing the stock vbmeta_system: " + l);
                    if (l.startsWith("WOULD: boot HAL setActiveBootSlot(")) iAct = i;
                    if (l.endsWith(" of /dev/block/by-name/vbmeta_a)")) iVa = i;
                    int k = l.indexOf(" of /dev/block/by-name/");
                    if (k > 0) targets.add(l.substring(k + 23, l.length() - 1));
                    if (l.startsWith("WOULD: copy ")) targets.add(l.substring(l.indexOf(" -> ") + 4, l.indexOf(" (")));
                    if (l.startsWith("WOULD: dm-linear ")) targets.add("super");
                    if (l.startsWith("WOULD: zero the first 4 KiB of ")) targets.add(l.substring(31));
                    if (l.startsWith("WOULD: boot HAL ")) check(l.contains("(1)") && !l.contains("(0)"), "a boot HAL call on the stock slot: " + l);
                }
                eq(targets.toString(), "[misc, optee_b, owl_b, satf_b, super, vbmeta_a, vbmeta_b, vbmeta_system_b, xgimiconfig_b]", "partitions the dry run would write");
                check(iAct >= 0 && iVa > iAct, "vbmeta_a only after the switch line: " + iAct + " / " + iVa);
            });
            t("x50: real install on the fake " + name + " " + mc + " 1.3.38 (2026-11-29): only the planned writes, the stock slot byte for byte but vbmeta_a (flags 3 after the switch)", () ->
                    install(at(low + "real1338", mc, "1.3.38"), false));
            t("x50: real install on the fake " + mc + " 1.3.38 with Google services yes: the checked add-on in lumen_gapps_addon_b", () -> {
                Scenario s = at(low + "google1338", mc, "1.3.38");
                Z9xTests.googleKit(s);
                Engine.Plan p = install(s, true);
                check(p.google.on && p.gappsFile != null, "google on");
            });
            t("x50: " + mc + " on stock 1.3.38 with the eye protection off: refused, nothing written", () -> {
                Scenario s = at(low + "eye1338", mc, "1.3.38");
                s.d.props.put(Engine.EYE_PROP, "0");
                refused(s, "eye", "off");
            });
        }
        t("x50: the TITAN v1.3.38 FULL OTA (design-notes/H0063_FW_1.3.38.md): its eleven blobs sources pass the image's allow-list on v1.3.38, the eye pair only there", () -> {
            File gsi = new File(System.getProperty("gsi"));
            byte[] img = Files.readAllBytes(new File(gsi, "devices/g0111/image/x50_blobs_allow.txt").toPath());
            check(Arrays.equals(img, Files.readAllBytes(new File(gsi, "installer/lib/x50/blobs_allow.txt").toPath())), "the installer copy = the image copy");
            Blobs.Allow a = Blobs.parse(new String(img, StandardCharsets.UTF_8));
            eq(a.set, Revisions.X50_BLOBS_SET, "set of the row");
            for (String[] ti : TITANS) eq(Revisions.lookup(ti[1], ti[0], "1.3.38").blobsSet, a.set, "the LIVE " + ti[0] + " row asks for this set");
            // sha256 of each stock source in XGIMI_HORSEPOPULAR_XR03EOS_FULL_V1.3.38.zip (the official FULL package)
            String[][] ota = {
                    {"/system_ext/lib/libc2plugin_store.so", "4d848dec4b480ed37690095d67702466bb1d17e924c6af42fa7e2c50e784b0ea"},
                    {"/system_ext/lib64/libc2plugin_store.so", "4f6d375fb4d7c0aae92ccd901ca01e9a0a8c368c145c1c45a666a8a1c0f66d5c"},
                    {"/system_ext/lib/vendor.mediatek.hardware.c2.info@1.0.so", "e8eb86b04fa79f33739df5a417381be8125938b7692ba29270b20c1790fbeaaa"},
                    {"/system_ext/lib64/vendor.mediatek.hardware.c2.info@1.0.so", "f1e325c8955b1af57dafadc77bdd09efc9f8b3cd0119b1846d606abc34385c65"},
                    {"/system/lib/libcodec2_soft_common.so", "66e9a1676bcaa8a7dddb724eab3e5d9f4b474ea857bf09eca1ea2e2372953b83"},
                    {"/system/lib64/libcodec2_soft_common.so", "21dffeba0d3fae032d53b607d838141d58aea2e826a0a44e803d9ae73e260645"},
                    {"/apex/com.android.vndk.v34/lib/libstagefright_foundation.so", "d6cd92ce457c6594866bca064cce52ae69d16f89e1e7379f2d1f7db229601727"},
                    {"/apex/com.android.vndk.v34/lib64/libstagefright_foundation.so", "8e36f8eafb74db1f6b4db15bec3adad99a9811f14e9ce3bcd9f0e357c8d5a65c"},
                    {"/vendor/etc/audio_policy_configuration.xml", "19b9d27d55ddef1408094b2ea7d09d0b73462aac992ed42ce89512797f312cbe"},
                    {"/system/bin/nativeui", "3fc2bf2dfd0658fd236256af1330e08dbdf111497b6e5b5ac95b465d2f7ad7ea"},
                    {"/system/lib64/xgimi.hardware.gmpf-V1-ndk.so", "e033e75aefa2bec21cc6e7a6c93ea45715f6b74450ccd934044c02b020b581f0"}};
            eq(a.lines.size(), ota.length, "one OTA source per allow-list line");
            for (String[] o : ota) {
                Blobs.Line l = null;
                for (Blobs.Line x : a.lines) if (x.src.equals(o[0])) l = x;
                check(l != null, "no allow-list line for " + o[0]);
                boolean from = false;
                for (String[] f : l.froms) if (f[0].equals(o[1])) from = true;
                check(Blobs.accepts(l, o[1], "v1.3.38") || from, o[0] + ": the TITAN v1.3.38 copy is refused");
                if (l.eye) check(!Blobs.accepts(l, o[1], "v1.2.64") && Blobs.altOf(l, o[1], "v1.3.38"), o[0] + ": eye file taken only as the v1.3.38 alt= copy");
            }
            // the OTA's layout facts the profile carries: group_oem = system vendor product system_ext, the AOSP AIDL boot
            // HAL (android.hardware.boot-service.default), f2fs /data, xgimiconfig/H0063 ProductName Product_dianahymax
            Profile tp = Profile.of("H0063");
            eq(tp.share + " " + tp.hal + " " + tp.dataFs + " " + tp.blobsSize, "[vendor, product, system_ext] aidl f2fs " + (16 << 20), "the H0063 profile");
            // ProductName of xgimiconfig/<code>/system.ini in the OTA (section 6: the three folders = the X50 V1.3.38 ones)
            for (String[] ti : TITANS) {
                eq(Revisions.lookup(ti[1], ti[0], "1.3.38").product, ti[4], "stock product of the OTA's xgimiconfig/" + ti[0] + "/system.ini");
                eq(Profile.of(ti[0]).share + " " + Profile.of(ti[0]).hal + " " + Profile.of(ti[0]).dataFs, tp.share + " " + tp.hal + " " + tp.dataFs, ti[0] + " profile");
                eq(FwModel.of(ti[0]).family, FwModel.of("G0111").family, ti[0] + ": the X50 boot chain copy rules");
            }
        });
    }
}
