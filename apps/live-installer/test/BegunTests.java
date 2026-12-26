// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.lumen.dsuinstall.CowClearTests.PARTS;
import static org.lumen.dsuinstall.CowClearTests.keepsRefusal;
import static org.lumen.dsuinstall.DsuTests.QUIET;
import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.failing;
import static org.lumen.dsuinstall.DsuTests.hb;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;

import org.lumen.snapshot.UpdateState;

/**
 * An update of the stock that was begun and never applied: XGIMI loads a new firmware by itself, and the user starts Lumen OS Live meanwhile. It
 * holds all the free space of super from its first second. The install answered that Lumen OS does not fit, on a projector where it fits with room to spare.
 */
final class BegunTests {
    private BegunTests() {}

    private static final String OTA = "/metadata/ota/", SNAPSHOTS = OTA + "snapshots/";
    private static final List<String> FILES = Arrays.asList(SNAPSHOTS + "product_b", SNAPSHOTS + "system_b", SNAPSHOTS + "system_ext_b", SNAPSHOTS + "vendor_b", OTA + "state");

    /**
     * What Android has from the first seconds of an update into slot {@code to} (libsnapshot BeginUpdate, CreateUpdateSnapshots): the table of that
     * slot is made anew from the running one, its copies get all the free space of super, each partition has a status file,
     * and the state is initiated until the last byte is written.
     */
    static void begin(Scenario s, String from, String to) throws Exception {
        int run = from.equals("_a") ? 0 : 1;
        Lp.Metadata current = CowClearTests.withoutCow(Lp.readSlot(s.head, run, false)), target = CowClearTests.inPlace(current, from, to);
        CowClearTests.addCows(target, to, current);
        CowClearTests.writeSlot(s.head, Lp.geometry(s.head), 1 - run, target, true, true);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.write(s.head); }
        for (String n : PARTS) s.put(SNAPSHOTS + n + to, OtaTests.b(0x0a, 0x01, 0x78));
        OtaTests.state(s, OtaTests.b(0x08, UpdateState.INITIATED));
    }

    /** the same after its cancel (RemoveAllUpdateState): the state is none, and the table of the slot stays as it was */
    static void cancel(Scenario s, String to) throws Exception {
        for (String n : PARTS) Files.delete(s.d.f(SNAPSHOTS + n + to).toPath());
        OtaTests.state(s, new byte[0]);
    }

    private static Scenario begun(String n) throws Exception {
        Scenario s = hb(n);
        begin(s, "_a", "_b");
        return s;
    }

    private static List<String> ended(Scenario s) {
        List<String> r = new ArrayList<>();
        for (String e : s.d.events) if (e.startsWith("end ")) r.add(e.substring(4));
        return r;
    }

    private static void installs(Scenario s) throws Exception {
        String id = checkOk(s);
        s.d.events.clear();
        eq(RootMain.run(s.d, "install", id, QUIET), 0, "install " + s.d.log);
        eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
    }

    static void all() throws Exception {
        t("ota: begun: the numbers of a G0148 on 6.17.12 one second after the full update to 6.17.18 began, and the image that was refused there", () -> {
            Lp.Metadata m = new Lp.Metadata();
            m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB; m.rawHeader = new byte[256];
            long[][] stock = {{2048, 1353616}, {1355776, 2688128}, {4044800, 115960}, {4161536, 6520}};
            for (int i = 0; i < stock.length; i++) {
                m.parts.add(Scenario.part(PARTS[i] + "_a", "group_oem_a", stock[i][0], stock[i][1]));
                m.parts.add(Scenario.part(PARTS[i] + "_b", "group_oem_b", 0, 0));
            }
            for (String g : new String[] {"default", "group_oem_a", "group_oem_b"}) {
                Lp.Group x = new Lp.Group();
                x.name = g; x.maxSize = g.equals("default") ? 0 : 3460300800L;
                m.groups.add(x);
            }
            Lp.BlockDevice bd = new Lp.BlockDevice();
            bd.firstLogicalSector = 2048; bd.alignment = 1048576; bd.size = 3464495104L; bd.name = "super";
            m.bdevs.add(bd);
            byte[] head = Scenario.buildHead(m, 3, 65536, 4096);
            Lp.Metadata b = CowClearTests.inPlace(m, "_a", "_b");
            Lp.Group cow = new Lp.Group();
            cow.name = "cow";
            b.groups.add(cow);
            b.parts.add(Scenario.part("system_b-cow", "cow", 4168056, 1356920));
            b.parts.add(Scenario.part("vendor_b-cow", "cow", 5524976, 1241616));
            CowClearTests.writeSlot(head, Lp.geometry(head), 1, b, true, true);

            Lp.Spec sp = new Lp.Spec();
            sp.sourceSuffix = "_a"; sp.targetSuffix = "_b";
            sp.fresh.put(Profile.SYSTEM, 657518592L + 5287936);   // 1.0.10-beta41 with the hash tree that a trial adds
            sp.fresh.put(Profile.BLOBS, (long) Profile.HB.blobsSize);
            sp.fresh.put(Google.PART, 395 * Scenario.MIB);
            sp.share.addAll(Profile.HB.share);
            String why = null;
            try { Lp.planInactive(head, sp); } catch (Lp.LpException e) { why = e.getMessage(); }
            check(why != null && why.startsWith("no free region of 662806528 bytes in super for system (0 MiB free, "), "refusal " + why);
            sp.staleOld.addAll(Arrays.asList("system_b-cow", "vendor_b-cow"));
            Lp.Plan p = Lp.planInactive(head, sp);
            eq(p.freeBytesKept, 0L, "free with the copies");
            eq(p.freeBytesBefore / 1000000, 1329L, "free without them");
            CowClearTests.noCowIn(p.table);
            CowClearTests.overlapsOnlyCow(head, p);
        });

        t("ota: begun: the install goes into that space, and ends the update first: a status file that stays would keep the recovery from the wipe", () -> {
            Scenario s = begun("begun");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            eq(OtaTests.line(p, "ota").level, Engine.WARN, "ota line");
            eq(OtaTests.line(p, "leftover").level, Engine.INFO, "leftover line");
            check(OtaTests.line(p, "super").text.contains("0 MiB without the space of system_b-cow"), OtaTests.line(p, "super").text);
            eq(p.ending, FILES, "what is ended");
            Lp.Metadata stock = Lp.readSlot(s.head, 0, false);
            installs(s);
            eq(ended(s), FILES, "ended");
            List<String> ev = s.d.events;
            check(ev.indexOf("end " + FILES.get(0)) > ev.indexOf("hal setUnbootable 1") && ev.contains("hal setUnbootable 1"), "slot b is closed first: " + ev);
            int first = -1;
            for (int i = 0; i < ev.size() && first < 0; i++) if (ev.get(i).startsWith("write-open")) first = i;
            check(first > ev.lastIndexOf("end " + OTA + "state"), "the state is ended before the first write: " + ev);
            check(s.d.list(SNAPSHOTS).isEmpty() && s.d.readFile(OTA + "state").length == 0, "files of the update left");
            byte[] head = Arrays.copyOf(s.superBytes(), s.head.length);
            eq(Lp.readSlot(head, 0, false).sha256, stock.sha256, "the stock table");
            CowClearTests.noCowIn(Lp.readSlot(head, 1, false));
        });

        t("ota: begun: after its cancel nothing in /metadata tells of it, and its table still holds the space: replaced too", () -> {
            Scenario s = begun("begunoff");
            cancel(s, "_b");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            check(p.lp.ignoredOld.contains("system_b-cow") && p.ending.isEmpty(), p.lp.ignoredOld + " " + p.ending);
            installs(s);
            check(ended(s).isEmpty(), "ended " + ended(s));
        });

        t("ota: begun: a compressed one keeps the old table beside its state while it is written, that file goes too", () -> {
            Scenario s = begun("begunvabc");
            s.put(OTA + "old-partition-metadata", new byte[8]);
            installs(s);
            List<String> e = ended(s);
            check(e.indexOf(OTA + "old-partition-metadata") == e.size() - 2 && e.indexOf(OTA + "state") == e.size() - 1, "order " + e);
            check(!s.d.exists(OTA + "old-partition-metadata"), "still there");
        });

        t("ota: begun: whatever does not look like an update that Android itself would cancel is left alone", () -> {
            String[][] doubts = {{SNAPSHOTS + "vendor_a", "has a snapshot of vendor_a, which is not of slot b"},
                    {"/dev/block/mapper/system_b-base", "/dev/block/mapper/system_b-base of the update that was begun is there"},
                    {OTA + "rollback-indicator", "rollback-indicator is still there"}, {OTA + "allow-forward-merge", "allow-forward-merge is still there"}};
            for (String[] x : doubts) {
                Scenario s = begun("begundoubt");
                s.put(x[0], new byte[1]);
                keepsRefusal(s, x[1]);
                check(ended(s).isEmpty(), "ended " + ended(s));
            }
            // cancelled, with something left: no update, but nobody can say what its space is
            Scenario s = begun("begundoubt2");
            cancel(s, "_b");
            s.put(SNAPSHOTS + "system_b", new byte[1]);
            refused(s, "super", "the space of system_b-cow in slot b's old table stays taken: snapshot status files are still there: system_b");
        });

        t("ota: begun: the dry run names what it would end and ends nothing", () -> {
            Scenario s = begun("begundry");
            eq(RootMain.run(s.d, "dry", checkOk(s), QUIET), 0, "dry rc");
            check(ended(s).isEmpty(), "ended " + ended(s));
            check(String.join("\n", s.d.log).contains("WOULD: end the XGIMI update that was begun for slot b (" + SNAPSHOTS + "product_b, "), "log " + s.d.log);
            eq(s.d.list(SNAPSHOTS).size(), 4, "status files");
        });

        t("ota: begun: a file that does not go stops the install before anything is written, and the next try goes on with what is left", () -> {
            Scenario s = begun("begunstays");
            String id = checkOk(s);
            s.d.events.clear();
            s.d.keepsUpdateFile = SNAPSHOTS + "system_ext_b";
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "install rc");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("write-open")), "written: " + s.d.events);
            check(s.d.readFile(OTA + "state").length > 0, "the state no longer says that there is an update to cancel");
            s.d.keepsUpdateFile = null;
            eq(plan(s).ending, Arrays.asList(SNAPSHOTS + "system_ext_b", SNAPSHOTS + "vendor_b", OTA + "state"), "what is left");
            installs(s);
        });

        t("ota: begun: the write guard ends only the files of this update, of slot b, while the stock slot still starts", () -> {
            for (String yes : FILES) check(Snapshots.endable(yes), yes);
            for (String no : new String[] {SNAPSHOTS, SNAPSHOTS + "a/b", SNAPSHOTS + "..", OTA, OTA + "snapshot-boot", "/metadata/gsi/dsu/active", "/data/x"})
                check(!Snapshots.endable(no), no);
            Scenario s = begun("begunguard");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            Engine.WriteGuard g = e.new WriteGuard(p);
            for (String own : FILES) g.allowEnding(own);
            for (String other : new String[] {SNAPSHOTS + "system_a", SNAPSHOTS + "odm_b", OTA + "snapshot-boot", "/metadata/gsi/dsu/active"})
                eq(guard(g, other), "refused to end " + other + ": is not of an update that this plan ends", other);
            // a plan that names what it must not
            p.ending.addAll(Arrays.asList(SNAPSHOTS + "system_a", OTA + "snapshot-boot"));
            check(guard(g, SNAPSHOTS + "system_a").contains("is not of slot b"), "a file of slot a");
            check(guard(g, OTA + "snapshot-boot").contains("is no file of an update"), "the boot indicator");
            g.switched = true;
            check(guard(g, OTA + "state").contains("the switch is done"), "after the switch");
            g.switched = false;
            p.update.state = UpdateState.UNVERIFIED;
            check(guard(g, OTA + "state").contains("is not of an update that this plan ends"), "an applied update");
        });
    }

    private static String guard(Engine.WriteGuard g, String path) {
        try {
            g.allowEnding(path);
        } catch (Engine.Failure f) {
            return f.getMessage();
        }
        return "allowed";
    }
}
