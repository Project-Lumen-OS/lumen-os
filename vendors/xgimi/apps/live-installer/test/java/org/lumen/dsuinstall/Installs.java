// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.PostWrite;
import org.lumen.privacy.Choice;

/** What the tests do with a made-up projector of {@link Scenario}: check it, install on it, and what has to be true after that. */
final class Installs {
    private Installs() {}

    /** the folder of the running test ({@link FreshFolder}) */
    static File folder;
    /** the projectors that the running test has made */
    static final List<Scenario> made = new ArrayList<>();

    static final PrintStream QUIET = new PrintStream(new ByteArrayOutputStream());

    static File dir() throws IOException { return Files.createTempDirectory(folder.toPath(), "d").toFile(); }

    static Scenario scenario(String model, boolean lumen) throws Exception {
        Scenario s = new Scenario(dir(), lumen, model);
        made.add(s);
        return s;
    }

    // ------------------------------------------------------------------------------------------------ the projectors

    static Scenario hb() throws Exception { return scenario("hb", false); }

    /** an HB of model code m on stock version v ("" = unknown) with the product and the audio policy of that stock */
    static Scenario hbRev(String m, String v) throws Exception {
        Scenario s = hb();
        s.d.props.put("ro.boot.xgimi.modelname", m);
        stock(s, v);
        Revisions.Row r = Revisions.lookup("hb", m, v);
        if (r != null && r.product != null) s.d.props.put("ro.vendor.xgimi.product.name", r.product);
        if (v.startsWith("6.17.")) s.stockPolicy61712();
        return s;
    }

    static Scenario z9x() throws Exception { return scenario("z9x", false); }

    static Scenario z9xAt(String version) throws Exception { return stock(z9x(), version); }

    /** an X50 Ultra on a stock that is open for trials only */
    static Scenario x50() throws Exception { return scenario("x50", false); }

    /** the models of the X50 line: model code, image, stock product */
    static final String[][] X50_FAMILY = {{"G0111", "g0111", "Product_dianapro"}, {"G0100", "g0100", "Product_dianamax"},
            {"H0061", "h0061", "Product_dianahy"}, {"H0062", "h0062", "Product_dianahypro"}, {"H0063", "h0063", "Product_dianahymax"}};

    static Scenario x50At(String model, String version) throws Exception {
        Scenario s = x50();
        for (String[] f : X50_FAMILY)
            if (f[0].equals(model)) {
                s.d.props.put("ro.boot.xgimi.modelname", model);
                s.d.props.put("ro.lumen.device", f[1]);
                s.d.props.put("ro.vendor.xgimi.product.name", f[2]);
                return stock(s, version);
            }
        throw new AssertionError(model + " is no X50");
    }

    private static Scenario stock(Scenario s, String version) {
        if (version.isEmpty()) s.d.props.remove("ro.vendor.build.version.incremental");
        else s.d.props.put("ro.vendor.build.version.incremental", "v" + version);
        return s;
    }

    /** another stock build in a partition of the other slot: its bytes differ at the start and at the end */
    static void otherBuild(Scenario s, String... parts) throws IOException {
        for (String n : parts) {
            byte[] b = s.read(n);
            b[100] ^= 1;
            b[b.length - 1] ^= 1;
            s.put(s.d.byName(n), b);
        }
    }

    /**
     * From here on the stand-in for the post-install step of the stock counts as one whose code was read, on every model. The real
     * steps are files of XGIMI, so the tree has only their digests. Undone after the test.
     */
    static void knowTheStep() throws Exception {
        for (FwModel m : FwModel.ALL) for (PostWrite w : m.postWrites) stepsOf(w, Collections.singletonList(Bin.hex(Bin.sha256(Scenario.STEP.getBytes(StandardCharsets.US_ASCII)))));
    }

    private static final Map<PostWrite, List<String>> KNOWN = new IdentityHashMap<>();

    private static void stepsOf(PostWrite w, List<String> digests) throws ReflectiveOperationException {
        KNOWN.putIfAbsent(w, w.writerSha);
        Field f = PostWrite.class.getField("writerSha");
        f.setAccessible(true);
        f.set(w, digests);
    }

    static void forgetTheStep() throws ReflectiveOperationException {
        for (Map.Entry<PostWrite, List<String>> e : KNOWN.entrySet()) stepsOf(e.getKey(), e.getValue());
    }

    // ------------------------------------------------------------------------------------------------ check and install

    static int run(Scenario s, String cmd, String id) { return RootMain.run(s.d, cmd, id, s.d.prop(Engine.FW_CONSENT), QUIET); }

    static int run(Scenario s, String cmd, String id, String consent) { return RootMain.run(s.d, cmd, id, consent, QUIET); }

    static Plan plan(Scenario s) { return new Engine(s.d, null).check(); }

    /** the check as the app starts it, and the answer yes to the copy of the XGIMI files; the id of the plan */
    static String checkOk(Scenario s) {
        if (run(s, "check", null) != 0) throw new AssertionError("check failed: " + plan(s).checks);
        String id = s.d.prop("sys.lumen.dsu.plan");
        s.d.props.put(Engine.FW_CONSENT, id);
        return id;
    }

    static Check line(Plan p, String id) {
        for (Check c : p.checks) if (c.id.equals(id)) return c;
        return null;
    }

    /** the first line that fails, null when none does */
    static String failing(Plan p) {
        for (Check c : p.checks) if (c.level == Check.FAIL) return c.id + ": " + c.text;
        return null;
    }

    static int fails(Plan p) {
        int n = 0;
        for (Check c : p.checks) if (c.level == Check.FAIL) n++;
        return n;
    }

    /** the check refuses with this rule, and gives no plan */
    static void refused(Scenario s, String id, String contains) {
        Plan p = plan(s);
        String f = failing(p);
        that(f != null, "expected a refusal (" + id + ")");
        that(f.startsWith(id + ":"), "refused by " + f + ", want " + id);
        that(contains == null || f.contains(contains), "refusal text '" + f + "' lacks '" + contains + "'");
        that(p.id == null, "a plan id with a refusal: " + f);
        untouched(s);
    }

    /** nothing was opened for writing, and the boot HAL was not asked for anything */
    static void untouched(Scenario s) {
        for (String e : s.d.events) that(!e.startsWith("write-open") && !e.startsWith("hal") && !e.startsWith("sys ") && !e.contains(" rw"), "touched: " + s.d.events);
    }

    static String report(Scenario s) throws IOException {
        return new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
    }

    interface Hook { void run(Engine e) throws Exception; }

    /** a real install of the plan whose hook runs when the engine enters the step; the failure, null when there was none */
    static Engine.Failure installAt(Scenario s, String id, String step, Hook hook) throws Exception {
        Exception[] err = {null};
        Engine[] e = {null};
        e[0] = new Engine(s.d, new Engine.Listener() {
            @Override public void step(String st, int n, int total) {
                if (!st.equals(step)) return;
                try { hook.run(e[0]); } catch (Exception x) { err[0] = x; }
            }

            @Override public void progress(long done, long total) {}

            @Override public void line(String x) {}
        });
        Engine.Failure f = null;
        try {
            e[0].install(id, s.d.prop(Engine.FW_CONSENT), true);
        } catch (Engine.Failure x) {
            f = x;
        }
        if (err[0] != null) throw err[0];
        return f;
    }

    static byte[] viaTable(byte[] sup, Lp.Partition q, int n) {
        byte[] out = new byte[n];
        int at = 0;
        for (Lp.Extent e : q.extents) {
            int k = (int) Math.min(n - at, e.numSectors * 512);
            System.arraycopy(sup, (int) (e.targetData * 512), out, at, k);
            at += k;
            if (at >= n) break;
        }
        return out;
    }

    /**
     * A real install, from the check to the restart, on a projector whose super fits into memory: every write of the plan is done, and
     * nothing else has changed, not a byte of the stock slot but the flags of its vbmeta.
     */
    static Plan install(Scenario s) throws Exception {
        String id = checkOk(s);
        that(s.d.prop("sys.lumen.dsu.live").equals("1") && s.d.prop("sys.lumen.dsu.gate").equals("live"), "the app is not told that this projector is open");
        Plan p = plan(s);
        same(p.id, id, "the plan id of the same projector");
        String o = p.s, t = p.t;
        Map<String, String> before = s.snapshot();
        byte[] sup0 = s.superBytes(), misc0 = s.read("misc"), stockVbmeta = s.read("vbmeta" + o);
        s.d.events.clear();
        same(run(s, "install", id), 0, "install " + s.d.log);
        same(s.d.prop("sys.lumen.dsu.state") + " " + s.d.prop("sys.lumen.dsu.pct"), "done 100", "state");

        // ---- the static partitions
        List<String> written = new ArrayList<>(Arrays.asList("vbmeta" + t, "misc"));
        for (String n : p.copy) written.add(n + t);
        if (p.vbmetaStockNew != null) written.add("vbmeta" + o);
        Map<String, String> after = s.snapshot();
        for (String k : before.keySet()) same(!before.get(k).equals(after.get(k)), written.contains(k), k + " changed");
        for (String n : p.copy) if (!n.equals("rom_emmc_boot")) same(after.get(n + t), before.get(n + o), n + t + " = " + n + o);
        that(Arrays.equals(s.read("vbmeta" + t), Avb.withFlags(stockVbmeta, 3)), "vbmeta" + t + " is the stock vbmeta with flags 3");
        that(Arrays.equals(s.read("vbmeta" + o), Avb.withFlags(stockVbmeta, 3)), "vbmeta" + o + " is the stock vbmeta with flags 3");
        byte[] misc = s.read("misc");
        that(Misc.isWipeRequest(Arrays.copyOf(misc, 2048)), "no wipe request");
        Misc.Slot target = s.slots().slots[p.ti], stock = s.slots().slots[p.si];
        same(target.toString(), "priority 15, tries 6, successful 0", "the new slot starts next, with tries");
        same(stock.toString(), "priority 14, tries 2, successful 1", "the stock slot is the way back");
        for (int i = 2080; i < misc.length; i++)
            that(misc[i] == misc0[i] || i >= Choice.MISC_OFFSET && i < Choice.MISC_OFFSET + Choice.MISC_SIZE, "misc changed at " + i);

        // ---- super: the planned extents and the two tables of the new slot
        byte[] sup = s.superBytes();
        List<long[]> planned = new ArrayList<>();
        for (Sectors pl : p.lp.placed.values()) planned.add(new long[] {pl.offsetBytes(), pl.offsetBytes() + pl.bytes()});
        for (long off : new long[] {p.lp.primaryOffset, p.lp.backupOffset}) planned.add(new long[] {off, off + p.lp.metadataMaxSize});
        for (int i = Arrays.mismatch(sup, sup0); i >= 0; ) {
            boolean in = false;
            for (long[] r : planned) in |= i >= r[0] && i < r[1];
            that(in, "super changed outside of the plan at " + i);
            int from = (i / 4096 + 1) * 4096, k = Arrays.mismatch(sup, from, sup.length, sup0, from, sup0.length);
            i = k < 0 ? -1 : from + k;
        }
        for (boolean backup : new boolean[] {false, true}) {
            same(Lp.readSlot(sup, p.si, backup).sha256, Lp.readSlot(s.head, p.si, backup).sha256, "the stock table");
            same(Lp.readSlot(sup, p.ti, backup).sha256, p.lp.newTableSha256, "the new table");
        }
        Lp.Metadata table = Lp.readSlot(sup, p.ti, false), was = Lp.readSlot(s.head, p.si, false);
        List<String> names = new ArrayList<>(), want = new ArrayList<>(Arrays.asList(Profile.SYSTEM + t, Profile.BLOBS + t));
        for (Lp.Partition q : table.parts) names.add(q.name);
        for (String n : p.profile.share) want.add(n + t);
        if (p.gappsFile != null) want.add(Google.PART + t);
        Collections.sort(names);
        Collections.sort(want);
        same(names, want, "the partitions of the new table");
        for (String n : p.profile.share) same(table.find(n + t).extents.get(0).targetData, was.find(n + o).extents.get(0).targetData, n + " is the one of the stock");
        byte[] img = Files.readAllBytes(s.system.toPath());
        that(Arrays.equals(viaTable(sup, table.find(Profile.SYSTEM + t), img.length), img), "the new system is the running image");
        byte[] blobs = viaTable(sup, table.find(Profile.BLOBS + t), p.profile.blobsSize);
        that(Arrays.equals(blobs, p.blobsImage), "the files of the stock");
        Map<String, byte[]> tar = Blobs.untar(blobs);
        for (Map.Entry<String, byte[]> f : s.files.entrySet()) that(Arrays.equals(tar.get(f.getKey()), f.getValue()), f.getKey() + " is the one of the stock");
        that(new String(tar.get("MANIFEST"), StandardCharsets.US_ASCII).endsWith(stockRecord(s, p, sup0)), "the record of the stock system");
        if (p.gappsFile != null)
            same(Bin.hex(Bin.sha256(viaTable(sup, table.find(Google.PART + t), (int) p.gappsLayout.bytes()))), p.gappsSha, "Google services are the checked ones");

        // ---- the order: the new slot closed first, the wipe request before the switch, the stock vbmeta only after it
        List<String> ev = s.d.events;
        String bn = "write-open /dev/block/by-name/";
        int closed = ev.indexOf("hal setUnbootable " + p.ti), opened = ev.indexOf("hal setActive " + p.ti);
        that(closed >= 0 && opened > closed && ev.lastIndexOf("hal setActive " + p.ti) == opened, "the switch: " + ev);
        that(ev.indexOf(bn + "misc") > closed && ev.indexOf(bn + "misc") < opened, "the wipe request: " + ev);
        for (int i = 0; i < ev.size(); i++) {
            String e = ev.get(i);
            that(!e.startsWith("not brought to the disk"), e);
            that(!e.equals("hal setUnbootable " + p.si) && !e.equals("hal setActive " + p.si), "the boot HAL asked about the stock slot: " + ev);
            if (!e.startsWith("write-open")) continue;
            that(i > closed, "written before the slot was closed: " + ev);
            if (e.equals(bn + "vbmeta" + o)) that(i > opened, "the stock vbmeta before the switch: " + ev);
            else that(!e.startsWith(bn) || e.endsWith(t) || e.equals(bn + "misc") || e.equals(bn + "super"), "opened for writing: " + e);
        }
        that(s.d.gsiCalls.contains("wipe"), "the trial is not removed: " + s.d.gsiCalls);
        same(run(s, "reboot", null), 0, "restart");
        that(ev.contains("reboot reboot,recovery"), "restart into the wipe: " + ev);
        return p;
    }

    /** what lumen_ota.sh stock_record reads: where the stock system starts and the head of its table, with their digests */
    private static String stockRecord(Scenario s, Plan p, byte[] sup) throws Exception {
        long sector = Lp.readSlot(s.head, p.si, false).find(Profile.SYSTEM + p.s).extents.get(0).targetData;
        int table = (int) Lp.slotOffsets(Lp.geometry(s.head), p.si)[0], at = (int) (sector * 512);
        return "stock_slot=" + p.s + "\nstock_system=" + sector + ":" + Bin.hex(Bin.sha256(Arrays.copyOfRange(sup, at, at + 4096)))
                + "\nstock_table=" + table + ":" + Bin.hex(Bin.sha256(Arrays.copyOfRange(sup, table, table + 80))) + "\n";
    }

    private static void that(boolean b, String what) { if (!b) throw new AssertionError(what); }

    private static void same(Object got, Object want, String what) { that(want.equals(got), what + ": " + got + ", want " + want); }
}
