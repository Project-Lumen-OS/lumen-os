// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.lumen.fwcopy.FwCopy;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwSet;
import org.lumen.fwcopy.Verdict;
import org.lumen.snapshot.UpdateState;

/**
 * The check: reads the projector and decides whether Lumen OS can be installed on it and how. It writes nothing (it mounts stock
 * partitions read-only to read the codec files) and answers with a {@link Plan}. Each step asks one thing and adds its line;
 * a step after which nothing more can be said ends the check.
 */
final class Planner {
    private final Device d;
    private final Engine.Listener l;
    /** the same checks on a system that is no DSU try */
    private final boolean probe;
    private final Plan p = new Plan();
    /** the table of the running slot */
    private Lp.Metadata table;
    /** what a finished stock update left in the two tables of super, counted as free */
    private final Set<String> staleCow = new TreeSet<>(), staleOld = new TreeSet<>();
    /** why the copies of an update in the old table of slot t stay taken, "" when none do */
    private String oldTaken = "";

    Planner(Device d, Engine.Listener l, boolean probe) { this.d = d; this.l = l; this.probe = probe; }

    Plan check() {
        try {
            if (steps()) {
                add("power", Check.INFO, "keep the projector plugged in and do not switch it off until Lumen OS has started");
                add("stick", Check.INFO, "have the XGIMI restore USB stick for this model ready (the way back if anything fails)");
                add("erase", Check.INFO, "ALL data on the projector is erased on the next start (stock apps, accounts, settings, files)");
            }
        } catch (Exception e) {
            add("internal", Check.FAIL, e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            d.unmountAll();
        }
        if (p.ok() && !probe) p.id = p.planId();
        return p;
    }

    private boolean steps() throws IOException {
        return projector() && trial() && bootRecord() && stockUpdate() && runningTable() && leftovers() && runningImage() && google()
                && room() && xgimiSet() && vbmeta() && codecs() && services() && workRoom() && addOn();
    }

    private void add(String id, int level, String text) { p.checks.add(new Check(id, level, text)); }

    /** which projector this is: its model code, its stock version and the folder of its stock vendor belong together */
    private boolean projector() throws IOException {
        String m = Engine.model(d);
        p.model = m;
        p.serial = d.prop("ro.serialno");
        if (m.isEmpty()) { add("model", Check.FAIL, "the projector model is unknown (no ro.boot.xgimi.modelname)"); return false; }
        p.profile = Profile.of(m);
        if (p.profile == null) { add("model", Check.FAIL, "projector " + m + " is not supported by this installer"); return false; }
        p.stock = Revisions.stockVersion(d);
        // every projector is gated on its model code and its exact stock version
        p.rev = Revisions.lookup(p.profile.id, m, p.stock);
        if (p.rev == null) { add("model", Check.FAIL, "projector " + m + " is not in the support table of the " + p.profile.name); return false; }
        add("model", Check.OK, p.rev.label + " (" + m + ")");
        String who = m + " on stock " + (p.stock.isEmpty() ? "of unknown version" : p.stock);
        if (p.rev.verdict == RevisionVerdict.REFUSE) { add("revision", Check.FAIL, who + ": " + p.rev.note); return false; }
        add("revision", p.rev.verdict == RevisionVerdict.LIVE ? Check.OK : Check.INFO, who + (p.rev.verdict == RevisionVerdict.LIVE
                ? ": cleared for the install from a DSU try" : ": " + p.rev.note));
        // the stock product of that model, its own config folder
        String prod = d.prop("ro.vendor.xgimi.product.name");
        if (prod.isEmpty()) add("product", Check.WARN, "ro.vendor.xgimi.product.name is empty: the stock product of the " + m + " is not cross-checked");
        else if (!prod.equals(p.rev.product)) {
            add("product", Check.FAIL, m + " on stock " + p.stock + " reports product " + prod + ", expected " + p.rev.product + ": a cross-flashed or unknown unit");
            return false;
        } else add("product", Check.OK, "stock product " + prod);
        String cfg = Profile.XGIMICONFIG + "/" + m + "/system.ini";
        if (d.exists(cfg)) add("config", Check.OK, "the stock vendor has the config folder of the " + m);
        else if (d.exists(Profile.XGIMICONFIG)) {
            add("config", Check.FAIL, "the stock vendor has no config folder for the " + m + " (" + cfg + "): firmware of another model");
            return false;
        } else add("config", Check.WARN, Profile.XGIMICONFIG + " is not readable: the model's stock config is not cross-checked");
        return true;
    }

    /** Lumen OS runs as a DSU try, made for this projector, on an unlocked one with two slots */
    private boolean trial() throws IOException {
        if ("0".equals(d.prop("ro.lumen.dsu_install"))) add("switch", Check.FAIL, "turned off in this image (ro.lumen.dsu_install=0)");
        if (!"1".equals(d.prop("ro.gsid.image_running"))) {
            if (!probe) { add("dsu", Check.FAIL, "Lumen OS is not running as a DSU try: nothing to install from"); return false; }
            add("dsu", Check.WARN, "probe only: Lumen OS is not running as a DSU try (read-only checks, no plan)");
        } else add("dsu", Check.OK, "Lumen OS runs as a DSU try" + (d.prop("ro.gsid.dsu_slot").isEmpty() ? "" : " (" + d.prop("ro.gsid.dsu_slot") + ")"));
        String mis = p.profile.imageMismatch(d);
        add("image", mis == null ? Check.OK : Check.FAIL, mis == null ? "the running image is Lumen OS for this projector" : mis);
        String vbs = d.prop("ro.boot.verifiedbootstate");
        add("orange", "orange".equals(vbs) ? Check.OK : Check.FAIL, "boot state " + vbs + ("orange".equals(vbs) ? "" : ": only an unlocked (orange) projector can take Lumen OS"));
        p.s = d.prop("ro.boot.slot_suffix");
        if (!"_a".equals(p.s) && !"_b".equals(p.s)) { add("ab", Check.FAIL, "not an A/B projector (slot suffix '" + p.s + "')"); return false; }
        p.t = "_a".equals(p.s) ? "_b" : "_a";
        p.si = "_a".equals(p.s) ? 0 : 1;
        p.ti = 1 - p.si;
        boolean dyn = "true".equals(d.prop("ro.boot.dynamic_partitions")), vab = "true".equals(d.prop("ro.virtual_ab.enabled"));
        add("ab", dyn && vab ? Check.OK : Check.FAIL, "stock runs in slot " + p.s.substring(1) + ", Lumen OS goes to slot " + p.t.substring(1)
                + (dyn && vab ? "" : " (dynamic partitions " + dyn + ", virtual A/B " + vab + ")"));
        return dyn && vab;
    }

    /** misc: the A/B block, the stock slot must be a good fallback; the boot HAL's merge status */
    private boolean bootRecord() throws IOException {
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.bcab = Misc.decode(misc.read(Misc.BCAB_OFFSET, Misc.BCAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            add("misc", Check.FAIL, "cannot read the A/B block in misc: " + e.getMessage());
            return false;
        }
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.vab = Misc.decodeVab(misc.read(Misc.VAB_OFFSET, Misc.VAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            add("misc", Check.FAIL, "cannot read the boot HAL's merge status in misc: " + e.getMessage() + ", so whether an XGIMI update is in use cannot be told");
            return false;
        }
        if (p.bcab.nbSlot != 2) { add("misc", Check.FAIL, "A/B block names " + p.bcab.nbSlot + " slots"); return false; }
        Misc.Slot cur = p.bcab.slots[p.si];
        // MBOOT selects slots with U-Boot's android_ab (its strings "ANDROID: Attempting slot %c, tries remaining %d",
        // slot_suffix stored without '_' = the pre-2023 code): a slot with tries_remaining 0 or verity_corrupted is
        // skipped there even when it is marked successful. The stock slot is the fallback only if MBOOT can pick it.
        if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0 || cur.verityCorrupted != 0)
            add("misc", Check.FAIL, "the stock slot " + p.s.substring(1) + " is not a good fallback (" + cur + ")");
        else add("misc", Check.OK, "A/B block: " + p.bcab.describe() + "; boot HAL merge status " + p.vab.describe(p.si));
        return true;
    }

    /** no update pending or merging (/metadata/ota is shared with stock, read like libsnapshot: Snapshots) */
    private boolean stockUpdate() throws IOException {
        p.update = Snapshots.read(d, p.vab.status(p.si));
        if (p.update.unreadable != null) { add("ota", Check.FAIL, "cannot read what an XGIMI update left: " + p.update.unreadable); return false; }
        if (p.update.pending()) add("ota", Check.FAIL, "an XGIMI update is still pending or merging (" + p.update + "): finish it on stock first");
        else if (p.update.state == UpdateState.INITIATED)
            add("ota", Check.WARN, "no update pending, an XGIMI update for slot " + p.t.substring(1) + " was being prepared (" + p.update + "): installing replaces it");
        else add("ota", p.update.state == UpdateState.UNKNOWN ? Check.WARN : Check.OK, "no update pending (" + p.update + ")");
        return true;
    }

    /** super: the running table */
    private boolean runningTable() throws IOException {
        String sup = d.byName("super");
        try (Blk b = d.open(sup, false)) {
            byte[] g0 = b.read(0, Lp.RESERVED + Lp.GEOMETRY_SIZE);
            Lp.Geometry g = Lp.geometry(g0);
            p.head = b.read(0, (int) Lp.metadataAreaBytes(g));
        } catch (IOException | Lp.LpException e) {
            add("super", Check.FAIL, "cannot read the LP metadata of super: " + e.getMessage());
            return false;
        }
        try {
            table = Lp.readSlot(p.head, p.si, false);
        } catch (Lp.LpException e) {
            add("super", Check.FAIL, "the running table does not parse: " + e.getMessage());
            return false;
        }
        Lp.Partition ss = table.find("system" + p.s);
        if (ss == null || ss.extents.isEmpty()) { add("stock", Check.FAIL, "the stock slot has no system" + p.s + " in its table"); return false; }
        return true;
    }

    /**
     * -cow entries in the stock table: the working copies of an update still being finished, or the leftovers of
     * a finished one (libsnapshot drops them only when the next update starts). Still in use: wait on stock. Proven
     * stale (Snapshots.clearable, every condition libsnapshot and update_engine rely on): cleared like Android does
     * when the next update is prepared, in the new table of slot t only; the stock table is never written. Else no
     * plan, as before.
     */
    private boolean leftovers() throws IOException {
        List<Lp.Partition> cow = Snapshots.cowOf(table);
        if (!cow.isEmpty()) {
            if (p.update.pending()) return false;   // the ota line says it already
            Snapshots.leftovers(d, p.update, cow);
            List<String> names = new ArrayList<>();
            long cowBytes = 0;
            for (Lp.Partition c : cow) { names.add(c.name); cowBytes += c.bytes(); }
            if (p.update.pending()) {
                add("ota", Check.FAIL, "the stock table has " + String.join(", ", names) + " and the XGIMI update still uses them (" + p.update + "): finish it on stock first");
                return false;
            }
            String why;
            try {
                why = Snapshots.clearable(d, p.update, table, Lp.readSlot(p.head, p.si, true), p.s, p.t);
            } catch (Lp.LpException e) {
                why = "the backup copy of the running table does not parse: " + e.getMessage();
            } catch (IOException e) {
                why = e.getMessage();
            }
            if (why != null) {
                add("leftover", Check.FAIL, "an earlier XGIMI update left " + String.join(", ", names) + " (" + Bin.mib(cowBytes) + " MiB of super) in the stock table, nothing is pending ("
                        + p.update + "), but they cannot be cleared safely: " + why + ". Waiting does not help");
                return false;
            }
            staleCow.addAll(names);
            staleOld.addAll(oldCopies());
            add("leftover", Check.INFO, "an earlier XGIMI update left " + String.join(", ", names) + " (" + Bin.mib(cowBytes) + " MiB of super), finished and unused ("
                    + p.update + "): the install leaves them out of slot " + p.t.substring(1) + "'s new table and uses their space, as Android does when"
                    + " the next update starts; the stock table stays as it is"
                    + (staleOld.isEmpty() ? "" : "; slot " + p.t.substring(1) + "'s old table holds " + String.join(", ", staleOld) + " of an earlier update, its space counts as free too"));
        } else if (!oldTable()) return false;
        p.ending.addAll(Snapshots.ending(d, p.update));
        return true;
    }

    /**
     * An update of the stock for slot t that was begun and never applied, or was cancelled. Before its first byte Android gives its copies all
     * the free space of super in the table of slot t (a G0148 on 6.17.12, the full update to 6.17.18: 1331 of 1331 MB), and they stay there until
     * the next update makes that table anew. The running table names none of it. No update in use ({@link Snapshots#doubt}): this space is free, as it
     * is for the next update, and what was begun is ended by the install ({@link Plan#ending}).
     */
    private boolean oldTable() throws IOException {
        Set<String> old = oldCopies();
        boolean begun = p.update.begun();
        String doubt = begun || !old.isEmpty() ? Snapshots.doubt(d, p.update, p.t) : null;
        if (doubt != null && begun) {
            add("leftover", Check.FAIL, "an XGIMI update for slot " + p.t.substring(1) + " was begun (" + p.update + "), but it cannot be ended safely: " + doubt);
            return false;
        }
        if (doubt != null) oldTaken = "; the space of " + String.join(", ", old) + " in slot " + p.t.substring(1) + "'s old table stays taken: " + doubt;
        else staleOld.addAll(old);
        if (staleOld.isEmpty()) add("leftover", Check.OK, "no leftovers of an earlier XGIMI update in the stock table");
        else add("leftover", Check.INFO, "an XGIMI update for slot " + p.t.substring(1) + " that never started left " + String.join(", ", staleOld) + " in that slot's old table ("
                + p.update + "): the install replaces that table and uses their space, as Android does when the next update starts");
        return true;
    }

    private Set<String> oldCopies() { return Snapshots.staleOld(d, slotOrNull(p.head, p.ti, false), slotOrNull(p.head, p.ti, true)); }

    /** the running image: the dm device under / (DSU: system_gsi, maybe below a -verity device) */
    private boolean runningImage() throws IOException {
        List<String> stack = d.dmStackOf("/");
        if (stack.isEmpty()) stack = d.dmStackOf("/system");
        String base = stack.isEmpty() ? null : stack.get(stack.size() - 1);
        if (base == null || !base.startsWith("system")) { add("source", Check.FAIL, "cannot find the device of the running system (" + stack + ")"); return false; }
        p.sourcePath = d.mapper(base);
        p.sourceBytes = d.size(p.sourcePath);
        try (Blk src = d.open(p.sourcePath, false)) {
            p.footer = Avb.footer(src);
            if (p.footer != null) {
                Avb.VbMeta v = Avb.footerVbmeta(src, p.footer);
                for (Avb.Hashtree h : v.hashtrees) if ("system".equals(h.partition)) p.hashtree = h;
            }
        }
        if (p.sourceBytes <= 0 || p.sourceBytes % 4096 != 0) { add("source", Check.FAIL, "odd size of the running image: " + p.sourceBytes); return false; }
        if (p.hashtree != null) add("source", Check.OK, "running image " + base + ", " + Bin.mib(p.sourceBytes) + " MiB, AVB hash tree to check it against");
        else add("source", Check.WARN, "running image " + base + ", " + Bin.mib(p.sourceBytes) + " MiB, no AVB hash tree: the copy is checked by sha256 only");
        return true;
    }

    /**
     * Google services: the user's choice (sys.lumen.dsu.google, set by the app) against what this trial offers;
     * yes on a no-Google image = a fresh lumen_gapps_addon_t next to system_t (Google.java), its size known from the list
     */
    private boolean google() throws IOException {
        p.googleOffer = Google.offer(d);
        p.google = Google.decide(p.googleOffer, d.prop(Google.PROP));
        if (p.google.refusal != null) { add("google", Check.FAIL, p.google.refusal); return false; }
        if (p.google.on && p.googleOffer.kind == GoogleKind.ADDON) {
            try {
                p.gappsLayout = Erofs.layout(Google.items(p.googleOffer.zip));
            } catch (IOException e) {
                add("google", Check.FAIL, "Google services: " + e.getMessage());
                return false;
            }
        }
        String chan = d.prop("ro.lumen.ota.manifest_url");   // the image's update channel
        if (Google.channel(chan, p.googleOffer, p.google.on) == null && !chan.isEmpty()) {
            add("google", Check.FAIL, "no update channel for Google services " + p.google.word() + " on this image (" + chan + ")");
            return false;
        }
        return true;
    }

    /** free space in super and the plan of the new table */
    private boolean room() throws IOException {
        Lp.Spec spec = new Lp.Spec();
        spec.sourceSuffix = p.s; spec.targetSuffix = p.t;
        spec.fresh.put(Profile.SYSTEM, p.sourceBytes);
        spec.fresh.put(Profile.BLOBS, (long) p.profile.blobsSize);
        spec.share.addAll(p.profile.share);
        spec.drop.addAll(p.profile.drop);
        spec.staleCow.addAll(staleCow);
        spec.staleOld.addAll(staleOld);
        long gappsBytes = p.gappsLayout == null ? 0 : p.gappsLayout.bytes();
        if (p.gappsLayout != null) {
            spec.drop.remove(Google.PART);   // a Lumen source slot's own add-on is replaced by the fresh one
            spec.fresh.put(Google.PART, gappsBytes);
        }
        try {
            p.lp = Lp.planInactive(p.head, spec);
            Lp.Placement sy = p.lp.placed.get("system" + p.t);
            add("super", Check.OK, "room in super: " + Bin.mib(p.lp.freeBytesBefore) + " MiB free"
                    + (p.lp.cleared.isEmpty() && p.lp.ignoredOld.isEmpty() ? "" : " (" + Bin.mib(p.lp.freeBytesKept) + " MiB without the space of "
                            + String.join(", ", p.lp.cleared.isEmpty() ? p.lp.ignoredOld : p.lp.cleared) + ")")
                    + ", Lumen OS takes " + Bin.mib(sy.bytes() + p.profile.blobsSize + gappsBytes)
                    + " MiB" + (gappsBytes > 0 ? " with Google services (" + Bin.mib(gappsBytes) + " MiB)" : "")
                    + (p.lp.reusedOld.isEmpty() ? "" : ", in the space of slot " + p.t.substring(1) + "'s old " + String.join(", ", p.lp.reusedOld)
                            + " (only that slot's table named it)")
                    + "; stock system" + p.s + " stays where it is");
        } catch (Lp.LpException e) {
            add("super", Check.FAIL, "no plan for slot " + p.t.substring(1) + ": " + e.getMessage() + "; Lumen OS needs system "
                    + Bin.mib(p.sourceBytes) + " MiB + " + Profile.BLOBS + " " + Bin.mib(p.profile.blobsSize) + " MiB"
                    + (gappsBytes > 0 ? " + Google services " + Bin.mib(gappsBytes) + " MiB" : "")
                    + (staleCow.isEmpty() ? "" : ", the space of " + String.join(", ", staleCow) + " counted as free")
                    + (staleOld.isEmpty() ? "" : (staleCow.isEmpty() ? ", the space" : " and") + " of slot " + p.t.substring(1) + "'s old " + String.join(", ", staleOld)
                            + (staleCow.isEmpty() ? " counted as free" : "")) + oldTaken + shortOf(spec));
            return false;
        }
        return true;
    }

    /** For the user: how much is missing, and whether the choice of Google services is what does not fit. "" when the space is there and only in pieces. */
    private String shortOf(Lp.Spec spec) {
        long need = 0;
        for (long bytes : spec.fresh.values()) need += bytes;
        String said = "";
        try {
            long free = Lp.freeFor(p.head, spec);
            if (free < need) said = CheckText.needs(need, free);
            if (spec.fresh.remove(Google.PART) == null) return said;
            Lp.planInactive(p.head, spec);
            return said + CheckText.WITHOUT_GOOGLE;
        } catch (Lp.LpException e) {
            return said;
        }
    }

    /**
     * The install keeps the add-on image and a copy of what it overwrites in the /data of the trial, which has 8 GB of its own and is the user's
     * as well. A line only when that is too little: asked here, for a disk that fills up later stops an install that has begun. What an
     * earlier try left is written over, so its space counts, and an add-on that nobody wants any more goes at once.
     */
    private boolean workRoom() throws IOException {
        File work = new File(d.workDir()), image = new File(work, ADDON_IMAGE), backup = new File(work, "backup");
        if (p.gappsLayout == null) image.delete();
        long need = WORK_MARGIN + d.size(d.byName(Profile.VBMETA + p.t)) + p.head.length, there = d.workFree() + image.length();
        if (p.gappsLayout != null && !probe) need += p.gappsLayout.bytes();
        for (String c : p.copy) need += d.size(d.byName(c + p.t));
        File[] old = backup.listFiles();
        if (old != null) for (File f : old) there += f.length();
        if (there >= need) return true;
        add("data", Check.FAIL, "too little space in " + work + " for what the install keeps there" + CheckText.needs(need, there));
        return false;
    }

    private static final String ADDON_IMAGE = "gapps.img";
    /** for the files of a stock APEX, the report and the logs */
    private static final long WORK_MARGIN = 64 << 20;

    /**
     * the XGIMI set (vendors/xgimi/modules/lumen-fwcopy): what XGIMI's own update writes into the other slot, compared in
     * both slots; what differs is copied from the running slot after the user allowed it (2026-11-15), unless
     * slot t holds one whole other stock build of the same boot chain (SlotSet: then it stays, nothing written)
     */
    private boolean xgimiSet() throws IOException {
        FwModel fm = FwModel.of(p.model);
        if (fm == null) { add("slots", Check.FAIL, "no XGIMI set is known for " + p.model); return false; }
        p.fwSet = FwSet.of(fm, d.list(d.byName("")));
        if (!p.fwSet.names(Verdict.MISSING).isEmpty()) {
            add("slots", Check.FAIL, String.join(", ", p.fwSet.names(Verdict.MISSING)) + " exists in one slot only");
            return false;
        }
        List<String> differ = new ArrayList<>(), chain = new ArrayList<>();
        for (SlotMark mk : p.profile.marks) chain.add(mk.part);
        for (String n : p.fwSet.compared()) {
            // every compared partition goes into the report (size, sha256, first 4 KiB, format, build: SlotPart)
            SlotPart x = slotPart(n, p.s), y = slotPart(n, p.t);
            if (x.bytes != y.bytes) { add("slots", Check.FAIL, n + p.s + " and " + n + p.t + " differ in size"); return false; }
            if (p.fwSet.post(n) != null) continue;   // the first boot stage: planned from the running vendor's file (FwCopy)
            p.slotSha.put(n + p.s, x.sha256);
            p.slotSha.put(n + p.t, y.sha256);
            if (x.sha256.equals(y.sha256)) p.same.add(n);
            else differ.add(n);
        }
        FwCopy fc = new XgimiCopy(d, l).over(null, null);
        try {
            p.fw = fc.plan(p.fwSet, p.s, p.t, p.slotSha);
        } catch (IOException e) {
            add("slots", Check.FAIL, "the XGIMI set cannot be read: " + e.getMessage());
            return false;
        }
        // the first stage's own refusal waits for the slot-set rule below: an older chain kept whole keeps its first stage
        if (p.fw.setRefusal != null) { add("slots", Check.FAIL, p.fw.setRefusal); return false; }
        // ---- slot t holds another whole stock build (the older one a stock update left there): its boot chain may start
        // Lumen OS with the running vendor (SlotSet), never written. Not when slot t may hold a cut write: the boot record
        // marks it unbootable (a cut copy or update), or a partition of it starts with 4 KiB of zeros (the copy's fence)
        List<String> chainDiffer = new ArrayList<>(differ);
        chainDiffer.retainAll(chain);
        Misc.Slot other = p.bcab.slots[p.ti];
        boolean whole = (other.tries > 0 || other.successful == 1) && p.fw.fenced().isEmpty();
        String why = "";
        if (!chainDiffer.isEmpty() && whole) {
            SlotSet.Verdict v = SlotSet.judge(d, p.profile, p.model, p.stock, p.s, p.t, p.parts);
            if (v.running != null) p.kernels.put("boot" + p.s, v.running);
            if (v.other != null) p.kernels.put("boot" + p.t, v.other);
            if (v.refusal == null && !v.version.equals(p.stock)) {
                p.otherStock = v.version;
                List<String> leave = new ArrayList<>(differ);
                leave.removeAll(SlotSet.copies(p.profile, differ));
                // the first boot stage belongs to that chain: the stock update that wrote it into slot t wrote its first
                // stage too, so it stays with it (a chain copied from the running slot gets the running first stage)
                for (FwPlan.Part x : p.fw.parts) if (x.post != null && !x.same()) leave.add(x.name);
                try {
                    p.fw = fc.plan(p.fwSet, p.s, p.t, p.slotSha, leave);
                } catch (IOException e) {
                    add("slots", Check.FAIL, "the XGIMI set cannot be read: " + e.getMessage());
                    return false;
                }
                if (p.fw.refusal != null) { add("slots", Check.FAIL, p.fw.refusal); return false; }
                p.kept.addAll(leave);
                p.kept.removeAll(chainDiffer);
                add("slotset", Check.OK, "slot " + p.t.substring(1) + " holds stock " + v.version + ", the running stock is " + p.stock + " ("
                        + String.join(", ", chainDiffer) + " differ, " + v.seen + "): the same boot chain, so Lumen OS starts with slot "
                        + p.t.substring(1) + "'s own boot chain and the running vendor, none of it is written");
            } else why = "; slot " + p.t.substring(1) + " is not another whole stock build of this boot chain ("
                    + (v.refusal != null ? v.refusal : "the same stock version, other bytes") + "): copied from the running slot";
        } else if (!chainDiffer.isEmpty())
            why = "; slot " + p.t.substring(1) + (whole ? " has no marks of its build on this projector" : " may hold a cut write (" + other
                    + (p.fw.fenced().isEmpty() ? "" : ", unfinished: " + String.join(", ", p.fw.fenced())) + ")") + ": copied from the running slot";
        if (p.fw.refusal != null) { add("slots", Check.FAIL, p.fw.refusal); return false; }
        for (FwPlan.Part x : p.fw.parts) if (x.post != null && x.same()) p.same.add(x.name);
        p.copy.addAll(p.fw.copyNames());
        add("slots", Check.OK, "copied from stock after you allow it: " + (p.copy.isEmpty() ? "none" : String.join(", ", p.copy))
                + "; already the same: " + String.join(", ", p.same)
                + (p.kept.isEmpty() ? "" : "; kept as slot " + p.t.substring(1) + "'s own (its boot chain): " + String.join(", ", p.kept))
                + "; never copied: " + String.join(", ", p.fwSet.names(Verdict.LEFT_OUT)) + why);
        return true;
    }

    /** vbmeta of the target slot: the stock one with verification off; stock's own stays */
    private boolean vbmeta() throws IOException {
        String vs = d.byName(Profile.VBMETA + p.s), vt = d.byName(Profile.VBMETA + p.t);
        if (!d.exists(vs) || !d.exists(vt) || d.size(vs) != d.size(vt)) { add("vbmeta", Check.FAIL, "vbmeta" + p.s + " / vbmeta" + p.t + " missing or of different size"); return false; }
        try (Blk x = d.open(vs, false); Blk y = d.open(vt, false)) {
            byte[] stock = x.read(0, (int) d.size(vs));
            byte[] tgt = y.read(0, Avb.HEADER_SIZE);
            if (!Avb.isVbmeta(stock)) { add("vbmeta", Check.FAIL, "vbmeta" + p.s + " has no AVB header"); return false; }
            Avb.vbmeta(stock);
            p.vbmetaFlagsStock = Avb.flags(stock);
            p.vbmetaFlagsTarget = Avb.isVbmeta(tgt) ? Avb.flags(tgt) : -1;
            p.vbmetaNew = Avb.withFlags(stock, Avb.FLAG_HASHTREE_DISABLED | Avb.FLAG_VERIFICATION_DISABLED);
            p.vbmetaStockNew = p.vbmetaFlagsStock != Avb.flags(p.vbmetaNew) ? p.vbmetaNew : null;
        }
        // ---- the record of the stock system in slot s: where system_s starts in super with the sha256 of its first
        // 4096 bytes, and the sha256 of slot s's LP metadata header (an update to s rewrites that table and system_s,
        // so the record then no longer matches and slot s is no stock fallback any more)
        try {
            p.stockRecord = stockRecord();
        } catch (IOException e) {
            add("vbmeta", Check.FAIL, "system" + p.s + " of stock: " + e.getMessage());
            return false;
        }
        add("vbmeta", Check.OK, "vbmeta" + p.t + ": the stock vbmeta with verification off (flags " + Avb.flags(p.vbmetaNew)
                + "); vbmeta" + p.s + " of stock: flags " + p.vbmetaFlagsStock
                + ", flags 3 only after the slot switch (updates boot from slot " + p.s.substring(1) + "; stock starts with it)");
        return true;
    }

    /** codec and audio files from the stock slot */
    private boolean codecs() throws IOException {
        try {
            Blobs.Allow allow = Blobs.parse(new String(d.readFile(p.profile.allowList), StandardCharsets.UTF_8));
            if (p.rev.blobsSet != null && !p.rev.blobsSet.equals(allow.set)) {
                // quirk of the revision row: its stock files are the ones of another allow-list set
                add("blobs", Check.FAIL, "this image lists codec and audio files of set " + allow.set + "; " + p.model + " on stock " + p.stock
                        + " needs set " + p.rev.blobsSet);
                return false;
            }
            Map<String, byte[]> part = null;
            Lp.Partition bp = table.find(Profile.BLOBS + p.s);
            if (bp != null && !bp.extents.isEmpty() && d.exists(d.mapper(Profile.BLOBS + p.s))) {
                try (Blk b = d.open(d.mapper(Profile.BLOBS + p.s), false)) {
                    part = Blobs.untar(b.read(0, (int) Math.min(b.size(), 64L << 20)));
                }
            }
            p.blobs = Blobs.collect(allow, new StockFiles(d, l, p.s, table), part, p.stock);   // alt= copies only of this stock firmware
            p.blobs.extra = p.stockRecord;
            p.blobsImage = Blobs.image(p.blobs, p.profile.blobsSize);
            add("blobs", Check.OK, p.blobs.rels.size() + " codec and audio files from the stock slot, set " + allow.set);
        } catch (IOException e) {
            add("blobs", Check.FAIL, "codec and audio files: " + e.getMessage());
            return false;
        }
        return true;
    }

    /** the boot HAL and gsid answer, and the stock eye protection is on where the trial has to prove it */
    private boolean services() throws IOException {
        p.halKind = d.hal().kind();
        if ("none".equals(p.halKind)) add("hal", Check.FAIL, "no boot HAL client (needs " + p.profile.hal + ")");
        else if (!p.halKind.equals(p.profile.hal)) add("hal", Check.FAIL, "boot HAL " + p.halKind + ", this projector needs " + p.profile.hal);
        else add("hal", Check.OK, "boot HAL " + p.halKind);
        Device.Result gs = d.gsiTool("status");
        add("gsi", gs.rc == 0 ? Check.OK : Check.WARN, gs.rc == 0 ? "gsid answers (" + firstLine(gs.out) + ")" : "gsi_tool status failed (" + gs.rc + "): the DSU is removed by the data wipe anyway");

        if (p.profile.eyeSwitch) {
            // the stock eye-protection switch must be on, in any of its modes (follow or be at ease):
            // the trial then proves the vendor's human detection runs under Lumen on this unit before the stock half is
            // left. The vendor keeps the switch (62, Env HumanDetect_OnOff) for every system; org.lumen.x50.projector
            // copies every 62 read into sys.lumen.eye (EyeSequences.eyeSwitch), also right after the quick menu changed it
            String eye = d.prop(Engine.EYE_PROP);
            if ("1".equals(eye)) add("eye", Check.OK, "eye protection (stock switch) is on");
            else add("eye", Check.FAIL, "eye protection is " + ("0".equals(eye) ? "off" : "not known yet (" + Engine.EYE_PROP + " unset)")
                    + ": turn it on with the gear key > Eye protection (any mode), then check again");
        }
        return true;
    }

    /**
     * the add-on image of Google services: the downloaded zip checked against the image's allow-list, the image built in the
     * DSU's /data (read-only for the projector; its sha256 goes into the plan id)
     */
    private boolean addOn() throws IOException {
        if (p.gappsLayout != null && probe) add("google", Check.INFO, "Google services: yes (the add-on is built at check time, not in a probe)");
        else if (p.gappsLayout != null && p.ok()) {
            Google.Zip z = p.googleOffer.zip;
            File zf = d.file(Google.zipPath(z));
            String bad = Google.checkZip(zf, z);
            if (bad != null) { add("google", Check.FAIL, bad); return false; }
            File img = new File(d.workDir(), ADDON_IMAGE);
            try (ZipFile zip = new ZipFile(zf)) {
                p.gappsSha = Erofs.build(p.gappsLayout, member -> {
                    ZipEntry e = zip.getEntry(member);
                    return e == null ? null : zip.getInputStream(e);
                }, img, null);
                p.gappsFile = img;
            } catch (IOException e) {
                add("google", Check.FAIL, "Google services: " + e.getMessage());
                return false;
            }
            add("google", Check.OK, "Google services: yes, " + z.files.size() + " files of " + z.name + " checked, add-on "
                    + Bin.mib(p.gappsLayout.bytes()) + " MiB; updates keep it");
        } else if (p.gappsLayout == null) {
            add("google", Check.OK, p.googleOffer.kind == GoogleKind.BUILT_IN ? "Google services: inside this image"
                    : "Google services: no" + (p.googleOffer.canChoose() ? " (can be chosen)" : ""));
        }
        return true;
    }

    /**
     * The record of the stock system kept in slot s, for lumen_ota.sh stock_record on the installed system. That
     * system's own LP table (slot t, written here like libsnapshot writes a target table) names only _t partitions, so
     * system_s is not mapped there and the gate reads super itself. Three lines:
     * "stock_slot=_s",
     * "stock_system=<first sector of system_s in super>:<sha256 of the 4096 bytes there>",
     * "stock_table=<byte offset of slot s's primary LP metadata>:<sha256 of its first 80 bytes>" (magic, versions,
     * header size, header checksum, tables size, tables checksum: any rewrite of slot s's table changes them, and an
     * update to slot s writes that table first). A sector, not a byte offset: the device shell (mksh) computes in 32
     * bits and super is larger than 2 GiB.
     */
    private String stockRecord() throws IOException {
        Lp.Partition sp = table.find(Profile.SYSTEM + p.s);
        if (sp == null || sp.extents.isEmpty()) throw new IOException("not in the partition table");
        Lp.Extent first = sp.extents.get(0);
        if (first.targetType != 0 || first.targetSource != 0 || first.numSectors < 8) throw new IOException("first extent is no linear extent of 4096 bytes");
        long tab;
        try {
            tab = Lp.slotOffsets(Lp.geometry(p.head), p.si)[0];
        } catch (Lp.LpException e) {
            throw new IOException(e.getMessage());
        }
        if (tab + 80 > p.head.length || Bin.u32le(p.head, (int) tab) != Lp.HEADER_MAGIC)
            throw new IOException("no LP metadata header of slot " + p.s.substring(1) + " at " + tab);
        byte[] hdr = Arrays.copyOfRange(p.head, (int) tab, (int) tab + 80);
        byte[] head;
        try (Blk b = d.open(d.byName("super"), false)) {
            head = b.read(first.targetData * 512L, 4096);
        }
        return "stock_slot=" + p.s + "\nstock_system=" + first.targetData + ":" + Bin.hex(Bin.sha256(head))
                + "\nstock_table=" + tab + ":" + Bin.hex(Bin.sha256(hdr)) + "\n";
    }

    /** one static partition of one slot, read once and identified, kept in the plan for the report */
    private SlotPart slotPart(String n, String slot) throws IOException {
        SlotPart sp = SlotPart.of(d, p.profile, p.model, n, slot);
        p.parts.put(sp.name(), sp);
        return sp;
    }

    /** a metadata copy of super's head, or null when it does not parse (an empty or never-written copy) */
    private static Lp.Metadata slotOrNull(byte[] head, int slot, boolean backup) {
        try {
            return Lp.readSlot(head, slot, backup);
        } catch (Lp.LpException e) {
            return null;
        }
    }

    private static String firstLine(String s) {
        String t = s.trim();
        int k = t.indexOf('\n');
        return k < 0 ? t : t.substring(0, k);
    }
}
