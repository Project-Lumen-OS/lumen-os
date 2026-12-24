// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
 * The Z9X (G0082) live profile (decision 2026-11-11): the real engine on the fake Z9X of {@link Scenario}
 * (model "z9x": stock 6.15.58, slot a, AIDL boot HAL, VNDK v34 .apex, Codec2 store in the stock system_ext, no
 * armfw, vbmeta_b still the Google vbmeta with flags 3), check, dry run, real install with Google services no and
 * yes, every refusal with nothing written, and the write guard. Every case name starts with "z9x" (the mutants of
 * tools/devices/test/dsu_z9x_mutate.py run -Donly=z9x).
 */
final class Z9xTests {
    private Z9xTests() {}

    static Scenario z9x(String n) throws Exception { return new Scenario(dir(n), false, "z9x"); }

    static Scenario z9xAt(String n, String version) throws Exception {
        Scenario s = z9x(n);
        if (version.isEmpty()) s.d.props.remove("ro.vendor.build.version.incremental");
        else s.d.props.put("ro.vendor.build.version.incremental", "v" + version);
        return s;
    }

    interface Hook { void run() throws Exception; }

    /** the engine of the running installAt, for a hook that changes what the install was started with */
    static Engine running;

    /**
     * a real install of plan id (with the consent the root wrapper hands over, Engine.FW_CONSENT) whose hook runs when
     * the engine enters step; returns the failure, null when it passed
     */
    static Engine.Failure installAt(Scenario s, String id, String step, Hook hook) throws Exception {
        Exception[] err = {null};
        Engine e = new Engine(s.d, new Engine.Listener() {
            @Override public void step(String st, int n, int total) {
                if (!st.equals(step)) return;
                try { hook.run(); } catch (Exception x) { err[0] = x; }
            }

            @Override public void progress(long done, long total) {}

            @Override public void line(String x) {}
        });
        Engine.Failure f = null;
        running = e;
        try {
            e.install(id, s.d.prop(Engine.FW_CONSENT), true);
        } catch (Engine.Failure x) {
            f = x;
        }
        if (err[0] != null) throw err[0];
        return f;
    }

    /** what the install may change on the Z9X: the copies (differ in the fake), vbmeta of both slots, misc */
    static final List<String> WRITTEN = Arrays.asList("optee_b", "owl_b", "satf_b", "xgimiconfig_b", "vbmeta_system_b", "vbmeta_b", "vbmeta_a", "misc");

    /** Google services yes: the image's allow-list with a zip= block, the boot script, the zip downloaded by the app */
    static void googleKit(Scenario s) throws Exception {
        byte[] z = GoogleTests.zip(GoogleTests.FILES, null);
        String al = GoogleTests.allow(z, GoogleTests.FILES, "https://github.com/MindTheGapps/14.0.0-arm64-ATV/releases/download/x/MindTheGapps-test-arm64-ATV.zip");
        s.put(Google.ALLOW, al.getBytes(StandardCharsets.US_ASCII));
        s.put(Google.BOOT_SCRIPT, "#!/system/bin/sh\n".getBytes(StandardCharsets.US_ASCII));
        s.put(Google.zipPath(Google.parseAllow(al).get(0)), z);
        s.d.props.put(Google.PROP, "on");
    }

    /** a real install on s; returns the plan; asserts what changed and what did not */
    static Engine.Plan install(Scenario s, boolean google) throws Exception {
        String id = checkOk(s);
        eq(s.d.prop("sys.lumen.dsu.live"), "1", "published live");
        eq(s.d.prop("sys.lumen.dsu.gate"), "live", "published gate");
        Engine.Plan p = plan(s);
        eq(p.id, id, "plan id stable");
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes();
        byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
        byte[] va0 = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath());
        eq(RootMain.run(s.d, "install", id, QUIET), 0, "rc " + s.d.log);
        eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
        Map<String, String> after = s.snapshot();
        for (String k : before.keySet()) {
            boolean changed = !before.get(k).equals(after.get(k));
            check(changed == WRITTEN.contains(k), k + (changed ? " changed" : " did not change"));
        }
        for (String n : new String[] {"optee", "owl", "satf", "xgimiconfig", "vbmeta_system"}) eq(after.get(n + "_b"), before.get(n + "_a"), n + "_b = " + n + "_a");
        for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"})
            for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched (the same in both slots)");
        eq(after.get("vbmeta_system_a"), before.get("vbmeta_system_a"), "vbmeta_system_a untouched");
        byte[] vb = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_b")).toPath());
        byte[] va = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath());
        check(Arrays.equals(vb, Avb.withFlags(va0, 3)), "vbmeta_b = the stock vbmeta_a with flags 3 (not the old Google vbmeta)");
        check(Arrays.equals(va, Avb.withFlags(va0, 3)), "vbmeta_a = the stock vbmeta with flags 3 (both open, as HB beta6)");
        int iAct = -1, iVa = -1;
        for (int i = 0; i < s.d.log.size(); i++) {
            if (s.d.log.get(i).startsWith("slot b active")) iAct = i;
            if (s.d.log.get(i).startsWith("written: vbmeta_a")) iVa = i;
        }
        check(iAct >= 0 && iVa > iAct, "vbmeta_a only after the verified switch: " + iAct + " / " + iVa);
        byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
        check(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "no wipe request");
        eq(Misc.decode(Arrays.copyOfRange(misc, 2048, 2080)).describe(), "a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0", "A/B block");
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
        eq(nb.sha256, p.lp.newTableSha256, "slot b table");
        List<String> names = new ArrayList<>();
        for (Lp.Partition q : nb.parts) names.add(q.name);
        check(names.contains("system_b") && names.contains("vendor_b") && names.contains("lumen_blobs_b"), "slot b names " + names);
        check(!names.contains("product_b") && !names.contains("system_ext_b"), "XGIMI product / system_ext left out: " + names);
        for (String q : names) check(q.endsWith("_b"), "slot b table names " + q);
        eq(names.contains("lumen_gapps_addon_b"), google, "lumen_gapps_addon_b in the table");
        eq(nb.find("vendor_b").extents.get(0).targetData, Lp.readSlot(s.head, 0, false).find("vendor_a").extents.get(0).targetData, "vendor shared");
        byte[] img = Files.readAllBytes(s.system.toPath());
        eq(Bin.hex(Bin.sha256(viaTable(sup, nb.find("system_b"), img.length))), Bin.hex(Bin.sha256(img)), "system_b = the running image");
        byte[] blobs = viaTable(sup, nb.find("lumen_blobs_b"), 4 << 20);
        check(Arrays.equals(blobs, p.blobsImage), "lumen_blobs_b content");
        Map<String, byte[]> tar = Blobs.untar(blobs);
        check(Arrays.equals(tar.get("system_ext/lib/libc2plugin_store.so"), s.files.get("system_ext/lib/libc2plugin_store.so")), "the stock c2 store, not the GSI copy");
        String man = new String(tar.get("MANIFEST"), StandardCharsets.US_ASCII);
        check(man.startsWith("set=" + Revisions.Z9X_BLOBS_SET + "\n") && man.contains("stock_slot=_a\n") && man.contains("stock_system=") && man.contains("stock_table=12288:"), "MANIFEST " + man);
        if (google) {
            byte[] g = viaTable(sup, nb.find("lumen_gapps_addon_b"), (int) p.gappsLayout.bytes());
            eq(Bin.hex(Bin.sha256(g)), p.gappsSha, "lumen_gapps_addon_b = the checked add-on");
        }
        check(s.d.gsiCalls.contains("wipe"), "DSU wiped " + s.d.gsiCalls);
        List<String> ev = s.d.events;
        int unb = ev.indexOf("hal setUnbootable 1"), act = ev.indexOf("hal setActive 1"), first = -1, miscW = -1;
        for (int i = 0; i < ev.size(); i++) {
            if (first < 0 && ev.get(i).startsWith("write-open")) first = i;
            if (ev.get(i).equals("write-open /dev/block/by-name/misc")) miscW = i;
            check(!ev.get(i).equals("hal setUnbootable 0") && !ev.get(i).equals("hal setActive 0"), "a HAL call on the stock slot: " + ev.get(i));
            check(!ev.get(i).startsWith("write-open /dev/block/by-name/") || ev.get(i).endsWith("_b") || ev.get(i).endsWith("/misc")
                    || ev.get(i).endsWith("/super") || ev.get(i).endsWith("/vbmeta_a"), "write-open outside the plan: " + ev.get(i));
        }
        check(unb >= 0 && unb < first && miscW < act, "order: unbootable first, wipe request before the switch: " + ev);
        eq(RootMain.run(s.d, "reboot", null, QUIET), 0, "reboot");
        check(ev.contains("reboot reboot,recovery"), "restart into the recovery wipe");
        return p;
    }

    static void all() throws Exception {
        t("z9x: the table: LIVE on 6.15.58 and 6.15.62, DRY on 6.15.19, every other version refused", () -> {
            eq(Revisions.live("z9x").toString(), "[G0082 6.15.58, G0082 6.15.62]", "LIVE rows (decision 2026-11-11)");
            eq(Revisions.lookup("z9x", "G0082", "6.15.19").verdict, RevisionVerdict.DRY, "6.15.19 plan only");
            for (String v : new String[] {"6.15.70", "6.16.24", ""}) eq(Revisions.lookup("z9x", "G0082", v).verdict, RevisionVerdict.REFUSE, "version '" + v + "'");
            eq(Revisions.models("z9x").toString(), "[G0082]", "Z9X model codes");
            check(Profile.of("G0082") == Profile.Z9X, "G0082 -> Z9X profile");
            for (Revisions.Row r : Revisions.TABLE) {
                if (!r.profile.equals("z9x")) continue;
                check(r.label.equals("XGIMI Z9X") && !r.note.isBlank() && !r.note.contains(".md"), "row text " + r);
                if (r.verdict != RevisionVerdict.REFUSE) {
                    eq(r.product, "Product_dapeng", "stock product (getprop of the dumps) " + r);
                    eq(r.blobsSet, Revisions.Z9X_BLOBS_SET, "blobs set " + r);
                }
            }
        });
        t("z9x: profile data: vendor shared, product/system_ext dropped, the XGIMI set of the module copied where it differs", () -> {
            Profile z = Profile.Z9X;
            eq(z.share.toString(), "[vendor]", "shared");
            eq(z.drop.toString(), "[product, system_ext, lumen_gapps_addon]", "dropped");
            eq(FwSet.of(FwModel.of(z.model), null).copy().toString(), "[boot, bootdata, dtbo, mboot, optee, owl, satf, tvconfig, tvservice, vbmeta_system, xgimiconfig, rom_emmc_boot]", "the XGIMI set, copied when different, the first stage last");
            eq(z.blobsSize, 4 << 20, "blobs");
            eq(z.hal, "aidl", "boot HAL");
            eq(z.dataFs, "f2fs", "data");
            check(z.arm64 && !z.eyeSwitch, "arm64, no eye switch");
        });
        t("z9x: NEVER_WRITE names vendor / recovery / the eMMC boot areas / uenv / calibration / project_id; the XGIMI set is no part of it", () -> {
            for (String n : new String[] {"vendor", "recovery", "mmcblk0", "mmcblk0boot0", "mmcblk0boot1", "uenv", "xgimidatabase", "xgimisps",
                    "xgimicri", "persist", "project_id", "tvcertificate", "frp", "userdata", "metadata", "system", "product"})
                check(Profile.NEVER_WRITE.contains(n), "NEVER_WRITE lacks " + n);
            // the first boot stage is written only as the planned copy of a model whose stock post-install step writes it
            check(!Profile.NEVER_WRITE.contains("rom_emmc_boot") && !FwSet.NEVER.contains("rom_emmc_boot"), "rom_emmc_boot still never");
            eq(FwSet.postNames(FwModel.Z9X).toString(), "[rom_emmc_boot]", "the Z9X stock writes its first stage (postinst_mtk 303152c9)");
            for (Profile p : Profile.ALL)
                for (String c : FwSet.of(FwModel.of(p.model), null).copy()) check(!Profile.NEVER_WRITE.contains(c), p.id + " copies the never-written " + c);
            for (String n : FwSet.NEVER) check(!FwSet.of(FwModel.Z9X, null).copy().contains(n), "the set copies " + n);
        });
        t("z9x: check on the fake Z9X 6.15.58: ready, live, plan id; writes nothing", () -> {
            Scenario s = z9x("z9xcheck");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            String id = checkOk(s);
            eq(id.length(), 64, "plan id");
            eq(s.d.prop("sys.lumen.dsu.model"), "G0082", "model");
            eq(s.d.prop("sys.lumen.dsu.stock"), "6.15.58", "stock");
            eq(s.d.prop("sys.lumen.dsu.live"), "1", "live");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in check " + s.d.events);
            Engine.Plan p = plan(s);
            eq(p.copy.toString(), "[optee, owl, satf, vbmeta_system, xgimiconfig]", "copies");
            eq(p.same.toString(), "[boot, bootdata, dtbo, mboot, tvconfig, tvservice, rom_emmc_boot]", "equal (the first stage: both areas hold the vendor's file)");
            eq(p.vbmetaFlagsTarget, 3L, "vbmeta_b of the earlier computer install read");
        });
        t("z9x: dry run: nothing written, the guard accepts every planned write, ends dry_done", () -> {
            Scenario s = z9x("z9xdry");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "rc " + s.d.log);
            eq(s.d.prop("sys.lumen.dsu.state"), "dry_done", "state");
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("hal") || e.contains(" rw")), "write in dry " + s.d.events);
            check(s.d.log.stream().anyMatch(l -> l.startsWith("WOULD: write vbmeta_a")), "the dry run shows the stock vbmeta step " + s.d.log);
        });
        t("z9x: real install on the fake Z9X 6.15.58, Google services no: only the planned writes, read back", () -> install(z9x("z9xreal"), false));
        t("z9x: real install on the fake Z9X 6.15.58, Google services yes: the checked add-on in lumen_gapps_addon_b", () -> {
            Scenario s = z9x("z9xgoogle");
            googleKit(s);
            Engine.Plan p = install(s, true);
            check(p.google.on && p.gappsFile != null, "google on");
            eq(s.d.prop(Google.PLAN_PROP), "on", "published choice");
        });
        t("z9x: Google services yes without the download: refused, nothing written", () -> {
            Scenario s = z9x("z9xgnodl");
            googleKit(s);
            Files.delete(s.d.f(Google.zipPath(Google.parseAllow(new String(s.d.readFile(Google.ALLOW), StandardCharsets.US_ASCII)).get(0))).toPath());
            refused(s, "google", null);
        });
        t("z9x: real install when the stock table has no _b entries at all", () -> install(new Scenario(dir("z9xnob"), false, "z9xnob"), false));
        t("z9x: real install on stock 6.15.62 (LIVE row)", () -> install(z9xAt("z9x62", "6.15.62"), false));
        t("z9x: stock 6.15.19: check and dry run; a real install is refused with nothing written", () -> {
            Scenario s = z9xAt("z9x19", "6.15.19");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan");
            eq(s.d.prop("sys.lumen.dsu.live"), "", "not published before check");
            checkOk(s);
            eq(s.d.prop("sys.lumen.dsu.live"), "0", "not live");
            eq(s.d.prop("sys.lumen.dsu.gate"), "dry", "gate");
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            eq(RootMain.run(s.d, "install", p.id, QUIET), 1, "real install rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            eq(s.snapshot(), before, "written");
            check(Arrays.equals(sup, s.superBytes()), "super written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal")), "HAL called");
            eq(RootMain.run(s.d, "dry", p.id, QUIET), 0, "dry rc");
        });
        for (String v : new String[] {"6.15.70", "6.14.99", ""})
            t("z9x: stock " + (v.isEmpty() ? "of unknown version" : v) + " refused at the check", () -> refused(z9xAt("z9xv", v), "revision", null));
        t("z9x: a cross-flashed unit (another stock product) refused", () -> {
            Scenario s = z9x("z9xprod");
            s.d.props.put("ro.vendor.xgimi.product.name", "Product_dapengse");
            refused(s, "product", "cross-flashed");
        });
        t("z9x: no G0082 config folder in the stock vendor: refused", () -> {
            Scenario s = z9x("z9xcfg");
            Files.delete(s.d.f(Profile.XGIMICONFIG + "/G0082/system.ini").toPath());   // the folder of another model only
            refused(s, "config", "G0082");
        });
        for (String n : new String[] {"boot", "dtbo", "mboot", "tvconfig", "tvservice", "bootdata"})
            t("z9x: " + n + "_b differs from " + n + "_a (no stock build in it): copied from the running slot, a note says why", () -> {
                Scenario s = z9x("z9xs" + n);
                byte[] x = Files.readAllBytes(s.d.f(s.d.byName(n + "_b")).toPath());
                x[100] ^= 1;
                x[x.length - 1] ^= 1;
                s.put(s.d.byName(n + "_b"), x);
                Engine.Plan p = plan(s);
                check(p.ok() && p.copy.contains(n) && p.otherStock == null, "plan " + p.copy + " " + failing(p));
                boolean note = false;
                for (Engine.Check c : p.checks) note |= c.id.equals("slots") && c.text.contains("copied from the running slot");
                check(note, "slots note " + p.checks);
            });
        t("z9x: the XGIMI files are copied only with the user's consent to exactly this plan", () -> {
            Scenario s = z9x("z9xconsent");
            byte[] x = Files.readAllBytes(s.d.f(s.d.byName("boot_b")).toPath());
            x[100] ^= 1;
            s.put(s.d.byName("boot_b"), x);
            eq(RootMain.run(s.d, "check", null, QUIET), 0, "check");
            String id = s.d.prop("sys.lumen.dsu.plan");
            eq(s.d.prop(Engine.FW_PLAN), Integer.toString(plan(s).copy.size()), "the number of files for the app's dialog " + plan(s).copy);
            check(plan(s).copy.contains("boot") && FwConsent.ask(s.d.prop(Engine.FW_PLAN)), "the app asks about the copy " + plan(s).copy);
            Map<String, String> before = s.snapshot();
            for (String bad : new String[] {"", "1111111111111111111111111111111111111111111111111111111111111111", id.substring(1) + "0"}) {
                s.d.props.put(Engine.FW_CONSENT, bad);
                check(RootMain.run(s.d, "install", id, QUIET) != 0, "install with the consent '" + bad + "'");
                eq(s.d.prop("sys.lumen.dsu.fail"), "check", "stopped at the check step");
                eq(s.snapshot(), before, "nothing written, the boot record included");
            }
            s.d.props.put(Engine.FW_CONSENT, id);
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install with the consent " + s.d.log);
            Map<String, String> after = s.snapshot();
            eq(after.get("boot_b"), before.get("boot_a"), "boot_b copied from the running slot");
            eq(after.get("boot_a"), before.get("boot_a"), "boot_a untouched");
        });
        t("z9x: the consent lost inside the engine after the check: the copy step itself stops, nothing of the set, vbmeta_b, super or the boot request written", () -> {
            Scenario s = z9x("z9xconsentlate");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup0 = s.superBytes(), misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            Engine.Failure f = installAt(s, id, "slots", () -> running.fwConsentId = "");
            check(f != null && f.step.equals("slots") && f.stockSafe && f.getMessage().startsWith("the XGIMI files: "),
                    "failure " + (f == null ? "none" : f.step + ": " + f.getMessage()));
            check(f.getMessage().contains("not allowed"), "the reason: " + f.getMessage());
            Map<String, String> after = s.snapshot();
            for (String k : before.keySet()) if (!k.equals("misc")) eq(after.get(k), before.get(k), k + " untouched");
            check(Arrays.equals(sup0, s.superBytes()), "super untouched");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048)), "no boot request");
            Misc.Bcab b = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            check(b.slots[0].successful == 1 && b.slots[0].tries > 0 && b.slots[1].tries == 0 && b.slots[1].successful == 0, "stock active, b unbootable: " + b.describe());
            check(s.d.events.stream().noneMatch(ev -> ev.startsWith("write-open")), "opened for write: " + s.d.events);
        });
        t("z9x: the XGIMI set is read again right before the switch: a copy changed after its read-back keeps the stock slot", () -> {
            Scenario s = z9x("z9xfwlate");
            String id = checkOk(s);
            Engine.Failure f = installAt(s, id, "activate", () -> {
                byte[] x = Files.readAllBytes(s.d.f(s.d.byName("optee_b")).toPath());
                x[x.length - 1] ^= 1;
                s.put(s.d.byName("optee_b"), x);
            });
            check(f != null && f.step.equals("slots") && f.stockSafe && f.getMessage().startsWith("the XGIMI files before the switch: ")
                    && f.getMessage().contains("optee"), "failure " + (f == null ? "none" : f.step + ": " + f.getMessage()));
            check(s.d.events.stream().noneMatch(ev -> ev.startsWith("hal setActive")), "the switch was asked for: " + s.d.events);
            Misc.Bcab b = Misc.decode(Arrays.copyOfRange(Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath()), 2048, 2080));
            check(b.slots[0].successful == 1 && b.slots[0].tries > 0 && b.slots[1].tries == 0, "stock active, b unbootable: " + b.describe());
        });
        t("z9x: the copy believes the boot record, not the HAL's yes: slot b bootable again before the copy and a HAL that only answers yes, nothing written", () -> {
            Scenario s = z9x("z9xfwhal");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            Engine.Failure f = installAt(s, id, "slots", () -> {
                s.d.edit(st -> { st.slots[1].tries = 3; st.raw = Misc.encode(st); return st; });
                s.d.lieUnbootable = true;
            });
            check(f != null && f.step.equals("slots") && f.getMessage().startsWith("the XGIMI files: ") && f.getMessage().contains("unbootable"),
                    "failure " + (f == null ? "none" : f.step + ": " + f.getMessage()));
            Map<String, String> after = s.snapshot();
            for (String n : new String[] {"optee", "owl", "satf", "xgimiconfig", "vbmeta_system", "vbmeta"})
                for (String sl : new String[] {"_a", "_b"}) eq(after.get(n + sl), before.get(n + sl), n + sl + " untouched");
            check(s.d.events.stream().noneMatch(ev -> ev.startsWith("write-open")), "opened for write: " + s.d.events);
        });
        t("z9x: the plan id names the XGIMI copy plan, so the consent never carries over to another copy", () -> {
            Scenario s = z9x("z9xfwid");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            eq(failing(p), null, "plan");
            eq(Engine.planId(p), p.id, "the id of the check");
            check(!p.fw.copyNames().isEmpty(), "the fake copies " + p.fw.copyNames());
            p.fw = e.fwCopy(null, null).plan(p.fwSet, p.s, p.t, p.slotSha, p.fw.copyNames());
            check(p.fw.copyNames().isEmpty() && !Engine.planId(p).equals(p.id), "another copy plan " + p.fw.copyNames() + ", the same plan id");
        });
        t("z9x: an HB image, an X50 image, a Z9X image without ro.lumen.image_family=z9x: refused", () -> {
            Scenario s = z9x("z9ximg");
            s.d.props.put("ro.lumen.device", "goat_elegant");
            refused(s, "image", "goat_elegant");
            s.d.props.put("ro.lumen.device", "g0111");
            refused(s, "image", "g0111");
            s.d.props.put("ro.lumen.device", "");
            s.d.props.put("ro.lumen.image_family", "x50");
            refused(s, "image", "Z9X build");
            s.d.props.put("ro.lumen.image_family", "z9x");
            s.d.props.remove("ro.product.cpu.abilist64");
            refused(s, "image", "32-bit");
        });
        t("z9x: the HB boot HAL client (bootctl) refused", () -> { Scenario s = z9x("z9xhal"); s.d.halKind = "bootctl"; refused(s, "hal", "aidl"); });
        t("z9x: a blobs allow-list of another set refused", () -> {
            Scenario s = z9x("z9xset");
            String al = new String(s.d.readFile(Profile.ALLOW_Z9X), StandardCharsets.US_ASCII).replace("set=" + Revisions.Z9X_BLOBS_SET, "set=z9x-other");
            s.put(Profile.ALLOW_Z9X, al.getBytes(StandardCharsets.US_ASCII));
            refused(s, "blobs", "z9x-other");
        });
        t("z9x: the GSI's own c2 store is never taken when the stock one is missing", () -> {
            Scenario s = z9x("z9xc2");
            Files.delete(new File(s.root, "stock/system_ext/lib/libc2plugin_store.so").toPath());
            refused(s, "blobs", "libc2plugin_store.so");
        });
        t("z9x: the stock slot without tries (MBOOT would skip it) refused", () -> {
            Scenario s = z9x("z9xtries");
            byte[] m = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            Misc.Bcab b = Misc.decode(Arrays.copyOfRange(m, 2048, 2080));
            b.slots[0].tries = 0;
            System.arraycopy(Misc.encode(b), 0, m, 2048, 32);
            s.put(s.d.byName("misc"), m);
            refused(s, "misc", "fallback");
        });
        t("z9x: a stale plan (xgimiconfig_a changed after the check) writes nothing", () -> {
            Scenario s = z9x("z9xstale");
            String id = checkOk(s);
            s.put(s.d.byName("xgimiconfig_a"), s.random(1 << 20));
            Map<String, String> before = s.snapshot();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.snapshot(), before, "written");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal")), "HAL called");
        });
        t("z9x: the boot HAL refuses the switch: stock active again, wipe request and slot-b table taken back", () -> {
            Scenario s = z9x("z9xnoact");
            String id = checkOk(s);
            byte[] misc0 = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            byte[] sup0 = s.superBytes();
            byte[] va0 = Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath());
            s.d.failSetActive = true;
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            byte[] misc = Files.readAllBytes(s.d.f(s.d.byName("misc")).toPath());
            check(Arrays.equals(Arrays.copyOf(misc, 2048), Arrays.copyOf(misc0, 2048)), "wipe request taken back");
            Misc.Bcab b = Misc.decode(Arrays.copyOfRange(misc, 2048, 2080));
            check(b.slots[0].successful == 1 && b.slots[0].tries > 0 && b.slots[1].tries == 0, "stock active, b unbootable: " + b.describe());
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            eq(Lp.readSlot(head, 1, false).sha256, Lp.readSlot(sup0, 1, false).sha256, "slot-b table restored");
            check(Arrays.equals(Files.readAllBytes(s.d.f(s.d.byName("vbmeta_a")).toPath()), va0), "stock vbmeta untouched");
        });

        // ------------------------------------------------------------------------------- the write guard
        t("z9x: guard: refuses every write outside the plan, accepts exactly the planned ones", () -> {
            Scenario s = z9x("z9xguard");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            eq(failing(p), null, "plan");
            Engine.WriteGuard g = e.new WriteGuard(p);
            String bn = "/dev/block/by-name/";
            int vb = (int) s.d.size(s.d.byName("vbmeta_b"));
            // allowed
            eq(g.why(bn + "misc", 0, 2048), null, "BCB");
            eq(g.why(bn + "vbmeta_b", 0, vb), null, "vbmeta_b");
            for (String c : new String[] {"optee_b", "owl_b", "satf_b", "xgimiconfig_b"}) {
                eq(g.why(bn + c, 0, 1 << 20), null, c);
                long sz = s.d.size(s.d.byName(c));
                eq(g.why(bn + c, sz - 4096, 4096), null, c + " last block");
                eq(g.why(bn + c, sz - 4096, 8192), c + ": outside the planned copy", c + " past its end");
            }
            eq(g.why(bn + "super", p.lp.primaryOffset, p.lp.blob.length), null, "slot b primary metadata");
            eq(g.why(bn + "super", p.lp.backupOffset, p.lp.metadataMaxSize), null, "slot b backup metadata");
            eq(g.why("/dev/block/mapper/lumen_dsu_system", 0, 4096), null, "own dm device");
            // refused: the stock slot, never-write partitions, other bytes
            for (String n : new String[] {"boot_a", "boot_b", "dtbo_b", "mboot_a", "mboot_b", "vendor_a", "vendor_b", "recovery", "uenv",
                    "xgimidatabase", "xgimisps", "xgimicri", "persist", "project_id", "tvcertificate", "tvconfig_b", "tvservice_b", "bootdata_b",
                    "rom_emmc_boot_a", "mmcblk0", "mmcblk0boot0", "userdata", "metadata", "frp", "cache", "vbmeta_system_a",
                    "optee_a", "owl_a", "satf_a", "xgimiconfig_a", "armfw_b", "system_b", "product_b"})
                check(g.why(bn + n, 0, 4096) != null, "write to " + n + " accepted");
            check(g.why("/dev/block/mmcblk0p20", 0, 4096) != null, "a raw eMMC partition accepted");
            check(g.why("/dev/block/mapper/system_a", 0, 4096) != null, "the stock system dm device accepted");
            check(g.why(bn + "misc", 2048, 32) != null, "the A/B block written directly");
            check(g.why(bn + "misc", 0, 4096) != null, "misc beyond the BCB");
            check(g.why(bn + "vbmeta_a", 0, vb) != null, "stock vbmeta before the switch");
            check(g.why(bn + "vbmeta_b", 64, 4) != null, "vbmeta_b at an offset");
            check(g.why(bn + "super", 0, 4096) != null, "super geometry");
            Lp.Geometry geo = Lp.geometry(p.head);
            for (long o : Lp.slotOffsets(geo, 0)) check(g.why(bn + "super", o, 4096) != null, "the running slot's metadata at " + o);
            for (long o : Lp.slotOffsets(geo, 2)) check(g.why(bn + "super", o, 4096) != null, "metadata slot 2 at " + o);
            check(g.why(bn + "super", p.lp.primaryOffset, p.lp.metadataMaxSize + 4096) != null, "a write past slot b's copy");
            check(g.why(bn + "super", p.lp.primaryOffset + 4096, 4096) != null, "inside slot b's copy but not at its start");
            check(g.why(bn + "super", 1L << 30, 4096) != null, "super data");
            g.switched = true;
            eq(g.why(bn + "vbmeta_a", 0, vb), null, "stock vbmeta after the verified switch");
            check(g.why(bn + "boot_a", 0, 4096) != null && g.why(bn + "xgimiconfig_a", 0, 4096) != null, "the switch opens nothing else of stock");
            // the never list is a refusal of its own, a second layer over the plan: every name, either slot, named
            for (String n : new String[] {"init_boot", "vendor_boot", "recovery", "uenv", "xgimicri", "xgimisps",
                    "xgimidatabase", "persist", "project_id", "tvcertificate", "tvcustomer", "frp", "vendor", "vendor_dlkm", "odm", "product",
                    "system_ext", "system", "metadata", "userdata", "cache", "mmcblk0", "mmcblk0boot0", "mmcblk0boot1"})
                for (String sl : new String[] {"", "_a", "_b"})
                    eq(g.why(bn + n + sl, 0, 4096), n + sl + " is never written by this installer", "never " + n + sl);
            // the first boot stage: both areas hold the running vendor's file here, so it is no part of this plan: refused
            // in either slot, and no boot area may be made writable
            eq(g.why(bn + "rom_emmc_boot_b", 0, 4096), "rom_emmc_boot_b is not in the plan", "the first stage outside the plan");
            eq(g.why(bn + "rom_emmc_boot_a", 0, 4096), "rom_emmc_boot_a belongs to the stock slot a", "the running first stage");
            check(g.why(bn + "rom_emmc_boot", 0, 4096) != null, "rom_emmc_boot without a slot accepted");
            for (String node : new String[] {"mmcblk0boot0", "mmcblk0boot1", "mmcblk0"})
                try {
                    g.allowWritable(node);
                    check(false, node + " made writable outside the plan");
                } catch (Engine.Failure expected) { }
            // dm devices: only the own names over exactly the planned extents, never over a stock extent
            Lp.Placement sy = p.lp.placed.get("system_b");
            g.allowDm("lumen_dsu_system", Arrays.asList(new long[] {sy.startSector, sy.numSectors}));
            Lp.Partition sa = Lp.readSlot(p.head, 0, false).find("system_a");
            for (long[] ex : new long[][] {{sy.startSector + 8, sy.numSectors}, {sy.startSector, sy.numSectors + 8},
                    {sa.extents.get(0).targetData, sy.numSectors}}) {
                boolean threw = false;
                try { g.allowDm("lumen_dsu_system", Arrays.asList(ex)); } catch (Engine.Failure f) { threw = true; }
                check(threw, "dm extent " + ex[0] + "+" + ex[1] + " accepted");
            }
            boolean threw = false;
            try { g.allowDm("system_a", Arrays.asList(new long[] {sy.startSector, sy.numSectors})); } catch (Engine.Failure f) { threw = true; }
            check(threw, "a writable dm device of another name accepted");
            threw = false;
            try { g.unbootable(0); } catch (Engine.Failure f) { threw = true; }
            check(threw, "marking the stock slot unbootable accepted");
            g.unbootable(1);
        });
        t("z9x: guard: the writer itself refuses a write outside the plan before opening anything (put, copy, dm)", () -> {
            Scenario s = z9x("z9xwriter");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            Engine.WriteGuard g = e.new WriteGuard(p);
            Engine.Writer w = e.new Writer(true, g);
            Map<String, String> before = s.snapshot();
            byte[] sup = s.superBytes();
            String[] what = {"put boot_b", "put vbmeta_a", "put boot_b at 4 KiB", "put xgimiconfig_a", "put super slot a", "dm over system_a"};
            for (String x : what) {
                boolean threw = false;
                try {
                    switch (x) {
                        case "put boot_b": w.put(s.d.byName("boot_b"), 0, new byte[4096], x); break;
                        case "put vbmeta_a": w.put(s.d.byName("vbmeta_a"), 0, new byte[4096], x); break;
                        case "put boot_b at 4 KiB": w.put(s.d.byName("boot_b"), 4096, new byte[4096], x); break;
                        case "put xgimiconfig_a": w.put(s.d.byName("xgimiconfig_a"), 0, new byte[4096], x); break;
                        case "put super slot a": w.put(s.d.byName("super"), Lp.slotOffsets(Lp.geometry(p.head), 0)[0], new byte[4096], x); break;
                        default: {
                            Lp.Partition sa = Lp.readSlot(p.head, 0, false).find("system_a");
                            Lp.Placement bad = new Lp.Placement("system_b", sa.extents.get(0).targetData, p.lp.placed.get("system_b").numSectors);
                            p.lp.placed.put("system_b", bad);   // a plan that would land on the stock system
                            w.viaDm("lumen_dsu_system", bad, p.sourcePath, 4096, "x", null);
                        }
                    }
                } catch (Engine.Failure f) {
                    threw = f.step.equals("guard");
                }
                check(threw, x + " not refused by the guard");
            }
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(sup, s.superBytes()), "super");
            check(s.d.events.stream().noneMatch(ev -> ev.startsWith("write-open") || ev.contains(" rw")), "opened for write: " + s.d.events);
        });
        t("z9x: Google services yes on an image whose update channel is a Google edition: refused", () -> {
            Scenario s = z9x("z9xchan");
            googleKit(s);
            s.d.props.put("ro.lumen.ota.manifest_url", "https://github.com/kmuradoff/lumen-os/releases/download/z9x/update-public-gms.json");
            refused(s, "google", "update channel");
        });
        t("z9x: guard: a plan list naming boot, vendor or mboot outside the copy plan of the XGIMI set never writes them", () -> {
            Scenario s = z9x("z9xgprof");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            check(!p.fw.copyNames().contains("boot") && p.fw.copyNames().contains("optee"), "the copy plan " + p.fw.copyNames());
            p.copy.add("boot"); p.copy.add("vendor"); p.copy.add("mboot");
            Engine.WriteGuard g = e.new WriteGuard(p);
            for (String n : new String[] {"boot_b", "vendor_b", "mboot_b"}) check(g.why("/dev/block/by-name/" + n, 0, 4096) != null, n + " accepted");
            eq(g.why("/dev/block/by-name/optee_b", 0, 4096), null, "optee_b");
        });
        t("z9x: the real Z9X layout (super 4617928704, stock 6.15.58 sizes): the try image + blobs + the real Google add-on fit", () -> {
            Lp.Metadata m = new Lp.Metadata();
            m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB; m.rawHeader = new byte[256];
            long sec = 2048;
            // the design notes + stock analysis 2 (lpdump), sizes in bytes
            String[][] parts = {{"system_a", "947302400"}, {"vendor_a", "1519472640"}, {"product_a", "131313664"}, {"system_ext_a", "33226752"}};
            for (String[] x : parts) {
                long n = Long.parseLong(x[1]) / 512;
                m.parts.add(Scenario.part(x[0], "group_oem_a", sec, n));
                m.parts.add(Scenario.part(x[0].replace("_a", "_b"), "group_oem_b", 0, 0));
                sec += (n + 2047) / 2048 * 2048;
            }
            for (String[] g : new String[][] {{"default", "0"}, {"group_oem_a", "4613734400"}, {"group_oem_b", "4613734400"}}) {
                Lp.Group gr = new Lp.Group(); gr.name = g[0]; gr.maxSize = Long.parseLong(g[1]); m.groups.add(gr);
            }
            Lp.BlockDevice b = new Lp.BlockDevice();
            b.firstLogicalSector = 2048; b.alignment = 1048576; b.size = 4617928704L; b.name = "super";
            m.bdevs.add(b);
            byte[] head = Scenario.buildHead(m, 3, 65536, 4096);
            String al = new String(Files.readAllBytes(new File(System.getProperty("gsi"), "release/ota/image/gapps_allow.txt").toPath()), StandardCharsets.UTF_8);
            Google.Zip gz = Google.parseAllow(al).get(0);
            long gapps = Erofs.layout(Google.items(gz)).bytes();
            Lp.Spec sp = new Lp.Spec();
            sp.fresh.put("system", 998490112L);   // the Z9X quick panel D try (lumen-1.0.9-qpdd, system_dsu.img with its footer)
            sp.fresh.put("lumen_blobs", 4L << 20);
            sp.fresh.put("lumen_gapps_addon", gapps);
            sp.share.addAll(Profile.Z9X.share);
            sp.drop.addAll(Profile.Z9X.drop);
            sp.drop.remove("lumen_gapps_addon");
            Lp.Plan lp = Lp.planInactive(head, sp);
            long used = lp.placed.get("system_b").bytes() + lp.placed.get("lumen_blobs_b").bytes() + lp.placed.get("lumen_gapps_addon_b").bytes();
            check(lp.freeBytesBefore - used > (200L << 20), "free after: " + ((lp.freeBytesBefore - used) >> 20) + " MiB");
            System.out.println("     Z9X: free " + (lp.freeBytesBefore >> 20) + " MiB, system_b at " + lp.placed.get("system_b").startSector
                    + ", Google add-on " + (gapps >> 20) + " MiB (" + gz.name + "), free after " + ((lp.freeBytesBefore - used) >> 20) + " MiB");
        });
    }

    /** Cli z9xinstall OUT: the fake Z9X installed by the engine with Google yes; OUT gets lumen_blobs_b.img and allow.txt */
    static void cli(String out) throws Exception {
        File o = new File(out);
        File root = new File(o, "scenario");
        if (!root.mkdirs() && !root.isDirectory()) throw new java.io.IOException("cannot make " + root);
        Scenario s = new Scenario(root, false, "z9x");
        googleKit(s);
        if (RootMain.run(s.d, "check", null, QUIET) != 0) throw new IllegalStateException("check failed: " + s.d.log);
        s.d.props.put(Engine.FW_CONSENT, s.d.prop("sys.lumen.dsu.plan"));   // the user allowed the copy of the XGIMI files
        if (RootMain.run(s.d, "install", s.d.prop("sys.lumen.dsu.plan"), QUIET) != 0) throw new IllegalStateException("install failed: " + s.d.log);
        byte[] sup = s.superBytes();
        Lp.Metadata nb = Lp.readSlot(sup, 1, false);
        Files.write(new File(o, "lumen_blobs_b.img").toPath(), viaTable(sup, nb.find("lumen_blobs_b"), 4 << 20));
        Files.write(new File(o, "allow.txt").toPath(), s.d.readFile(Profile.ALLOW_Z9X));
        Map<String, byte[]> f = new LinkedHashMap<>(s.files);
        File fd = new File(o, "files");
        for (Map.Entry<String, byte[]> e : f.entrySet()) {
            File x = new File(fd, e.getKey());
            x.getParentFile().mkdirs();
            Files.write(x.toPath(), e.getValue());
        }
        System.out.println("z9x install ok: " + nb.parts.size() + " partitions in slot b");
    }
}
