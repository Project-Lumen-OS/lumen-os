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

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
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
                info("power", "keep the projector plugged in and do not switch it off until Lumen OS has started");
                info("stick", "have the XGIMI restore USB stick for this model ready (the way back if anything fails)");
                info("erase", "ALL data on the projector is erased on the next start (stock apps, accounts, settings, files)");
            }
        } catch (Exception e) {
            fail("internal", e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            d.unmountAll();
        }
        if (p.ok() && !probe) p.id = p.planId();
        return p;
    }

    private boolean steps() throws IOException {
        if (!projector() || !vendor() || !trial()) return false;
        return p.profile.spare == null ? otherHalf() : new SpareCheck(d, this, p).run();
    }

    private boolean otherHalf() throws IOException {
        return slots() && bootRecord() && stockUpdate() && runningTable() && leftovers() && runningImage() && google()
                && room() && xgimiSet() && vbmeta() && codecs() && services() && workRoom() && addOn();
    }

    private void add(String id, int level, String text) { p.checks.add(new Check(id, level, text)); }

    void ok(String id, String text) { add(id, Check.OK, text); }

    private void warn(String id, String text) { add(id, Check.WARN, text); }

    private void info(String id, String text) { add(id, Check.INFO, text); }

    /** false, for a step that ends the check with it */
    boolean fail(String id, String text) {
        add(id, Check.FAIL, text);
        return false;
    }

    /** which projector this is, by its model code and its exact stock version, and whether it may take Lumen OS */
    private boolean projector() {
        p.model = Engine.model(d);
        p.serial = d.prop("ro.serialno");
        if (p.model.isEmpty()) return fail("model", "the projector model is unknown (no ro.boot.xgimi.modelname)");
        p.profile = Profile.of(p.model);
        if (p.profile == null) return fail("model", "projector " + p.model + " is not supported by this installer");
        p.stock = Revisions.stockVersion(d);
        p.rev = Revisions.lookup(p.profile.id, p.model, p.stock);
        if (p.rev == null) return fail("model", "projector " + p.model + " is not in the support table of the " + p.profile.name);
        ok("model", p.rev.label + " (" + p.model + ")");
        String who = p.model + " on stock " + (p.stock.isEmpty() ? "of unknown version" : p.stock);
        switch (p.rev.verdict) {
            case LIVE -> ok("revision", who + ": cleared for the install from a DSU try");
            case DRY -> info("revision", who + ": " + p.rev.note);
            case REFUSE -> { return fail("revision", who + ": " + p.rev.note); }
        }
        return true;
    }

    /** the stock vendor is the one of that model: its product name and its own config folder */
    private boolean vendor() {
        String said = p.profile.productProp(), product = d.prop(said);
        if (product.isEmpty()) warn("product", said + " is empty: the stock product of the " + p.model + " is not cross-checked");
        else if (product.equals(p.rev.product)) ok("product", "stock product " + product);
        else return fail("product", p.model + " on stock " + p.stock + " reports product " + product + ", expected " + p.rev.product + ": a cross-flashed or unknown unit");
        String config = Profile.XGIMICONFIG + "/" + p.model + "/system.ini";
        if (d.exists(config)) ok("config", "the stock vendor has the config folder of the " + p.model);
        else if (!d.exists(Profile.XGIMICONFIG)) warn("config", Profile.XGIMICONFIG + " is not readable: the model's stock config is not cross-checked");
        else return fail("config", "the stock vendor has no config folder for the " + p.model + " (" + config + "): firmware of another model");
        return true;
    }

    /** Lumen OS runs as a DSU try, made for this projector, on an unlocked one */
    private boolean trial() {
        if ("0".equals(d.prop("ro.lumen.dsu_install"))) fail("switch", "turned off in this image (ro.lumen.dsu_install=0)");
        String dsuSlot = d.prop("ro.gsid.dsu_slot");
        if ("1".equals(d.prop("ro.gsid.image_running"))) ok("dsu", "Lumen OS runs as a DSU try" + (dsuSlot.isEmpty() ? "" : " (" + dsuSlot + ")"));
        else if (probe) warn("dsu", "probe only: Lumen OS is not running as a DSU try (read-only checks, no plan)");
        else return fail("dsu", "Lumen OS is not running as a DSU try: nothing to install from");
        String mismatch = p.profile.imageMismatch(d);
        if (mismatch == null) ok("image", "the running image is Lumen OS for this projector");
        else fail("image", mismatch);
        String boot = d.prop("ro.boot.verifiedbootstate");
        if ("orange".equals(boot)) ok("orange", "boot state orange");
        else fail("orange", "boot state " + boot + ": only an unlocked (orange) projector can take Lumen OS");
        return true;
    }

    private boolean slots() {
        p.s = d.prop("ro.boot.slot_suffix");
        if (!"_a".equals(p.s) && !"_b".equals(p.s)) return fail("ab", "not an A/B projector (slot suffix '" + p.s + "')");
        p.si = "_a".equals(p.s) ? 0 : 1;
        p.ti = 1 - p.si;
        p.t = p.si == 0 ? "_b" : "_a";
        boolean dynamic = "true".equals(d.prop("ro.boot.dynamic_partitions")), virtual = "true".equals(d.prop("ro.virtual_ab.enabled"));
        String where = "stock runs in slot " + p.stockSlot() + ", Lumen OS goes to slot " + p.newSlot();
        if (!dynamic || !virtual) return fail("ab", where + " (dynamic partitions " + dynamic + ", virtual A/B " + virtual + ")");
        ok("ab", where);
        return true;
    }

    /** misc: the A/B block, the stock slot must be a good fallback; the boot HAL's merge status */
    private boolean bootRecord() throws IOException {
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.bcab = Misc.decode(misc.read(Misc.BCAB_OFFSET, Misc.BCAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            return fail("misc", "cannot read the A/B block in misc: " + e.getMessage());
        }
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.vab = Misc.decodeVab(misc.read(Misc.VAB_OFFSET, Misc.VAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            return fail("misc", "cannot read the boot HAL's merge status in misc: " + e.getMessage() + ", so whether an XGIMI update is in use cannot be told");
        }
        if (p.bcab.nbSlot != 2) return fail("misc", "A/B block names " + p.bcab.nbSlot + " slots");
        Misc.Slot cur = p.bcab.slots[p.si];
        // MBOOT selects slots with U-Boot's android_ab (its strings "ANDROID: Attempting slot %c, tries remaining %d",
        // slot_suffix stored without '_' = the pre-2023 code): a slot with tries_remaining 0 or verity_corrupted is
        // skipped there even when it is marked successful. The stock slot is the fallback only if MBOOT can pick it.
        if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0 || cur.verityCorrupted != 0)
            fail("misc", "the stock slot " + p.stockSlot() + " is not a good fallback (" + cur + ")");
        else ok("misc", "A/B block: " + p.bcab.describe() + "; boot HAL merge status " + p.vab.describe(p.si));
        return true;
    }

    /** no update pending or merging (/metadata/ota is shared with stock, read like libsnapshot: Snapshots) */
    private boolean stockUpdate() throws IOException {
        p.update = Snapshots.read(d, p.vab.status(p.si));
        if (p.update.unreadable != null) return fail("ota", "cannot read what an XGIMI update left: " + p.update.unreadable);
        if (p.update.pending()) fail("ota", "an XGIMI update is still pending or merging (" + p.update + "): finish it on stock first");
        else if (p.update.state == UpdateState.INITIATED)
            warn("ota", "no update pending, an XGIMI update for slot " + p.newSlot() + " was being prepared (" + p.update + "): installing replaces it");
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
            return fail("super", "cannot read the LP metadata of super: " + e.getMessage());
        }
        try {
            table = Lp.readSlot(p.head, p.si, false);
        } catch (Lp.LpException e) {
            return fail("super", "the running table does not parse: " + e.getMessage());
        }
        Lp.Partition ss = table.find("system" + p.s);
        if (ss == null || ss.extents.isEmpty()) return fail("stock", "the stock slot has no system" + p.s + " in its table");
        return true;
    }

    /** what earlier updates of the stock left in the two tables: whether its space is free, and what of it the install ends */
    private boolean leftovers() throws IOException {
        List<Lp.Partition> cow = Snapshots.cowOf(table);
        if (!(cow.isEmpty() ? oldTable() : stockTable(cow))) return false;
        p.ending.addAll(Snapshots.ending(d, p.update));
        return true;
    }

    /**
     * -cow entries in the stock table: the working copies of an update still being finished, or the leftovers of
     * a finished one (libsnapshot drops them only when the next update starts). Still in use: wait on stock. Proven
     * stale (Snapshots.clearable, every condition libsnapshot and update_engine rely on): cleared like Android does
     * when the next update is prepared, in the new table of slot t only; the stock table is never written. Else no
     * plan, as before.
     */
    private boolean stockTable(List<Lp.Partition> cow) {
        if (p.update.pending()) return false;   // the ota line says it already
        Snapshots.leftovers(d, p.update, cow);
        List<String> names = cow.stream().map(c -> c.name).toList();
        if (p.update.pending())
            return fail("ota", "the stock table has " + String.join(", ", names) + " and the XGIMI update still uses them (" + p.update + "): finish it on stock first");
        String left = "an earlier XGIMI update left " + String.join(", ", names) + " (" + Bin.mib(cow.stream().mapToLong(Lp.Partition::bytes).sum()) + " MiB of super)";
        String why = whyNotCleared();
        if (why != null)
            return fail("leftover", left + " in the stock table, nothing is pending (" + p.update + "), but they cannot be cleared safely: " + why + ". Waiting does not help");
        staleCow.addAll(names);
        staleOld.addAll(oldCopies());
        info("leftover", left + ", finished and unused (" + p.update + "): the install leaves them out of slot " + p.newSlot() + "'s new table and uses their space, as Android does when"
                + " the next update starts; the stock table stays as it is"
                + (staleOld.isEmpty() ? "" : "; slot " + p.newSlot() + "'s old table holds " + String.join(", ", staleOld) + " of an earlier update, its space counts as free too"));
        return true;
    }

    private String whyNotCleared() {
        try {
            return Snapshots.clearable(d, p.update, table, Lp.readSlot(p.head, p.si, true), p.s, p.t);
        } catch (Lp.LpException e) {
            return "the backup copy of the running table does not parse: " + e.getMessage();
        } catch (IOException e) {
            return e.getMessage();
        }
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
        if (doubt != null && begun)
            return fail("leftover", "an XGIMI update for slot " + p.newSlot() + " was begun (" + p.update + "), but it cannot be ended safely: " + doubt);
        if (doubt != null) oldTaken = "; the space of " + String.join(", ", old) + " in slot " + p.newSlot() + "'s old table stays taken: " + doubt;
        else staleOld.addAll(old);
        if (staleOld.isEmpty()) ok("leftover", "no leftovers of an earlier XGIMI update in the stock table");
        else info("leftover", "an XGIMI update for slot " + p.newSlot() + " that never started left " + String.join(", ", staleOld) + " in that slot's old table ("
                + p.update + "): the install replaces that table and uses their space, as Android does when the next update starts");
        return true;
    }

    private Set<String> oldCopies() { return Snapshots.staleOld(d, Lp.slotOrNull(p.head, p.ti, false), Lp.slotOrNull(p.head, p.ti, true)); }

    /** the running image: the dm device under / (DSU: system_gsi, maybe below a -verity device) */
    boolean runningImage() throws IOException {
        List<String> stack = d.dmStackOf("/");
        if (stack.isEmpty()) stack = d.dmStackOf("/system");
        String base = stack.isEmpty() ? null : stack.get(stack.size() - 1);
        if (base == null || !base.startsWith("system")) return fail("source", "cannot find the device of the running system (" + stack + ")");
        p.sourcePath = d.mapper(base);
        p.sourceBytes = d.size(p.sourcePath);
        try (Blk src = d.open(p.sourcePath, false)) {
            p.footer = Avb.footer(src);
            if (p.footer != null) {
                Avb.VbMeta v = Avb.footerVbmeta(src, p.footer);
                for (Avb.Hashtree h : v.hashtrees) if ("system".equals(h.partition)) p.hashtree = h;
            }
        }
        if (p.sourceBytes <= 0 || p.sourceBytes % 4096 != 0) return fail("source", "odd size of the running image: " + p.sourceBytes);
        if (p.hashtree != null) ok("source", "running image " + base + ", " + Bin.mib(p.sourceBytes) + " MiB, AVB hash tree to check it against");
        else warn("source", "running image " + base + ", " + Bin.mib(p.sourceBytes) + " MiB, no AVB hash tree: the copy is checked by sha256 only");
        return true;
    }

    /**
     * Google services: the user's choice (sys.lumen.dsu.google, set by the app) against what this trial offers;
     * yes on a no-Google image = a fresh lumen_gapps_addon_t next to system_t (Google.java), its size known from the list
     */
    private boolean google() throws IOException {
        p.googleOffer = Google.offer(d);
        p.google = Google.decide(p.googleOffer, d.prop(Google.PROP));
        if (p.google.refusal != null) return fail("google", p.google.refusal);
        if (p.google.on && p.googleOffer.kind == GoogleKind.ADDON) {
            try {
                p.gappsLayout = Erofs.layout(Google.items(p.googleOffer.zip));
            } catch (IOException e) {
                return fail("google", "Google services: " + e.getMessage());
            }
        }
        String chan = d.prop("ro.lumen.ota.manifest_url");   // the image's update channel
        if (Google.channel(chan, p.googleOffer, p.google.on) == null && !chan.isEmpty()) {
            return fail("google", "no update channel for Google services " + p.google.word() + " on this image (" + chan + ")");
        }
        return true;
    }

    /** free space in super and the plan of the new table */
    private boolean room() {
        LpPlan.Spec spec = new LpPlan.Spec();
        spec.sourceSuffix = p.s; spec.targetSuffix = p.t;
        spec.fresh.put(Profile.SYSTEM, p.sourceBytes);
        spec.fresh.put(Profile.BLOBS, (long) p.profile.blobsSize);
        spec.share.addAll(p.profile.share);
        spec.drop.addAll(p.profile.drop);
        spec.staleCow.addAll(staleCow);
        spec.staleOld.addAll(staleOld);
        if (p.gappsLayout != null) {
            spec.drop.remove(Google.PART);   // a Lumen source slot's own add-on is replaced by the fresh one
            spec.fresh.put(Google.PART, p.gappsLayout.bytes());
        }
        try {
            p.lp = LpPlan.of(p.head, spec);
        } catch (Lp.LpException e) {
            return fail("super", "no plan for slot " + p.newSlot() + ": " + e.getMessage() + "; Lumen OS needs system " + Bin.mib(p.sourceBytes) + " MiB + "
                    + Profile.BLOBS + " " + Bin.mib(p.profile.blobsSize) + " MiB"
                    + (p.gappsLayout == null ? "" : " + Google services " + Bin.mib(p.gappsLayout.bytes()) + " MiB") + countedAsFree() + oldTaken + shortOf(spec));
        }
        List<String> left = p.lp.cleared.isEmpty() ? p.lp.ignoredOld : p.lp.cleared;
        long takes = p.lp.placed.get(Profile.SYSTEM + p.t).bytes() + p.profile.blobsSize + (p.gappsLayout == null ? 0 : p.gappsLayout.bytes());
        ok("super", "room in super: " + Bin.mib(p.lp.freeBytesBefore) + " MiB free"
                + (left.isEmpty() ? "" : " (" + Bin.mib(p.lp.freeBytesKept) + " MiB without the space of " + String.join(", ", left) + ")")
                + ", Lumen OS takes " + Bin.mib(takes) + " MiB"
                + (p.gappsLayout == null ? "" : " with Google services (" + Bin.mib(p.gappsLayout.bytes()) + " MiB)")
                + (p.lp.reusedOld.isEmpty() ? "" : ", in the space of slot " + p.newSlot() + "'s old " + String.join(", ", p.lp.reusedOld) + " (only that slot's table named it)")
                + "; stock system" + p.s + " stays where it is");
        return true;
    }

    /** for the report of a refusal: which leftovers were not in the way */
    private String countedAsFree() {
        String old = " of slot " + p.newSlot() + "'s old " + String.join(", ", staleOld);
        if (staleCow.isEmpty()) return staleOld.isEmpty() ? "" : ", the space" + old + " counted as free";
        return ", the space of " + String.join(", ", staleCow) + " counted as free" + (staleOld.isEmpty() ? "" : " and" + old);
    }

    /** For the user: how much is missing, and whether the choice of Google services is what does not fit. "" when the space is there and only in pieces. */
    private String shortOf(LpPlan.Spec spec) {
        long need = spec.fresh.values().stream().mapToLong(Long::longValue).sum();
        String said = "";
        try {
            long free = LpPlan.freeFor(p.head, spec);
            if (free < need) said = CheckText.needs(need, free);
            if (spec.fresh.remove(Google.PART) == null) return said;
            LpPlan.of(p.head, spec);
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
        return fail("data", "too little space in " + work + " for what the install keeps there" + CheckText.needs(need, there));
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
        List<String> differ = new ArrayList<>();
        if (!compareSlots(differ) || !planCopy(List.of())) return false;
        // the first stage's own refusal waits for the slot-set rule below: an older chain kept whole keeps its first stage
        if (p.fw.setRefusal != null) return fail("slots", p.fw.setRefusal);
        String copied = "";
        if (differ.stream().anyMatch(p.profile::isMarked)) {
            String why = cutWrite();
            if (why == null) {
                SlotSet.Verdict other = SlotSet.judge(d, p.profile, p.model, p.stock, p.s, p.t, p.parts);
                if (other.running != null) p.kernels.put("boot" + p.s, other.running);
                if (other.other != null) p.kernels.put("boot" + p.t, other.other);
                if (other.refusal != null) why = "is not another whole stock build of this boot chain (" + other.refusal + ")";
                else if (other.version.equals(p.stock)) why = "is not another whole stock build of this boot chain (the same stock version, other bytes)";
                else if (!keepOtherStock(other, differ)) return false;
            }
            if (why != null) copied = "; slot " + p.newSlot() + " " + why + ": copied from the running slot";
        }
        if (p.fw.refusal != null) return fail("slots", p.fw.refusal);
        for (FwPlan.Part x : p.fw.parts) if (x.post != null && x.same()) p.same.add(x.name);
        p.copy.addAll(p.fw.copyNames());
        ok("slots", "copied from stock after you allow it: " + (p.copy.isEmpty() ? "none" : String.join(", ", p.copy))
                + "; already the same: " + String.join(", ", p.same)
                + (p.kept.isEmpty() ? "" : "; kept as slot " + p.newSlot() + "'s own (its boot chain): " + String.join(", ", p.kept))
                + "; never copied: " + String.join(", ", p.fwSet.names(Verdict.LEFT_OUT)) + copied);
        return true;
    }

    /** every partition of the set in both slots, into the report too (size, sha256, first 4 KiB, format, build: SlotPart); {@code differ} gets those with other bytes */
    private boolean compareSlots(List<String> differ) throws IOException {
        FwModel model = FwModel.of(p.model);
        if (model == null) return fail("slots", "no XGIMI set is known for " + p.model);
        p.fwSet = FwSet.of(model, d.list(d.byName("")));
        List<String> missing = p.fwSet.names(Verdict.MISSING);
        if (!missing.isEmpty()) return fail("slots", String.join(", ", missing) + " exists in one slot only");
        for (String n : p.fwSet.compared()) {
            SlotPart x = slotPart(n, p.s), y = slotPart(n, p.t);
            if (x.bytes != y.bytes) return fail("slots", n + p.s + " and " + n + p.t + " differ in size");
            if (p.fwSet.post(n) != null) continue;   // the first boot stage: planned from the running vendor's file (FwCopy)
            p.slotSha.put(n + p.s, x.sha256);
            p.slotSha.put(n + p.t, y.sha256);
            (x.sha256.equals(y.sha256) ? p.same : differ).add(n);
        }
        return true;
    }

    /** one static partition of one slot, read once and identified, kept in the plan for the report */
    private SlotPart slotPart(String n, String slot) throws IOException {
        SlotPart sp = SlotPart.of(d, p.profile, p.model, n, slot);
        p.parts.put(sp.name(), sp);
        return sp;
    }

    /** the copy of what differs, without the partitions that slot t keeps */
    private boolean planCopy(List<String> leave) {
        try {
            p.fw = new XgimiCopy(d, l).over(null).plan(p.fwSet, p.s, p.t, p.slotSha, leave);
            return true;
        } catch (IOException e) {
            return fail("slots", "the XGIMI set cannot be read: " + e.getMessage());
        }
    }

    /**
     * Why slot t may hold a cut write, null when it does not: the boot record marks it unbootable (a cut copy or update), or a
     * partition of it starts with 4 KiB of zeros (the copy's fence).
     */
    private String cutWrite() {
        Misc.Slot other = p.bcab.slots[p.ti];
        List<String> unfinished = p.fw.fenced();
        if ((other.tries > 0 || other.successful == 1) && unfinished.isEmpty()) return null;
        return "may hold a cut write (" + other + (unfinished.isEmpty() ? "" : ", unfinished: " + String.join(", ", unfinished)) + ")";
    }

    /**
     * Slot t holds another whole stock build (the older one a stock update left there): its boot chain may start Lumen OS with the running
     * vendor (SlotSet) and is never written. Only what belongs to the running vendor (Profile.vendorPaired) is copied. The first boot stage
     * stays with that chain: the stock update that wrote it into slot t wrote its first stage too (a chain copied from the running slot
     * gets the running first stage).
     */
    private boolean keepOtherStock(SlotSet.Verdict other, List<String> differ) {
        List<String> leave = new ArrayList<>(differ);
        leave.removeAll(p.profile.vendorPaired);
        for (FwPlan.Part x : p.fw.parts) if (x.post != null && !x.same()) leave.add(x.name);
        if (!planCopy(leave)) return false;
        if (p.fw.refusal != null) return fail("slots", p.fw.refusal);
        p.otherStock = other.version;
        for (String n : leave) if (!p.profile.isMarked(n)) p.kept.add(n);
        ok("slotset", "slot " + p.newSlot() + " holds stock " + other.version + ", the running stock is " + p.stock + " ("
                + String.join(", ", differ.stream().filter(p.profile::isMarked).toList()) + " differ, " + other.seen + "): the same boot chain, so Lumen OS starts with slot "
                + p.newSlot() + "'s own boot chain and the running vendor, none of it is written");
        return true;
    }

    /** vbmeta of the target slot: the stock one with verification off; stock's own stays */
    private boolean vbmeta() throws IOException {
        String vs = d.byName(Profile.VBMETA + p.s), vt = d.byName(Profile.VBMETA + p.t);
        if (!d.exists(vs) || !d.exists(vt) || d.size(vs) != d.size(vt)) return fail("vbmeta", "vbmeta" + p.s + " / vbmeta" + p.t + " missing or of different size");
        try (Blk x = d.open(vs, false); Blk y = d.open(vt, false)) {
            byte[] stock = x.read(0, (int) d.size(vs));
            byte[] tgt = y.read(0, Avb.HEADER_SIZE);
            if (!Avb.isVbmeta(stock)) return fail("vbmeta", "vbmeta" + p.s + " has no AVB header");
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
            return fail("vbmeta", "system" + p.s + " of stock: " + e.getMessage());
        }
        ok("vbmeta", "vbmeta" + p.t + ": the stock vbmeta with verification off (flags " + Avb.flags(p.vbmetaNew)
                + "); vbmeta" + p.s + " of stock: flags " + p.vbmetaFlagsStock
                + ", flags 3 only after the slot switch (updates boot from slot " + p.stockSlot() + "; stock starts with it)");
        return true;
    }

    /** codec and audio files from the stock slot */
    private boolean codecs() throws IOException {
        try {
            Blobs.Allow allow = Blobs.parse(new String(d.readFile(p.profile.allowList), StandardCharsets.UTF_8));
            if (p.rev.blobsSet != null && !p.rev.blobsSet.equals(allow.set)) {
                // quirk of the revision row: its stock files are the ones of another allow-list set
                return fail("blobs", "this image lists codec and audio files of set " + allow.set + "; " + p.model + " on stock " + p.stock
                        + " needs set " + p.rev.blobsSet);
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
            ok("blobs", p.blobs.rels.size() + " codec and audio files from the stock slot, set " + allow.set);
        } catch (IOException e) {
            return fail("blobs", "codec and audio files: " + e.getMessage());
        }
        return true;
    }

    boolean gsid() {
        Device.Result gs = d.gsiTool("status");
        add("gsi", gs.rc == 0 ? Check.OK : Check.WARN, gs.rc == 0 ? "gsid answers (" + firstLine(gs.out) + ")" : "gsi_tool status failed (" + gs.rc + "): the DSU is removed by the data wipe anyway");
        return true;
    }

    /** the boot HAL and gsid answer, and the stock eye protection is on where the trial has to prove it */
    private boolean services() throws IOException {
        p.halKind = d.hal().kind();
        if ("none".equals(p.halKind)) fail("hal", "no boot HAL client (needs " + p.profile.hal + ")");
        else if (!p.halKind.equals(p.profile.hal)) fail("hal", "boot HAL " + p.halKind + ", this projector needs " + p.profile.hal);
        else ok("hal", "boot HAL " + p.halKind);
        gsid();

        if (p.profile.eyeSwitch) {
            // the stock eye-protection switch must be on, in any of its modes (follow or be at ease):
            // the trial then proves the vendor's human detection runs under Lumen on this unit before the stock half is
            // left. The vendor keeps the switch (62, Env HumanDetect_OnOff) for every system; org.lumen.x50.projector
            // copies every 62 read into sys.lumen.eye (EyeSequences.eyeSwitch), also right after the quick menu changed it
            String eye = d.prop(Engine.EYE_PROP);
            if ("1".equals(eye)) ok("eye", "eye protection (stock switch) is on");
            else fail("eye", "eye protection is " + ("0".equals(eye) ? "off" : "not known yet (" + Engine.EYE_PROP + " unset)")
                    + ": turn it on with the gear key > Eye protection (any mode), then check again");
        }
        return true;
    }

    /**
     * the add-on image of Google services: the downloaded zip checked against the image's allow-list, the image built in the
     * DSU's /data (read-only for the projector; its sha256 goes into the plan id)
     */
    private boolean addOn() throws IOException {
        if (p.gappsLayout != null && probe) info("google", "Google services: yes (the add-on is built at check time, not in a probe)");
        else if (p.gappsLayout != null && p.ok()) {
            Google.Zip z = p.googleOffer.zip;
            File zf = d.file(Google.zipPath(z));
            String bad = Google.checkZip(zf, z);
            if (bad != null) return fail("google", bad);
            File img = new File(d.workDir(), ADDON_IMAGE);
            try (ZipFile zip = new ZipFile(zf)) {
                p.gappsSha = Erofs.build(p.gappsLayout, member -> {
                    ZipEntry e = zip.getEntry(member);
                    return e == null ? null : zip.getInputStream(e);
                }, img, null);
                p.gappsFile = img;
            } catch (IOException e) {
                return fail("google", "Google services: " + e.getMessage());
            }
            ok("google", "Google services: yes, " + z.files.size() + " files of " + z.name + " checked, add-on "
                    + Bin.mib(p.gappsLayout.bytes()) + " MiB; updates keep it");
        } else if (p.gappsLayout == null) {
            ok("google", p.googleOffer.kind == GoogleKind.BUILT_IN ? "Google services: inside this image"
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
            throw new IOException("no LP metadata header of slot " + p.stockSlot() + " at " + tab);
        byte[] hdr = Arrays.copyOfRange(p.head, (int) tab, (int) tab + 80);
        byte[] head;
        try (Blk b = d.open(d.byName("super"), false)) {
            head = b.read(first.targetData * 512L, 4096);
        }
        return "stock_slot=" + p.s + "\nstock_system=" + first.targetData + ":" + Bin.hex(Bin.sha256(head))
                + "\nstock_table=" + tab + ":" + Bin.hex(Bin.sha256(hdr)) + "\n";
    }

    private static String firstLine(String s) {
        String t = s.trim();
        int k = t.indexOf('\n');
        return k < 0 ? t : t.substring(0, k);
    }
}
