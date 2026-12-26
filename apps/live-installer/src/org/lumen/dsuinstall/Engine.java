// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.nio.file.Files;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.privacy.Choice;
import org.lumen.fwcopy.Blocks;
import org.lumen.fwcopy.BootAreas;
import org.lumen.fwcopy.FwCopy;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwResult;
import org.lumen.fwcopy.FwSet;
import org.lumen.fwcopy.Halves;
import org.lumen.fwcopy.Journal;
import org.lumen.fwcopy.Mode;
import org.lumen.snapshot.UpdateState;

/**
 * Install Lumen OS from a DSU try into the INACTIVE A/B slot, without a computer. Lumen runs as the DSU on top of
 * the projector's stock system (ro.gsid.image_running=1); the stock slot s stays as it is and remains the fallback.
 *
 * <p>{@link #check} is read-only (it mounts stock partitions read-only to read the codec files, and unmounts them)
 * and returns a {@link Plan} with every check and a plan id. {@link #install} runs that plan only when the caller
 * passes the same plan id (the one the user saw and confirmed) and re-checks everything first. Order of the writes,
 * all on the target slot t, each read back:
 * <ol>
 * <li>slot t is marked unbootable through the boot HAL (a half-written t is never tried by MBOOT),</li>
 * <li>an update of the stock that was begun for slot t and never applied is ended, as Android does it before the next one,</li>
 * <li>backups of what is overwritten go to the DSU's own /data (for a retry; they are lost with the wipe),</li>
 * <li>the XGIMI set (apps/core/lumen-fwcopy: what XGIMI's own update writes into the other slot) is copied s -> t
 *     where it differs, unchanged, after the user allowed it (2026-11-15; each source read twice, read back),</li>
 * <li>vbmeta_t = vbmeta_s with flags |= 3 (verification off on the target slot only; stock keeps its own),</li>
 * <li>system_t = the running DSU image (with its AVB footer), written through a dm-linear device over the planned
 *     free extent of super, after the image was checked against its own hash tree,</li>
 * <li>lumen_blobs_t = the codec / audio files read from the stock slot, checked against the image's allow-list,</li>
 * <li>LP metadata slot t (primary + backup copy) points at them; read back and re-mapped through the new table,</li>
 * <li>the data wipe request (BCB "boot-recovery --wipe_data") in misc,</li>
 * <li>slot t active through the boot HAL (A/B tries stay: t fails its tries -> MBOOT goes back to stock),</li>
 * <li>vbmeta_s = the same stock vbmeta with flags 3, after the switch read back (every model's image has an updater
 *     whose updates go to the stock slot),</li>
 * <li>the DSU is wiped (gsi_tool wipe; the recovery wipe of /data and /metadata removes it anyway).</li>
 * </ol>
 * Then the user restarts (reboot,recovery): the stock recovery of the shared boot image wipes /data, the projector
 * starts Lumen OS from slot t and its setup.
 */
public final class Engine {
    public interface Listener {
        void step(String id, int n, int total);

        void progress(long done, long total);

        void line(String s);
    }

    public static final int OK = 0, WARN = 1, FAIL = 2, INFO = 3;
    /** X50: the last read of the stock eye-protection switch, published by org.lumen.x50.projector ("1" on, "0" off). */
    public static final String EYE_PROP = "sys.lumen.eye";

    public static final class Check {
        public final String id, text;
        public final int level;

        Check(String id, int level, String text) { this.id = id; this.level = level; this.text = text; }

        @Override public String toString() {
            return (level == OK ? "ok" : level == WARN ? "warn" : level == FAIL ? "FAIL" : "info") + " " + id + ": " + text;
        }
    }

    public static final class Plan {
        public final List<Check> checks = new ArrayList<>();
        public Profile profile;
        public String model, serial, s, t, id;
        public int si, ti;
        public Misc.Bcab bcab;
        /** the boot HAL's Virtual A/B message in misc (merge status) */
        public Misc.Vab vab;
        public byte[] head;
        public Lp.Plan lp;
        public String sourcePath;
        public long sourceBytes;
        public Avb.Footer footer;
        public Avb.Hashtree hashtree;
        public final List<String> copy = new ArrayList<>(), same = new ArrayList<>();
        /** XGIMI set partitions that differ but stay slot t's own (slot t keeps another stock build's boot chain) */
        public final List<String> kept = new ArrayList<>();
        /** the stock build slot t holds when it is not the running one ({@link SlotSet}), else null */
        public String otherStock;
        public final Map<String, String> slotSha = new LinkedHashMap<>();
        /** the XGIMI set of this projector and the copy plan of it (apps/core/lumen-fwcopy) */
        public FwSet fwSet;
        public FwPlan fw;
        /** every static partition the check compared, both slots ({@link SlotPart#reportLine}, PART lines of the report) */
        public final Map<String, SlotPart> parts = new LinkedHashMap<>();
        /** the kernels the slot-set rule compared, by boot partition ({@link Kernel#reportLine}, KERNEL lines of the report) */
        public final Map<String, Kernel> kernels = new LinkedHashMap<>();
        public byte[] vbmetaNew;
        public long vbmetaFlagsStock, vbmetaFlagsTarget;
        /**
         * 1.0.10-beta6 (2026-11-10): vbmeta_s after the switch = the stock vbmeta with flags 3 too, so the first
         * OTA (it goes to slot s and never writes vbmeta, ota.conf) boots; stock starts with it (both slots
         * flags 3 on 2026-10-29). null = vbmeta_s already has flags 3.
         */
        public byte[] vbmetaStockNew;
        /** The record of the stock system kept in slot s (MANIFEST of lumen_blobs_t, read by lumen_ota.sh stock_fallback). */
        public String stockRecord;
        public Blobs.Collected blobs;
        public byte[] blobsImage;
        /** Google services: what this trial offers, the choice the plan holds, the add-on image (null when off) */
        public Google.Offer googleOffer;
        public Google.Decision google;
        public Erofs.Layout gappsLayout;
        public File gappsFile;
        public String gappsSha;
        public String halKind;
        /** the stock firmware version (Revisions.stockVersion, "" unknown) and its row of a gated profile (else null) */
        public String stock = "";
        public Revisions.Row rev;
        /** what the stock update left in /metadata/ota */
        public Snapshots.Update update;
        /** the files whose end cancels an update of the stock that was only begun, in this order ({@link Snapshots#ending}) */
        public final List<String> ending = new ArrayList<>();

        public boolean ok() {
            for (Check c : checks) if (c.level == FAIL) return false;
            return true;
        }

        public String shortId() { return id == null ? "" : id.substring(0, 12); }
    }

    public static final class Failure extends Exception {
        public final String step;
        public final boolean stockSafe;

        Failure(String step, String m, boolean stockSafe) { super(m); this.step = step; this.stockSafe = stockSafe; }
    }

    final Device d;
    final Listener l;

    public Engine(Device d, Listener l) {
        this.d = d;
        this.l = l != null ? l : new Listener() {
            public void step(String id, int n, int total) {}
            public void progress(long done, long total) {}
            public void line(String s) {}
        };
    }

    void say(String s) { l.line(s); d.log(s); }

    // ===================================================================================== check (read-only)

    public Plan check() { return check(false); }

    /**
     * probe=true: the same read-only checks on a system that is NOT a DSU try (the first live step on the HB: the
     * adapters, the live LP table, misc, slots, vbmeta and HAL on the real unit). A probe never yields a plan id, so
     * nothing can be installed from it.
     */
    public Plan check(boolean probe) {
        Plan p = new Plan();
        this.probe = probe;
        try {
            checkInto(p);
        } catch (Exception e) {
            p.checks.add(new Check("internal", FAIL, e.getClass().getSimpleName() + ": " + e.getMessage()));
        } finally {
            d.unmountAll();
        }
        if (p.ok() && !probe) p.id = planId(p);
        return p;
    }

    private boolean probe;

    private static void add(Plan p, String id, int lvl, String text) { p.checks.add(new Check(id, lvl, text)); }

    private void checkInto(Plan p) throws IOException {
        String m = d.prop("ro.boot.xgimi.modelname");
        if (m.isEmpty()) m = d.prop("ro.xgimi.modelname");
        p.model = m;
        p.serial = d.prop("ro.serialno");
        String refused = Profile.refusal(m);
        if (refused != null) { add(p, "model", FAIL, refused); return; }
        p.profile = Profile.of(m);
        if (p.profile == null) { add(p, "model", FAIL, "projector " + m + " is not supported by this installer"); return; }
        p.stock = Revisions.stockVersion(d);
        if (Revisions.has(p.profile.id)) {
            // gated row by row on (model code, stock version): Revisions.TABLE
            p.rev = Revisions.lookup(p.profile.id, m, p.stock);
            if (p.rev == null) { add(p, "model", FAIL, "projector " + m + " is not in the support table of the " + p.profile.name); return; }
            add(p, "model", OK, p.rev.label + " (" + m + ")");
            String who = m + " on stock " + (p.stock.isEmpty() ? "of unknown version" : p.stock);
            if (p.rev.verdict == RevisionVerdict.REFUSE) { add(p, "revision", FAIL, who + ": " + p.rev.note); return; }
            add(p, "revision", p.rev.verdict == RevisionVerdict.LIVE ? OK : INFO, who + (p.rev.verdict == RevisionVerdict.LIVE
                    ? ": cleared for the install from a DSU try" : ": " + p.rev.note));
            // quirks of the row: the stock product of that model, its own config folder
            String prod = d.prop("ro.vendor.xgimi.product.name");
            if (p.rev.product != null) {
                if (prod.isEmpty()) add(p, "product", WARN, "ro.vendor.xgimi.product.name is empty: the stock product of the " + m + " is not cross-checked");
                else if (!prod.equals(p.rev.product)) {
                    add(p, "product", FAIL, m + " on stock " + p.stock + " reports product " + prod + ", expected " + p.rev.product + ": a cross-flashed or unknown unit");
                    return;
                } else add(p, "product", OK, "stock product " + prod);
            }
            String cfg = Profile.XGIMICONFIG + "/" + m + "/system.ini";
            if (d.exists(cfg)) add(p, "config", OK, "the stock vendor has the config folder of the " + m);
            else if (d.exists(Profile.XGIMICONFIG)) {
                add(p, "config", FAIL, "the stock vendor has no config folder for the " + m + " (" + cfg + "): firmware of another model");
                return;
            } else add(p, "config", WARN, Profile.XGIMICONFIG + " is not readable: the model's stock config is not cross-checked");
        } else {
            add(p, "model", OK, p.profile.name + " (" + m + ")" + (p.profile.live() ? "" : ", plan only: not cleared for a real install yet"));
        }

        if ("0".equals(d.prop("ro.lumen.dsu_install"))) add(p, "switch", FAIL, "turned off in this image (ro.lumen.dsu_install=0)");
        if (!"1".equals(d.prop("ro.gsid.image_running"))) {
            if (!probe) { add(p, "dsu", FAIL, "Lumen OS is not running as a DSU try: nothing to install from"); return; }
            add(p, "dsu", WARN, "probe only: Lumen OS is not running as a DSU try (read-only checks, no plan)");
        } else add(p, "dsu", OK, "Lumen OS runs as a DSU try" + (d.prop("ro.gsid.dsu_slot").isEmpty() ? "" : " (" + d.prop("ro.gsid.dsu_slot") + ")"));
        String mis = p.profile.imageMismatch(d);
        add(p, "image", mis == null ? OK : FAIL, mis == null ? "the running image is Lumen OS for this projector" : mis);
        String vbs = d.prop("ro.boot.verifiedbootstate");
        add(p, "orange", "orange".equals(vbs) ? OK : FAIL, "boot state " + vbs + ("orange".equals(vbs) ? "" : ": only an unlocked (orange) projector can take Lumen OS"));
        p.s = d.prop("ro.boot.slot_suffix");
        if (!"_a".equals(p.s) && !"_b".equals(p.s)) { add(p, "ab", FAIL, "not an A/B projector (slot suffix '" + p.s + "')"); return; }
        p.t = "_a".equals(p.s) ? "_b" : "_a";
        p.si = "_a".equals(p.s) ? 0 : 1;
        p.ti = 1 - p.si;
        boolean dyn = "true".equals(d.prop("ro.boot.dynamic_partitions")), vab = "true".equals(d.prop("ro.virtual_ab.enabled"));
        add(p, "ab", dyn && vab ? OK : FAIL, "stock runs in slot " + p.s.substring(1) + ", Lumen OS goes to slot " + p.t.substring(1)
                + (dyn && vab ? "" : " (dynamic partitions " + dyn + ", virtual A/B " + vab + ")"));
        if (p.checks.get(p.checks.size() - 1).level == FAIL) return;

        // ---- misc: the A/B block, the stock slot must be a good fallback; the boot HAL's merge status
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.bcab = Misc.decode(misc.read(Misc.BCAB_OFFSET, Misc.BCAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            add(p, "misc", FAIL, "cannot read the A/B block in misc: " + e.getMessage());
            return;
        }
        try (Blk misc = d.open(d.byName("misc"), false)) {
            p.vab = Misc.decodeVab(misc.read(Misc.VAB_OFFSET, Misc.VAB_SIZE));
        } catch (IOException | IllegalArgumentException e) {
            add(p, "misc", FAIL, "cannot read the boot HAL's merge status in misc: " + e.getMessage() + ", so whether an XGIMI update is in use cannot be told");
            return;
        }
        if (p.bcab.nbSlot != 2) { add(p, "misc", FAIL, "A/B block names " + p.bcab.nbSlot + " slots"); return; }
        Misc.Slot cur = p.bcab.slots[p.si];
        // MBOOT selects slots with U-Boot's android_ab (its strings "ANDROID: Attempting slot %c, tries remaining %d",
        // slot_suffix stored without '_' = the pre-2023 code): a slot with tries_remaining 0 or verity_corrupted is
        // skipped there even when it is marked successful. The stock slot is the fallback only if MBOOT can pick it.
        if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0 || cur.verityCorrupted != 0)
            add(p, "misc", FAIL, "the stock slot " + p.s.substring(1) + " is not a good fallback (" + cur + ")");
        else add(p, "misc", OK, "A/B block: " + p.bcab.describe() + "; boot HAL merge status " + p.vab.describe(p.si));

        // ---- no update pending or merging (/metadata/ota is shared with stock, read like libsnapshot: Snapshots)
        p.update = Snapshots.read(d, p.vab.status(p.si));
        if (p.update.unreadable != null) { add(p, "ota", FAIL, "cannot read what an XGIMI update left: " + p.update.unreadable); return; }
        if (p.update.pending()) add(p, "ota", FAIL, "an XGIMI update is still pending or merging (" + p.update + "): finish it on stock first");
        else if (p.update.state == UpdateState.INITIATED)
            add(p, "ota", WARN, "no update pending, an XGIMI update for slot " + p.t.substring(1) + " was being prepared (" + p.update + "): installing replaces it");
        else add(p, "ota", p.update.state == UpdateState.UNKNOWN ? WARN : OK, "no update pending (" + p.update + ")");

        // ---- super: running table, free space, plan of the new table
        String sup = d.byName("super");
        try (Blk b = d.open(sup, false)) {
            byte[] g0 = b.read(0, Lp.RESERVED + Lp.GEOMETRY_SIZE);
            Lp.Geometry g = Lp.geometry(g0);
            p.head = b.read(0, (int) Lp.metadataAreaBytes(g));
        } catch (IOException | Lp.LpException e) {
            add(p, "super", FAIL, "cannot read the LP metadata of super: " + e.getMessage());
            return;
        }
        Lp.Metadata st;
        try {
            st = Lp.readSlot(p.head, p.si, false);
        } catch (Lp.LpException e) {
            add(p, "super", FAIL, "the running table does not parse: " + e.getMessage());
            return;
        }
        Lp.Partition ss = st.find("system" + p.s);
        if (ss == null || ss.extents.isEmpty()) { add(p, "stock", FAIL, "the stock slot has no system" + p.s + " in its table"); return; }

        // ---- -cow entries in the stock table: the working copies of an update still being finished, or the leftovers of
        // a finished one (libsnapshot drops them only when the next update starts). Still in use: wait on stock. Proven
        // stale (Snapshots.clearable, every condition libsnapshot and update_engine rely on): cleared like Android does
        // when the next update is prepared, in the new table of slot t only; the stock table is never written. Else no
        // plan, as before.
        List<Lp.Partition> cow = Snapshots.cowOf(st);
        java.util.Set<String> staleCow = new java.util.TreeSet<>(), staleOld = new java.util.TreeSet<>();
        String oldTaken = "";   // why the copies of an update in the old table of slot t stay taken, "" when none do
        if (!cow.isEmpty()) {
            if (p.update.pending()) return;   // the ota line says it already
            Snapshots.leftovers(d, p.update, cow);
            List<String> names = new ArrayList<>();
            long cowBytes = 0;
            for (Lp.Partition c : cow) { names.add(c.name); cowBytes += c.bytes(); }
            if (p.update.pending()) {
                add(p, "ota", FAIL, "the stock table has " + String.join(", ", names) + " and the XGIMI update still uses them (" + p.update + "): finish it on stock first");
                return;
            }
            String why;
            try {
                why = Snapshots.clearable(d, p.update, st, Lp.readSlot(p.head, p.si, true), p.s, p.t);
            } catch (Lp.LpException e) {
                why = "the backup copy of the running table does not parse: " + e.getMessage();
            } catch (IOException e) {
                why = e.getMessage();
            }
            if (why != null) {
                add(p, "leftover", FAIL, "an earlier XGIMI update left " + String.join(", ", names) + " (" + mib(cowBytes) + " MiB of super) in the stock table, nothing is pending ("
                        + p.update + "), but they cannot be cleared safely: " + why + ". Waiting does not help");
                return;
            }
            staleCow.addAll(names);
            staleOld.addAll(oldCopies(p));
            add(p, "leftover", INFO, "an earlier XGIMI update left " + String.join(", ", names) + " (" + mib(cowBytes) + " MiB of super), finished and unused ("
                    + p.update + "): the install leaves them out of slot " + p.t.substring(1) + "'s new table and uses their space, as Android does when"
                    + " the next update starts; the stock table stays as it is"
                    + (staleOld.isEmpty() ? "" : "; slot " + p.t.substring(1) + "'s old table holds " + String.join(", ", staleOld) + " of an earlier update, its space counts as free too"));
        } else {
            // an update of the stock for slot t that was begun and never applied, or was cancelled. Before its first byte Android gives its copies all
            // the free space of super in the table of slot t (a G0148 on 6.17.12, the full update to 6.17.18: 1331 of 1331 MB), and they stay
            // there until the next update makes that table anew. The running table names none of it. No update in use (Snapshots.doubt):
            // this space is free, as it is for the next update, and what was begun is ended by the install (Plan.ending)
            java.util.Set<String> old = oldCopies(p);
            String doubt = p.update.begun() || !old.isEmpty() ? Snapshots.doubt(d, p.update, p.t) : null;
            if (doubt != null && p.update.begun()) {
                add(p, "leftover", FAIL, "an XGIMI update for slot " + p.t.substring(1) + " was begun (" + p.update + "), but it cannot be ended safely: " + doubt);
                return;
            }
            if (doubt != null) oldTaken = "; the space of " + String.join(", ", old) + " in slot " + p.t.substring(1) + "'s old table stays taken: " + doubt;
            else staleOld.addAll(old);
            if (staleOld.isEmpty()) add(p, "leftover", OK, "no leftovers of an earlier XGIMI update in the stock table");
            else add(p, "leftover", INFO, "an XGIMI update for slot " + p.t.substring(1) + " that never started left " + String.join(", ", staleOld) + " in that slot's old table ("
                    + p.update + "): the install replaces that table and uses their space, as Android does when the next update starts");
        }
        p.ending.addAll(Snapshots.ending(d, p.update));

        // ---- the running image: the dm device under / (DSU: system_gsi, maybe below a -verity device)
        List<String> stack = d.dmStackOf("/");
        if (stack.isEmpty()) stack = d.dmStackOf("/system");
        String base = stack.isEmpty() ? null : stack.get(stack.size() - 1);
        if (base == null || !base.startsWith("system")) { add(p, "source", FAIL, "cannot find the device of the running system (" + stack + ")"); return; }
        p.sourcePath = d.mapper(base);
        p.sourceBytes = d.size(p.sourcePath);
        try (Blk src = d.open(p.sourcePath, false)) {
            p.footer = Avb.footer(src);
            if (p.footer != null) {
                Avb.VbMeta v = Avb.footerVbmeta(src, p.footer);
                for (Avb.Hashtree h : v.hashtrees) if ("system".equals(h.partition)) p.hashtree = h;
            }
        }
        if (p.sourceBytes <= 0 || p.sourceBytes % 4096 != 0) { add(p, "source", FAIL, "odd size of the running image: " + p.sourceBytes); return; }
        if (p.hashtree != null) add(p, "source", OK, "running image " + base + ", " + mib(p.sourceBytes) + " MiB, AVB hash tree to check it against");
        else add(p, "source", WARN, "running image " + base + ", " + mib(p.sourceBytes) + " MiB, no AVB hash tree: the copy is checked by sha256 only");

        // ---- Google services: the user's choice (sys.lumen.dsu.google, set by the app) against what this trial offers;
        // yes on a no-Google image = a fresh lumen_gapps_addon_t next to system_t (Google.java), its size known from the list
        p.googleOffer = Google.offer(d);
        p.google = Google.decide(p.googleOffer, d.prop(Google.PROP));
        if (p.google.refusal != null) { add(p, "google", FAIL, p.google.refusal); return; }
        if (p.google.on && p.googleOffer.kind == GoogleKind.ADDON) {
            try {
                p.gappsLayout = Erofs.layout(Google.items(p.googleOffer.zip));
            } catch (IOException e) {
                add(p, "google", FAIL, "Google services: " + e.getMessage());
                return;
            }
        }
        // the image's update channel: ro.lumen.ota.manifest_url (HB, X50 family), the Z9X image's ro.lumen.ota.manifest_url
        String chan = d.prop("ro.lumen.ota.manifest_url");
        if (chan.isEmpty()) chan = d.prop("ro.lumen.ota.manifest_url");
        if (Google.channel(chan, p.googleOffer, p.google.on) == null && !chan.isEmpty()) {
            add(p, "google", FAIL, "no update channel for Google services " + p.google.word() + " on this image (" + chan + ")");
            return;
        }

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
            add(p, "super", OK, "room in super: " + mib(p.lp.freeBytesBefore) + " MiB free"
                    + (p.lp.cleared.isEmpty() && p.lp.ignoredOld.isEmpty() ? "" : " (" + mib(p.lp.freeBytesKept) + " MiB without the space of "
                            + String.join(", ", p.lp.cleared.isEmpty() ? p.lp.ignoredOld : p.lp.cleared) + ")")
                    + ", Lumen OS takes " + mib(sy.bytes() + p.profile.blobsSize + gappsBytes)
                    + " MiB" + (gappsBytes > 0 ? " with Google services (" + mib(gappsBytes) + " MiB)" : "")
                    + (p.lp.reusedOld.isEmpty() ? "" : ", in the space of slot " + p.t.substring(1) + "'s old " + String.join(", ", p.lp.reusedOld)
                            + " (only that slot's table named it)")
                    + "; stock system" + p.s + " stays where it is");
        } catch (Lp.LpException e) {
            add(p, "super", FAIL, "no plan for slot " + p.t.substring(1) + ": " + e.getMessage() + "; Lumen OS needs system "
                    + mib(p.sourceBytes) + " MiB + " + Profile.BLOBS + " " + mib(p.profile.blobsSize) + " MiB"
                    + (gappsBytes > 0 ? " + Google services " + mib(gappsBytes) + " MiB" : "")
                    + (staleCow.isEmpty() ? "" : ", the space of " + String.join(", ", staleCow) + " counted as free")
                    + (staleOld.isEmpty() ? "" : (staleCow.isEmpty() ? ", the space" : " and") + " of slot " + p.t.substring(1) + "'s old " + String.join(", ", staleOld)
                            + (staleCow.isEmpty() ? " counted as free" : "")) + oldTaken);
            return;
        }

        // ---- the XGIMI set (apps/core/lumen-fwcopy): what XGIMI's own update writes into the other slot, compared in
        // both slots; what differs is copied from the running slot after the user allowed it (2026-11-15), unless
        // slot t holds one whole other stock build of the same boot chain (SlotSet: then it stays, nothing written)
        FwModel fm = FwModel.of(p.model);
        if (fm == null || fm.refusal != null) { add(p, "slots", FAIL, fm == null ? "no XGIMI set is known for " + p.model : fm.refusal); return; }
        p.fwSet = FwSet.of(fm, d.list(d.byName("")));
        if (!p.fwSet.names(org.lumen.fwcopy.Verdict.MISSING).isEmpty()) {
            add(p, "slots", FAIL, String.join(", ", p.fwSet.names(org.lumen.fwcopy.Verdict.MISSING)) + " exists in one slot only");
            return;
        }
        List<String> differ = new ArrayList<>(), chain = new ArrayList<>();
        for (SlotMark mk : p.profile.marks) chain.add(mk.part);
        for (String n : p.fwSet.compared()) {
            // every compared partition goes into the report (size, sha256, first 4 KiB, format, build: SlotPart)
            SlotPart x = slotPart(p, n, p.s), y = slotPart(p, n, p.t);
            if (x.bytes != y.bytes) { add(p, "slots", FAIL, n + p.s + " and " + n + p.t + " differ in size"); return; }
            if (p.fwSet.post(n) != null) continue;   // the first boot stage: planned from the running vendor's file (FwCopy)
            p.slotSha.put(n + p.s, x.sha256);
            p.slotSha.put(n + p.t, y.sha256);
            if (x.sha256.equals(y.sha256)) p.same.add(n);
            else differ.add(n);
        }
        FwCopy fc = fwCopy(null, null);
        try {
            p.fw = fc.plan(p.fwSet, p.s, p.t, p.slotSha);
        } catch (IOException e) {
            add(p, "slots", FAIL, "the XGIMI set cannot be read: " + e.getMessage());
            return;
        }
        // the first stage's own refusal waits for the slot-set rule below: an older chain kept whole keeps its first stage
        if (p.fw.setRefusal != null) { add(p, "slots", FAIL, p.fw.setRefusal); return; }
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
                    add(p, "slots", FAIL, "the XGIMI set cannot be read: " + e.getMessage());
                    return;
                }
                if (p.fw.refusal != null) { add(p, "slots", FAIL, p.fw.refusal); return; }
                p.kept.addAll(leave);
                p.kept.removeAll(chainDiffer);
                add(p, "slotset", OK, "slot " + p.t.substring(1) + " holds stock " + v.version + ", the running stock is " + p.stock + " ("
                        + String.join(", ", chainDiffer) + " differ, " + v.seen + "): the same boot chain, so Lumen OS starts with slot "
                        + p.t.substring(1) + "'s own boot chain and the running vendor, none of it is written");
            } else why = "; slot " + p.t.substring(1) + " is not another whole stock build of this boot chain ("
                    + (v.refusal != null ? v.refusal : "the same stock version, other bytes") + "): copied from the running slot";
        } else if (!chainDiffer.isEmpty())
            why = "; slot " + p.t.substring(1) + (whole ? " has no marks of its build on this projector" : " may hold a cut write (" + other
                    + (p.fw.fenced().isEmpty() ? "" : ", unfinished: " + String.join(", ", p.fw.fenced())) + ")") + ": copied from the running slot";
        if (p.fw.refusal != null) { add(p, "slots", FAIL, p.fw.refusal); return; }
        for (FwPlan.Part x : p.fw.parts) if (x.post != null && x.same()) p.same.add(x.name);
        p.copy.addAll(p.fw.copyNames());
        add(p, "slots", OK, "copied from stock after you allow it: " + (p.copy.isEmpty() ? "none" : String.join(", ", p.copy))
                + "; already the same: " + String.join(", ", p.same)
                + (p.kept.isEmpty() ? "" : "; kept as slot " + p.t.substring(1) + "'s own (its boot chain): " + String.join(", ", p.kept))
                + "; never copied: " + String.join(", ", p.fwSet.names(org.lumen.fwcopy.Verdict.LEFT_OUT)) + why);

        // ---- vbmeta of the target slot: the stock one with verification off; stock's own stays
        String vs = d.byName(Profile.VBMETA + p.s), vt = d.byName(Profile.VBMETA + p.t);
        if (!d.exists(vs) || !d.exists(vt) || d.size(vs) != d.size(vt)) { add(p, "vbmeta", FAIL, "vbmeta" + p.s + " / vbmeta" + p.t + " missing or of different size"); return; }
        try (Blk x = d.open(vs, false); Blk y = d.open(vt, false)) {
            byte[] stock = x.read(0, (int) d.size(vs));
            byte[] tgt = y.read(0, Avb.HEADER_SIZE);
            if (!Avb.isVbmeta(stock)) { add(p, "vbmeta", FAIL, "vbmeta" + p.s + " has no AVB header"); return; }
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
            p.stockRecord = stockRecord(p, st, sup);
        } catch (IOException e) {
            add(p, "vbmeta", FAIL, "system" + p.s + " of stock: " + e.getMessage());
            return;
        }
        add(p, "vbmeta", OK, "vbmeta" + p.t + ": the stock vbmeta with verification off (flags " + Avb.flags(p.vbmetaNew)
                + "); vbmeta" + p.s + " of stock: flags " + p.vbmetaFlagsStock
                + ", flags 3 only after the slot switch (updates boot from slot " + p.s.substring(1) + "; stock starts with it)");

        // ---- codec and audio files from the stock slot
        try {
            Blobs.Allow allow = Blobs.parse(new String(d.readFile(p.profile.allowList), StandardCharsets.UTF_8));
            if (p.rev != null && p.rev.blobsSet != null && !p.rev.blobsSet.equals(allow.set)) {
                // quirk of the revision row: its stock files are the ones of another allow-list set
                add(p, "blobs", FAIL, "this image lists codec and audio files of set " + allow.set + "; " + p.model + " on stock " + p.stock
                        + " needs set " + p.rev.blobsSet);
                return;
            }
            java.util.Map<String, byte[]> part = null;
            Lp.Partition bp = st.find(Profile.BLOBS + p.s);
            if (bp != null && !bp.extents.isEmpty() && d.exists(d.mapper(Profile.BLOBS + p.s))) {
                try (Blk b = d.open(d.mapper(Profile.BLOBS + p.s), false)) {
                    part = Blobs.untar(b.read(0, (int) Math.min(b.size(), 64L << 20)));
                }
            }
            p.blobs = Blobs.collect(allow, new Stock(p, st), part, p.stock);   // alt= copies only of this stock firmware
            p.blobs.extra = p.stockRecord;
            p.blobsImage = Blobs.image(p.blobs, p.profile.blobsSize);
            add(p, "blobs", OK, p.blobs.rels.size() + " codec and audio files from the stock slot, set " + allow.set);
        } catch (IOException e) {
            add(p, "blobs", FAIL, "codec and audio files: " + e.getMessage());
            return;
        }

        // ---- boot HAL, gsid
        p.halKind = d.hal().kind();
        if ("none".equals(p.halKind)) add(p, "hal", FAIL, "no boot HAL client (needs " + p.profile.hal + ")");
        else if (!p.halKind.equals(p.profile.hal)) add(p, "hal", FAIL, "boot HAL " + p.halKind + ", this projector needs " + p.profile.hal);
        else add(p, "hal", OK, "boot HAL " + p.halKind);
        Device.Result gs = d.gsiTool("status");
        add(p, "gsi", gs.rc == 0 ? OK : WARN, gs.rc == 0 ? "gsid answers (" + firstLine(gs.out) + ")" : "gsi_tool status failed (" + gs.rc + "): the DSU is removed by the data wipe anyway");

        if (p.profile.eyeSwitch) {
            // t12 (review P0.2): the stock eye-protection switch must be on, in any of its modes (follow or be at ease):
            // the trial then proves the vendor's human detection runs under Lumen on this unit before the stock half is
            // left. The vendor keeps the switch (62, Env HumanDetect_OnOff) for every system; org.lumen.x50.projector
            // copies every 62 read into sys.lumen.eye (Sequences.eyeSwitch), also right after the quick menu changed it
            String eye = d.prop(EYE_PROP);
            if ("1".equals(eye)) add(p, "eye", OK, "eye protection (stock switch) is on");
            else add(p, "eye", FAIL, "eye protection is " + ("0".equals(eye) ? "off" : "not known yet (" + EYE_PROP + " unset)")
                    + ": turn it on with the gear key > Eye protection (any mode), then check again");
        }
        // ---- Google services: the downloaded zip checked against the image's allow-list, the add-on image built in the
        // DSU's /data (read-only for the projector; its sha256 goes into the plan id)
        if (p.gappsLayout != null && probe) add(p, "google", INFO, "Google services: yes (the add-on is built at check time, not in a probe)");
        else if (p.gappsLayout != null && p.ok()) {
            Google.Zip z = p.googleOffer.zip;
            File zf = d.file(Google.zipPath(z));
            String bad = Google.checkZip(zf, z);
            if (bad != null) { add(p, "google", FAIL, bad); return; }
            File img = new File(d.workDir(), "gapps.img");
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(zf)) {
                p.gappsSha = Erofs.build(p.gappsLayout, member -> {
                    java.util.zip.ZipEntry e = zip.getEntry(member);
                    return e == null ? null : zip.getInputStream(e);
                }, img, null);
                p.gappsFile = img;
            } catch (IOException e) {
                add(p, "google", FAIL, "Google services: " + e.getMessage());
                return;
            }
            add(p, "google", OK, "Google services: yes, " + z.files.size() + " files of " + z.name + " checked, add-on "
                    + mib(p.gappsLayout.bytes()) + " MiB; updates keep it");
        } else if (p.gappsLayout == null) {
            add(p, "google", OK, p.googleOffer.kind == GoogleKind.BUILT_IN ? "Google services: inside this image"
                    : "Google services: no" + (p.googleOffer.canChoose() ? " (can be chosen)" : ""));
        }
        add(p, "power", INFO, "keep the projector plugged in and do not switch it off until Lumen OS has started");
        add(p, "stick", INFO, "have the XGIMI restore USB stick for this model ready (the way back if anything fails)");
        add(p, "erase", INFO, "ALL data on the projector is erased on the next start (stock apps, accounts, settings, files)");
    }

    /** Stock partitions the stock root mounts below / (system-as-root). */
    static final List<String> STOCK_PARTS = Arrays.asList("system_ext", "product", "vendor", "odm");
    /** Stock partitions a running DSU system uses as they are (its /vendor, /odm); all else there is the GSI's. */
    static final List<String> RUNNING_STOCK = Arrays.asList("vendor", "odm");

    /** The stock slot read-only, for the allow-listed files. */
    final class Stock implements Blobs.StockView {
        final Plan p;
        final Lp.Metadata table;
        final Map<String, String> mounted = new HashMap<>();
        final Map<String, String> apexRoots = new HashMap<>();
        /**
         * Stock APEXes whose payload is ext4, read in-process (no loop device, no mount): name -> reader. Live Z9X
         * 2026-11-11: the trial's check failed on /apex/com.android.vndk.v34/... because the loop mount of the payload
         * did not work there. Their files are copied to the work dir (apexRoots holds that folder), then hashed.
         */
        final Map<String, Ext4> apexImages = new HashMap<>();
        /** the stock APEX file each name was found in (for messages) */
        final Map<String, String> apexFrom = new HashMap<>();
        /** why a stock APEX of that name is not usable (no such APEX, unreadable payload, ...) */
        final Map<String, String> apexWhy = new HashMap<>();
        /** why the last resolve() of a path found nothing, for the check's message (see {@link #why}) */
        final Map<String, String> whyOf = new HashMap<>();
        String current;

        Stock(Plan p, Lp.Metadata t) { this.p = p; this.table = t; }

        void because(String why) { if (current != null && !whyOf.containsKey(current)) whyOf.put(current, why); }

        @Override public String why(String stockPath) { return whyOf.get(stockPath); }

        String part(String base) throws IOException {
            if (mounted.containsKey(base)) return mounted.get(base);
            Lp.Partition lp = table.find(base + p.s);
            String dir = null;
            if (lp != null && !lp.extents.isEmpty()) {
                String dev = d.mapper(base + p.s);
                if (!d.exists(dev)) {
                    List<long[]> ex = new ArrayList<>();
                    for (Lp.Extent e : lp.extents) ex.add(new long[] {e.targetData, e.numSectors});
                    dev = d.dmCreate("lumen_dsu_ro_" + base, ex, true);
                }
                // t12 (t11 live, X50): the running Lumen uses the stock vendor_a as its /vendor, and a second mount of it
                // is refused ("Device or resource busy"): read the files where it is already mounted (read-only)
                // only a stock vendor / odm is read where the running DSU system uses it; its system, system_ext and
                // product are the GSI's own (live HB beta4): those are mounted from the stock slot or not read at all
                String run = RUNNING_STOCK.contains(base) ? d.runningMountOf(dev) : null;
                if (run != null) {
                    d.log("stock " + base + p.s + " is the running " + run + ": read there, not mounted again");
                    dir = run;
                } else {
                    try {
                        dir = d.mountRo(dev, base);
                    } catch (IOException e) {
                        // live HB (beta3 trial): "Device or resource busy" for vendor_a, which the running /vendor holds
                        // through a dm-verity layer; read where it runs when that mount stacks exactly this partition
                        String held = RUNNING_STOCK.contains(base) ? heldBy(e, base) : null;
                        if (held == null) throw e;
                        dir = held;
                    }
                }
            }
            mounted.put(base, dir);
            return dir;
        }

        /**
         * After a refused mount: the folder of the running /BASE when the refusal is "busy" and the device-mapper
         * stack mounted there contains this stock partition (BASE + the stock suffix), else null (the error stands).
         * The files are checked against the allow-list sha256 as from a mount of our own.
         */
        String heldBy(IOException e, String base) throws IOException {
            if (!String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("busy")) return null;
            String mp = "/" + base;
            List<String> st = d.dmStackOf(mp);
            if (!st.contains(base + p.s)) return null;
            String path = d.mountPointPath(mp);
            if (path == null) return null;
            d.log("stock " + base + p.s + " is busy and stacked under the running " + mp + " " + st + ": read there");
            return path;
        }

        @Override public File resolve(String path) throws IOException {
            if (path.contains("..")) return null;
            current = path;
            whyOf.remove(path);
            File f = stockFile(path, 0);
            if (f == null) return null;
            if (!underStock(f)) {
                d.log("refused " + path + ": " + f + " is outside the stock slot's mounts");
                return null;
            }
            return f;
        }

        /**
         * A stock absolute path to its file in the stock slot's own mounts, or null. The stock system image is the
         * stock root (system-as-root), its partitions sit at /system_ext, /product, /vendor, /odm, an APEX at
         * /apex/NAME. Symbolic links are followed by hand inside that stock tree (an absolute target is a stock path
         * again), never through the running system: live HB beta4, the stock /system/system_ext -> /system_ext link
         * led the APEX search into the running DSU's own /system_ext and the GSI's VNDK v33 copy.
         */
        File stockFile(String path, int depth) throws IOException {
            if (depth > 16 || !path.startsWith("/")) return null;
            List<String> c = new ArrayList<>();
            for (String x : path.split("/")) {
                if (x.isEmpty() || x.equals(".")) continue;
                if (x.equals("..")) {
                    if (c.isEmpty()) return null;
                    c.remove(c.size() - 1);
                } else c.add(x);
            }
            if (c.isEmpty()) return null;
            String sys = part("system");
            if (sys == null) return null;
            boolean sar = new File(sys, "system").isDirectory();
            String c0 = c.get(0);
            File root;
            String prefix;
            int from;
            if (c0.equals("apex")) {
                if (c.size() < 2) return null;
                String r = apex(c.get(1));
                if (r == null) {
                    because(apexWhy.getOrDefault(c.get(1), "no stock APEX " + c.get(1)));
                    return null;
                }
                Ext4 img = apexImages.get(c.get(1));
                if (img != null) return inImage(c.get(1), img, c, depth);
                root = new File(r); prefix = "/apex/" + c.get(1); from = 2;
            } else if (STOCK_PARTS.contains(c0) && part(c0) != null) {
                root = new File(part(c0)); prefix = "/" + c0; from = 1;
            } else if (sar) {
                root = new File(sys); prefix = ""; from = 0;
            } else if (c0.equals("system")) {
                root = new File(sys); prefix = "/system"; from = 1;
            } else return null;
            File cur = root;
            for (int i = from; i < c.size(); i++) {
                File next = new File(cur, c.get(i));
                String parent = prefix;
                prefix = prefix + "/" + c.get(i);
                if (Files.isSymbolicLink(next.toPath())) {
                    String t = Files.readSymbolicLink(next.toPath()).toString();
                    StringBuilder n = new StringBuilder(t.startsWith("/") ? t : parent + "/" + t);
                    for (int k = i + 1; k < c.size(); k++) n.append('/').append(c.get(k));
                    return stockFile(n.toString(), depth + 1);
                }
                cur = next;
            }
            return cur.exists() ? cur : null;
        }

        /**
         * A file of a stock APEX with an ext4 payload, read in-process: walked like a mounted tree (links followed by
         * hand, an absolute target is a stock path again), the regular file copied into the APEX's folder in the work
         * dir (apexRoots, so underStock accepts it), which Blobs.collect then hashes against the allow-list.
         */
        File inImage(String name, Ext4 x, List<String> c, int depth) throws IOException {
            Ext4.Inode cur = x.root();
            String in = "";
            for (int i = 2; i < c.size(); i++) {
                String parent = "/apex/" + name + in;
                if (!cur.isDir()) { because(in + " in the stock APEX " + name + " is not a folder"); return null; }
                Long ino = x.child(cur, c.get(i));
                in = in + "/" + c.get(i);
                if (ino == null) { because("the stock APEX " + name + " (" + apexFrom.get(name) + ") has no " + in.substring(1)); return null; }
                Ext4.Inode next = x.inode(ino);
                if (next.isLink()) {
                    String t = x.linkTarget(next);
                    StringBuilder n = new StringBuilder(t.startsWith("/") ? t : parent + "/" + t);
                    for (int k = i + 1; k < c.size(); k++) n.append('/').append(c.get(k));
                    return stockFile(n.toString(), depth + 1);
                }
                cur = next;
            }
            if (!cur.isFile()) { because((in.isEmpty() ? "/" : in) + " in the stock APEX " + name + " is not a file"); return null; }
            byte[] data;
            try {
                data = x.read(cur, 64L << 20);
            } catch (IOException e) {
                because(in.substring(1) + " in the stock APEX " + name + ": " + e.getMessage());
                return null;
            }
            File out = new File(apexRoots.get(name), in.substring(1));
            File dir = out.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
            Files.write(out.toPath(), data);
            return out;
        }

        /** Defence in depth: the file lies under a mount of the stock slot (or a stock APEX of ours). */
        boolean underStock(File f) throws IOException {
            String cf = f.getCanonicalPath();
            List<String> roots = new ArrayList<>();
            for (String r : mounted.values()) if (r != null) roots.add(r);
            for (String r : apexRoots.values()) if (r != null) roots.add(r);
            for (String r : roots) {
                String cr = new File(r).getCanonicalPath();
                if (cf.equals(cr) || cf.startsWith(cr.endsWith("/") ? cr : cr + "/")) return true;
            }
            return false;
        }

        /**
         * The stock APEX of that name, its root: a flattened APEX folder (the stock HB, Android 13 without updatable
         * APEXes: /system/apex/com.android.vndk.current is com.android.vndk.v33 by its apex_manifest), or the payload
         * of an .apex / .capex file (com.android.vndk.v34 = /system/apex/com.android.vndk.current.apex): an ext4 payload
         * read in-process (its files copied to apex/files/NAME in the work dir, which is the root returned), another
         * payload type mounted read-only through a loop device.
         */
        String apex(String name) throws IOException {
            if (apexRoots.containsKey(name)) return apexRoots.get(name);
            apexRoots.put(name, null);   // a link back into /apex/NAME during the search finds nothing
            String found = null;
            List<File> dirs = new ArrayList<>();
            List<String> seen = new ArrayList<>();
            for (String sp : new String[] {"/system/apex", "/system/system_ext/apex", "/system_ext/apex", "/product/apex", "/vendor/apex"}) {
                File dir = stockFile(sp, 0);
                if (dir == null || !dir.isDirectory()) continue;
                String cd = dir.getCanonicalPath();
                if (seen.contains(cd)) continue;
                seen.add(cd);
                dirs.add(dir);
            }
            for (File dir : dirs) {
                File[] fs = dir.listFiles();
                if (fs == null) continue;
                Arrays.sort(fs);
                for (File f : fs) {
                    if (Files.isSymbolicLink(f.toPath())) continue;
                    String n = f.getName();
                    if (f.isDirectory()) {
                        if (name.equals(Apex.flatName(f))) {
                            d.log("stock APEX " + name + ": the flattened " + f);
                            found = f.getPath();
                            break;
                        }
                        continue;
                    }
                    if (!n.endsWith(".apex") && !n.endsWith(".capex")) continue;
                    boolean match = false;
                    try {
                        if (!name.equals(Apex.nameOf(f))) continue;
                        match = true;
                        File w = new File(d.workDir(), "apex");
                        if (!w.isDirectory() && !w.mkdirs()) throw new IOException("cannot make " + w);
                        Apex.Payload pl = Apex.payload(f, w);
                        if (Ext4.isExt4(pl.file, pl.offset, pl.size)) {
                            // the stock Z9X / X50 VNDK APEX: ext4 payload, read in-process (live Z9X 2026-11-11)
                            Ext4 x = Ext4.open(pl.file, pl.offset, pl.size);
                            x.list(x.root());
                            if (!name.matches("[A-Za-z0-9_][A-Za-z0-9._-]*")) throw new IOException("unusual APEX name " + name);
                            File files = new File(w, "files/" + name);
                            wipeTree(files);
                            if (!files.mkdirs()) throw new IOException("cannot make " + files);
                            apexImages.put(name, x);
                            apexFrom.put(name, f.getPath());
                            found = files.getPath();
                            d.log("stock APEX " + name + ": " + f + ", ext4 payload read in-process");
                        } else {
                            // another payload type (erofs): loop-mounted read-only
                            found = d.mountImageRo(pl.file.getPath(), pl.offset, pl.size, "apex_" + name);
                            apexFrom.put(name, f.getPath());
                        }
                    } catch (IOException e) {
                        say("apex " + f + ": " + e.getMessage());
                        if (match) apexWhy.put(name, "the stock APEX " + f.getName() + " cannot be read: " + e.getMessage());
                    }
                    if (found != null) break;
                }
                if (found != null) break;
            }
            if (found == null && !apexWhy.containsKey(name)) {
                List<String> where = new ArrayList<>();
                for (File dir : dirs) where.add(dir.getPath());
                apexWhy.put(name, "no stock APEX named " + name + (where.isEmpty() ? " (no APEX folder in the stock slot)" : " in " + where));
            }
            apexRoots.put(name, found);
            return found;
        }
    }

    /** delete a file or folder tree (links themselves, never what they point at) */
    static void wipeTree(File f) throws IOException {
        if (!Files.isSymbolicLink(f.toPath()) && f.isDirectory()) {
            File[] k = f.listFiles();
            if (k != null) for (File x : k) wipeTree(x);
        }
        Files.deleteIfExists(f.toPath());
    }

    /**
     * May a real install run on this projector: null = yes, else why not. A profile with rows in {@link Revisions}
     * (every profile today) writes only on a LIVE row of (model code, stock version); no switch opens the rest.
     */
    public String writeGate(Profile pr) {
        if (Revisions.has(pr.id)) {
            // a gated profile (the HB): only a LIVE row of (model code, stock version) writes; no switch opens the rest
            String m = d.prop("ro.boot.xgimi.modelname");
            if (m.isEmpty()) m = d.prop("ro.xgimi.modelname");
            String v = Revisions.stockVersion(d);
            Revisions.Row r = Revisions.lookup(pr.id, m, v);
            if (r == null) return pr.name + ": projector " + m + " is not in its support table";
            if (r.verdict != RevisionVerdict.LIVE)
                return r.label + ": " + m + " on stock " + (v.isEmpty() ? "of unknown version" : v) + " is not cleared for a real install ("
                        + r.note + "); cleared: " + String.join(", ", Revisions.live(pr.id));
            return null;
        }
        return pr.live() ? null : pr.name + " is not cleared for a real install yet (plan only)";
    }

    /** one static partition of one slot, read once and identified, kept in the plan for the report */
    private SlotPart slotPart(Plan p, String n, String slot) throws IOException {
        SlotPart sp = SlotPart.of(d, p.profile, p.model, n, slot);
        p.parts.put(sp.name(), sp);
        return sp;
    }

    /** sys.lumen.dsu.live for the app: a real install of this plan may run (a LIVE row of its projector). */
    public boolean realAllowed(Plan p) { return p.profile != null && writeGate(p.profile) == null; }

    static String planId(Plan p) {
        StringBuilder b = new StringBuilder();
        b.append("v1\nmodel=").append(p.model).append("\nserial=").append(p.serial).append("\ns=").append(p.s).append("\nt=").append(p.t);
        b.append("\nbcab=").append(Bin.hex(p.bcab.raw));
        b.append("\nsrc_table=").append(p.lp.sourceTableSha256).append("\ntgt_table=").append(p.lp.currentTargetTableSha256);
        b.append("\nnew_table=").append(p.lp.newTableSha256);
        if (!p.lp.cleared.isEmpty()) b.append("\ncleared=").append(String.join(",", p.lp.cleared));
        if (!p.lp.cleared.isEmpty() || !p.lp.ignoredOld.isEmpty()) b.append("\nold_cow=").append(String.join(",", p.lp.ignoredOld));
        if (!p.ending.isEmpty()) b.append("\nending=").append(String.join(",", p.ending));
        for (Lp.Placement pl : p.lp.placed.values()) b.append("\nplace=").append(pl.name).append(':').append(pl.startSector).append(':').append(pl.numSectors);
        b.append("\nsource=").append(p.sourcePath).append(':').append(p.sourceBytes).append(':')
                .append(p.hashtree == null ? "-" : Bin.hex(p.hashtree.rootDigest));
        for (Map.Entry<String, String> e : p.slotSha.entrySet()) b.append("\nslot=").append(e.getKey()).append(':').append(e.getValue());
        b.append("\ncopy=").append(String.join(",", p.copy));
        b.append("\nfw=").append(p.fw == null ? "-" : p.fw.id());
        if (p.otherStock != null) b.append("\nslot_set=").append(p.otherStock).append("\nkept=").append(String.join(",", p.kept));
        b.append("\nvbmeta=").append(Bin.hex(Bin.sha256(p.vbmetaNew)));
        b.append("\nvbmeta_s=").append(p.vbmetaStockNew == null ? "-" : Bin.hex(Bin.sha256(p.vbmetaStockNew)));
        b.append("\nstock=").append(p.stockRecord == null ? "-" : p.stockRecord.replace('\n', ';'));
        b.append("\nblobs=").append(Bin.hex(Bin.sha256(p.blobsImage)));
        b.append("\ngoogle=").append(p.google == null ? "-" : p.google.word()).append(':')
                .append(p.gappsSha == null ? "-" : p.gappsSha + ":" + p.gappsLayout.bytes() + ":" + p.googleOffer.zip.sha256);
        b.append("\nhal=").append(p.halKind).append('\n');
        return Bin.hex(Bin.sha256(b.toString().getBytes(StandardCharsets.UTF_8)));
    }

    // ===================================================================================== install

    public static final String[] STEPS = {"check", "verify", "unbootable", "backup", "slots", "vbmeta", "system", "blobs",
            "google", "table", "wipe", "activate", "dsu"};

    /**
     * Run the plan the user confirmed. fwConsentId: the plan id the user allowed the copy of the XGIMI files for, carried
     * by the install request itself (FwConsent.request), so no other step can take it away. real=false: every read and
     * check runs, every write is reported as WOULD and skipped (the same path the tests take before the real one).
     * Returns the plan that ran.
     */
    public Plan install(String confirmedId, String fwConsentId, boolean real) throws Failure {
        this.fwConsentId = fwConsentId == null ? "" : fwConsentId;
        int n = 0, total = STEPS.length;
        l.step("check", ++n, total);
        Plan p = check();
        for (Check c : p.checks) say(c.toString());
        if (!p.ok()) throw new Failure("check", "the checks failed; nothing was written", true);
        if (confirmedId == null || !confirmedId.equals(p.id))
            throw new Failure("check", "the projector changed since the plan was shown (plan " + p.shortId() + ", confirmed "
                    + (confirmedId == null ? "none" : confirmedId.substring(0, Math.min(12, confirmedId.length()))) + "); nothing was written", true);
        if (real) {
            String gate = writeGate(p.profile);
            if (gate != null) throw new Failure("check", gate + "; nothing was written", true);
        }
        // the XGIMI files are copied only with the user's consent to exactly this plan (2026-11-15); a dry run
        // only says whether it was given
        if (!p.copy.isEmpty() && !real) say("the copy of the XGIMI files (" + String.join(", ", p.copy) + "): "
                + (fwConsent(p) ? "allowed by the user" : "not allowed yet, a real install stops here"));
        if (!p.copy.isEmpty() && real && !fwConsent(p))
            throw new Failure("check", "the copy of the XGIMI files (" + String.join(", ", p.copy) + ") was not allowed for this plan; nothing was written", true);
        Writer w = new Writer(real, new WriteGuard(p));
        String sup = d.byName("super"), misc = d.byName("misc");
        // keep = slot t may be the active slot now: from then on nothing is taken back, because a half undo (old slot-t
        // table and no wipe request, slot t still active) leaves MBOOT a slot without system_t to boot
        boolean bcbWritten = false, tableWritten = false, keep = false;
        byte[] miscHead;
        try (Blk m = d.open(misc, false)) {
            miscHead = m.read(0, Misc.BCB_SIZE);
        } catch (IOException e) {
            throw new Failure("check", "cannot read misc: " + e.getMessage(), true);
        }
        try {
            // ---- the image as it will be written: its own hash tree, and its sha256
            l.step("verify", ++n, total);
            String srcSha;
            try (Blk src = d.open(p.sourcePath, false)) {
                if (p.hashtree != null) {
                    String[] sha = new String[1];
                    if (!Avb.verifyHashtree(src, p.hashtree, sha, l::progress))
                        throw new Failure("verify", "the running image does not match its AVB hash tree: the DSU copy in /data is damaged", true);
                    say("image matches its hash tree (" + mib(p.hashtree.imageSize) + " MiB)");
                }
                srcSha = Bin.sha256Of(src, p.sourceBytes);
                say("image sha256 " + srcSha);
            }

            // ---- stale COW partitions of a finished stock update (Snapshots.clearable): unmapped first, the way
            // libsnapshot's UnmapAndDeleteCowPartition does before it takes their space; a device the kernel keeps, or
            // one dmctl cannot tell, means its space is not free, so the install stops here with nothing written. The
            // dry run asks dmctl and sysfs the same (read only), so the live dry run proves the unmap would work.
            for (String c : p.lp.cleared) {
                w.g.allowUnmap(c);
                try {
                    if (!w.real) {
                        String node = d.dmProbe(c);
                        List<String> h = d.dmHolders(c);
                        if (!h.isEmpty()) throw new Failure("leftover", d.mapper(c) + " is held by " + String.join(", ", h) + ", so its space stays taken; nothing was written", true);
                        say("WOULD: unmap " + c + " (" + (node.isEmpty() ? "not mapped" : d.mapper(c) + " = /dev/block/" + node + ", holders: none")
                                + "; left by a finished XGIMI update, its space goes to slot " + p.t.substring(1) + ")");
                        continue;
                    }
                    if (!d.dmRemove(c)) throw new Failure("leftover", d.mapper(c) + " is in use and cannot be unmapped, so its space stays taken; nothing was written", true);
                } catch (IOException e) {
                    throw new Failure("leftover", "cannot tell whether " + d.mapper(c) + " can be unmapped (" + e.getMessage() + "); nothing was written", true);
                }
                say("unmapped " + c + " (left by a finished XGIMI update; the stock table still names it and is not written)");
            }

            // ---- slot t unbootable first: MBOOT never tries a half-written slot
            l.step("unbootable", ++n, total);
            w.g.unbootable(p.ti);
            if (w.real) {
                if (!d.hal().setUnbootable(p.ti)) throw new Failure("unbootable", "the boot HAL refused to mark slot " + p.t.substring(1) + " unbootable", true);
                Misc.Bcab now = readBcab(misc);
                Misc.Slot ts = now.slots[p.ti], cs = now.slots[p.si];
                // AOSP libboot_control SetSlotAsUnbootable sets tries 0 + successful 0 and KEEPS the priority; its
                // IsSlotBootable and MBOOT (U-Boot android_ab) judge by tries_remaining, so the priority proves nothing
                boolean bootable = ts.tries > 0 || ts.successful == 1;
                if (bootable) throw new Failure("unbootable", "slot " + p.t.substring(1) + " still bootable after the HAL call (" + ts + ")", true);
                if (!cs.equals(p.bcab.slots[p.si])) throw new Failure("unbootable", "the stock slot changed (" + cs + ")", false);
                say("slot " + p.t.substring(1) + " marked unbootable: " + now.describe());
            } else say("WOULD: boot HAL setSlotAsUnbootable(" + p.ti + ")");
            endBegunUpdate(w, p);

            // ---- backups (DSU /data): for a retry after a failure; the wipe deletes them
            l.step("backup", ++n, total);
            File bk = new File(d.workDir(), "backup");
            if (!bk.isDirectory() && !bk.mkdirs()) throw new Failure("backup", "cannot create " + bk, true);
            w.saveFile(new File(bk, "super_metadata.bin"), p.head);
            w.saveFile(new File(bk, "misc_head.bin"), readAll(misc, 4096));
            w.saveFile(new File(bk, "vbmeta" + p.t + ".img"), readAll(d.byName(Profile.VBMETA + p.t), (int) d.size(d.byName(Profile.VBMETA + p.t))));
            for (String c : p.copy) w.savePartition(d.byName(c + p.t), new File(bk, c + p.t + ".img"));

            // ---- the XGIMI set: the shared copy (apps/core/lumen-fwcopy), only with the user's consent for this plan
            l.step("slots", ++n, total);
            FwResult fr = fwCopy(w, misc).run(p.fw, w.real ? Mode.REAL : Mode.DRY, !w.real || fwConsent(p));
            if (!fr.verified) throw new Failure("slots", "the XGIMI files: " + fr, true);

            l.step("vbmeta", ++n, total);
            w.put(d.byName(Profile.VBMETA + p.t), 0, p.vbmetaNew, "vbmeta" + p.t + " (flags " + Avb.flags(p.vbmetaNew) + ")");

            // ---- system_t and lumen_blobs_t through dm-linear devices over exactly the planned extents
            l.step("system", ++n, total);
            Lp.Placement sy = p.lp.placed.get("system" + p.t);
            w.viaDm("lumen_dsu_system", sy, p.sourcePath, p.sourceBytes, srcSha, null);
            l.step("blobs", ++n, total);
            Lp.Placement bl = p.lp.placed.get(Profile.BLOBS + p.t);
            w.viaDm("lumen_dsu_blobs", bl, null, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)), p.blobsImage);
            // ---- lumen_gapps_addon_t: the add-on image of the check (its sha256 is in the confirmed plan id)
            l.step("google", ++n, total);
            if (p.gappsFile != null) {
                Lp.Placement gp = p.lp.placed.get(Google.PART + p.t);
                w.viaDmFile("lumen_dsu_gapps", gp, p.gappsFile, p.gappsLayout.bytes(), p.gappsSha);
            } else say("Google services: " + (p.googleOffer != null && p.googleOffer.kind == GoogleKind.BUILT_IN ? "inside the image" : "not chosen"));

            // ---- the new table for metadata slot t, both copies, then the data through the new table
            l.step("table", ++n, total);
            tableWritten = true;
            w.put(sup, p.lp.primaryOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (primary)");
            w.put(sup, p.lp.backupOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (backup)");
            if (w.real) {
                try (Blk b = d.open(sup, false)) {
                    byte[] head = b.read(0, p.head.length);
                    for (boolean backup : new boolean[] {false, true}) {
                        Lp.Metadata nm = Lp.readSlot(head, p.lp.targetSlot, backup);
                        if (!nm.sha256.equals(p.lp.newTableSha256)) throw new Failure("table", "the new table reads back differently", true);
                        if (!Lp.readSlot(head, p.si, backup).sha256.equals(p.lp.sourceTableSha256)) throw new Failure("table", "the RUNNING table changed", false);
                    }
                    Lp.Metadata nm = Lp.readSlot(head, p.lp.targetSlot, false);
                    w.checkThroughTable(nm, "system" + p.t, p.sourceBytes, srcSha);
                    w.checkThroughTable(nm, Profile.BLOBS + p.t, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)));
                    if (p.gappsFile != null) w.checkThroughTable(nm, Google.PART + p.t, p.gappsLayout.bytes(), p.gappsSha);
                    else if (nm.find(Google.PART + p.t) != null) throw new Failure("table", Google.PART + p.t + " in the new table without Google services", true);
                } catch (Lp.LpException e) {
                    throw new Failure("table", "the new table does not parse back: " + e.getMessage(), true);
                }
            }

            // ---- data wipe request, then slot t active
            l.step("wipe", ++n, total);
            byte[] bcb = Misc.bcbWipe("lumen-dsu-install");
            bcbWritten = true;
            w.put(misc, 0, bcb, "misc: recovery --wipe_data request");

            l.step("activate", ++n, total);
            if (w.real) {
                // slot t becomes usable only with its XGIMI set read equal to the running slot's again
                String fwBad = p.copy.isEmpty() ? null : fwCopy(w, misc).verifyEqual(p.fw);
                if (fwBad != null) throw new Failure("slots", "the XGIMI files before the switch: " + fwBad, true);
                Misc.Bcab before = readBcab(misc);
                if (!d.hal().setActive(p.ti)) {
                    // a "no" (or a timeout) of the HAL is no proof that nothing changed: make sure
                    boolean back = backToStock(p, misc);
                    if (!back) keep = true;   // slot t may be active: keep its verified table and the wipe request
                    throw new Failure("activate", "the boot HAL refused setActiveBootSlot(" + p.ti + "); stock slot active again: " + back, back);
                }
                Misc.Bcab after = readBcab(misc);
                String bad = Misc.checkSwitched(before, after, p.ti, p.si);
                if (bad != null) {
                    // back to stock: stock active again, slot t unbootable again (the wipe request is taken back by undo)
                    boolean back = backToStock(p, misc);
                    if (!back) keep = true;   // slot t may still be active: keep its verified table and the wipe request
                    throw new Failure("activate", "after the slot switch: " + bad + " (" + after.describe() + "); stock slot active again: " + back, back);
                }
                keep = true;   // slot t active and verified: the install is complete, nothing is taken back after this
                w.g.switched = true;
                say("slot " + p.t.substring(1) + " active: " + after.describe());
                if (p.fw != null) for (FwPlan.Part x : p.fw.parts) if (x.post != null) say(bootAreaNow(x.post));
            } else {
                say("WOULD: boot HAL setActiveBootSlot(" + p.ti + "); expected " + Misc.afterSetActive(p.bcab, p.ti, p.si).describe());
                w.g.switched = true;   // the dry run goes on as the install would after a verified switch
            }
            // ---- the statistics choice of the install screen for the installed system's first start (lumen-privacy
            // Choice, misc + 48 KiB): lumen_carry.sh choice reads it there before anything could be sent and zeroes it.
            // Only now (install committed); a failure here is told, never a failed install.
            String stats = d.prop(STATS_CHOICE);
            if ("0".equals(stats) || "1".equals(stats)) {
                try {
                    w.put(misc, Choice.MISC_OFFSET, Choice.miscBlock("1".equals(stats)), "misc: the statistics choice " + stats);
                } catch (Exception e) {
                    say("the statistics choice was not kept: " + e.getMessage());
                }
            }
            // ---- 1.0.10-beta6: the stock slot's vbmeta with verification off too, only now (install committed): the
            // first update goes to slot s and must boot. Same bytes but the 4 flag bytes; stock starts with it.
            // A failure here leaves the beta5 layout (stock vbmeta verifies, updates refused by the updater), no undo.
            if (p.vbmetaStockNew != null) {
                try {
                    w.put(d.byName(Profile.VBMETA + p.s), 0, p.vbmetaStockNew, "vbmeta" + p.s + " (flags " + Avb.flags(p.vbmetaStockNew)
                            + ": updates to slot " + p.s.substring(1) + " boot; stock still starts)");
                } catch (IOException | Failure x) {
                    say("WARNING: vbmeta" + p.s + " not changed (" + x.getMessage() + "): Lumen OS runs, updates stay refused"
                            + " until vbmeta" + p.s + " has flags 3");
                }
            }

            // ---- the DSU: wipe it (the data wipe removes it anyway)
            l.step("dsu", ++n, total);
            if (w.real) {
                Device.Result r = d.gsiTool("wipe");
                if (r.rc != 0) {
                    Device.Result r2 = d.gsiTool("disable");
                    say("gsi_tool wipe failed (" + r.rc + "), disable: " + r2.rc + " (the data wipe removes the DSU anyway)");
                } else say("DSU scheduled for removal (gsi_tool wipe)");
            } else say("WOULD: gsi_tool wipe");
            d.sync();
            say(w.real ? "DONE: restart now. The projector wipes its data once and starts Lumen OS from slot " + p.t.substring(1)
                    : "DRY RUN DONE: nothing was written");
            return p;
        } catch (Failure f) {
            undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            throw f;
        } catch (IOException | RuntimeException e) {
            undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            throw new Failure("io", e.getClass().getSimpleName() + ": " + e.getMessage(), !keep);
        } finally {
            d.unmountAll();
            d.dmDelete("lumen_dsu_system");
            d.dmDelete("lumen_dsu_blobs");
            d.dmDelete("lumen_dsu_gapps");
            d.dmDelete("lumen_dsu_check");
        }
    }

    /**
     * An update of the stock that was begun for slot t and never applied ends here, before its space is written, the way libsnapshot cancels it
     * when the next one begins (TryCancelUpdate, RemoveAllUpdateState). Left alone, its status files would name copies that the new table does
     * not have, and the recovery, which maps every snapshot before it wipes the data, would refuse the wipe (HandleImminentDataWipe). When the install stops
     * after this, the stock starts as before and begins its update anew.
     */
    private void endBegunUpdate(Writer w, Plan p) throws IOException, Failure {
        for (String f : p.ending) {
            w.g.allowEnding(f);
            if (w.real) d.endUpdateFile(f);
        }
        if (p.ending.isEmpty()) return;
        String what = "the XGIMI update that was begun for slot " + p.t.substring(1) + " (" + String.join(", ", p.ending) + ")";
        if (!w.real) { say("WOULD: end " + what); return; }
        d.sync();
        Snapshots.Update now = Snapshots.read(d, p.vab.status(p.si));
        String doubt = now.state != UpdateState.NONE ? "its state is still " + now.stateName() : Snapshots.doubt(d, now, p.t);
        if (doubt != null) throw new Failure("leftover", what + " did not end: " + doubt, true);
        say("ended " + what);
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
    String stockRecord(Plan p, Lp.Metadata st, String sup) throws IOException {
        Lp.Partition sp = st.find(Profile.SYSTEM + p.s);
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
        try (Blk b = d.open(sup, false)) {
            head = b.read(first.targetData * 512L, 4096);
        }
        return "stock_slot=" + p.s + "\nstock_system=" + first.targetData + ":" + Bin.hex(Bin.sha256(head))
                + "\nstock_table=" + tab + ":" + Bin.hex(Bin.sha256(hdr)) + "\n";
    }

    /**
     * Stock active again and slot t unbootable, judged by the A/B block read back (the HAL's exit codes are no proof):
     * slot t tries 0 and not successful (MBOOT and AOSP skip it), the stock slot successful with tries left.
     */
    boolean backToStock(Plan p, String misc) {
        if (p.ti == p.si) return false;
        d.hal().setActive(p.si);
        d.hal().setUnbootable(p.ti);
        try {
            Misc.Bcab chk = readBcab(misc);
            Misc.Slot ct = chk.slots[p.ti], cc = chk.slots[p.si];
            return ct.tries == 0 && ct.successful == 0 && cc.successful == 1 && cc.tries > 0 && cc.verityCorrupted == 0;
        } catch (IOException e) {
            return false;
        }
    }

    /** After a failure: take the wipe request back, put the old slot-t table back. Slot t stays unbootable. */
    private void undo(Plan p, Writer w, String misc, String sup, byte[] miscHead, boolean bcb, boolean table) {
        if (!w.real) return;
        if (bcb) {
            try { w.put(misc, 0, miscHead, "misc: wipe request taken back"); } catch (Exception e) { say("UNDO misc failed: " + e.getMessage()); }
        }
        if (table) {
            try {
                w.put(sup, p.lp.primaryOffset, Bin.slice(p.head, (int) p.lp.primaryOffset, p.lp.metadataMaxSize), "LP slot " + p.lp.targetSlot + " primary restored");
                w.put(sup, p.lp.backupOffset, Bin.slice(p.head, (int) p.lp.backupOffset, p.lp.metadataMaxSize), "LP slot " + p.lp.targetSlot + " backup restored");
            } catch (Exception e) {
                say("UNDO table failed: " + e.getMessage());
            }
        }
        d.sync();
    }

    Misc.Bcab readBcab(String misc) throws IOException {
        try (Blk m = d.open(misc, false)) {
            return Misc.decode(m.read(Misc.BCAB_OFFSET, Misc.BCAB_SIZE));
        } catch (IllegalArgumentException e) {
            throw new IOException("A/B block: " + e.getMessage());
        }
    }

    byte[] readAll(String path, int n) throws IOException {
        try (Blk b = d.open(path, false)) {
            return b.read(0, n);
        }
    }

    /**
     * The user's consent to the copy of the XGIMI files, for exactly this plan: the app sets it to the plan id with the
     * install request, the root wrapper hands it to RootMain install, a new check keeps it only for the same plan.
     */
    public static final String FW_CONSENT = "sys.lumen.dsu.fwcopy";
    /** the statistics switch of the install screen, 0 or 1 (2026-12-15): kept in misc for the installed system */
    public static final String STATS_CHOICE = "sys.lumen.dsu.stats";
    /** How many XGIMI files the plan copies, for the app's consent dialog (FwConsent: "0" = nothing, no question). */
    public static final String FW_PLAN = "sys.lumen.dsu.fwcopy_plan";

    /** the consent this install was started with (install()) */
    String fwConsentId = "";

    boolean fwConsent(Plan p) { return p.id != null && p.id.equals(fwConsentId); }

    /**
     * The eMMC boot areas for the first-stage copy: by-name links resolved, EXT_CSD[179] from the kernel's debugfs (read
     * live this way on the HB trial), force_ro in sysfs (cleared only for the plan's own target area, through the write
     * guard; w null or a dry run: nothing written), files only under /vendor.
     */
    BootAreas bootAreas(Writer w) {
        return new BootAreas() {
            @Override public String node(String name) throws IOException { return new File(d.realPath(d.byName(name))).getName(); }

            @Override public int partitionConfig(String disk) throws IOException {
                String card = new File(d.realPath("/sys/block/" + disk + "/device")).getName();
                int c = card.indexOf(':');
                if (c <= 0) throw new IOException("/sys/block/" + disk + "/device is " + card);
                return BootAreas.parseExtCsd(new String(d.readFile("/sys/kernel/debug/" + card.substring(0, c) + "/" + card + "/ext_csd"),
                        java.nio.charset.StandardCharsets.US_ASCII));
            }

            @Override public boolean readOnly(String node) throws IOException {
                return "1".equals(new String(d.readFile("/sys/block/" + node + "/force_ro"), java.nio.charset.StandardCharsets.US_ASCII).trim());
            }

            @Override public void setReadOnly(String node, boolean ro) throws IOException {
                if (w == null || !w.real) throw new IOException("refused force_ro of " + node + " (read only)");
                if (!ro) {
                    try {
                        w.g.allowWritable(node);
                    } catch (Failure f) {
                        throw new IOException(f.getMessage());
                    }
                }
                d.writeSys("/sys/block/" + node + "/force_ro", ro ? "1" : "0");
            }

            @Override public byte[] vendorFile(String path) throws IOException {
                if (!path.startsWith("/vendor/")) throw new IOException(path + " is no file of the vendor");
                return d.readFile(path);
            }
        };
    }

    /** the report line of the eMMC boot area EXT_CSD[179] enables now (read only) */
    String bootAreaNow(org.lumen.fwcopy.PostWrite pw) {
        try {
            int pc = bootAreas(null).partitionConfig(pw.disk());
            return "EXT_CSD[179] of " + pw.disk() + " now 0x" + Integer.toHexString(pc) + ": boot area " + BootAreas.bootEnable(pc) + " starts the projector";
        } catch (IOException e) {
            return "EXT_CSD[179] of " + pw.disk() + " cannot be read now: " + e.getMessage();
        }
    }

    /**
     * The shared copy over this projector: partitions by name through the write guard (w null: read only), slot t
     * unbootable through the boot HAL read back in misc, the journal in the DSU's own /data, the eMMC boot areas of the
     * first-stage copy ({@link #bootAreas}).
     */
    FwCopy fwCopy(Writer w, String misc) {
        Blocks blocks = new Blocks() {
            @Override public boolean exists(String name) { return d.exists(d.byName(name)); }

            @Override public Handle open(String name, boolean write) throws IOException {
                String path = d.byName(name);
                if (write && (w == null || !w.real)) throw new IOException("refused a write: " + name + " (read only)");
                Blk b = d.open(path, write);
                return new Handle() {
                    @Override public long size() throws IOException { return b.size(); }

                    @Override public void read(long off, byte[] buf, int o, int n) throws IOException { b.readFully(off, buf, o, n); }

                    @Override public void write(long off, byte[] buf, int o, int n) throws IOException {
                        try {
                            w.g.allow(path, off, n);
                        } catch (Failure f) {
                            throw new IOException(f.getMessage());
                        }
                        b.write(off, buf, o, n);
                    }

                    @Override public void sync() throws IOException { b.sync(); }

                    @Override public void close() throws IOException { b.close(); }
                };
            }
        };
        Halves halves = half -> {
            if (w == null || !w.real) return false;
            try {
                w.g.unbootable(half);
            } catch (Failure f) {
                throw new IOException(f.getMessage());
            }
            Misc.Slot now = readBcab(misc).slots[half];
            if (now.tries == 0 && now.successful == 0) return true;   // the install's own step did it already
            if (!d.hal().setUnbootable(half)) return false;
            now = readBcab(misc).slots[half];
            return now.tries == 0 && now.successful == 0;
        };
        Journal journal = new Journal.OnFile(new File(d.workDir(), "fwcopy.state"));
        return new FwCopy(blocks, halves, journal, new FwCopy.Log() {
            @Override public void line(String s) { say(s); }

            @Override public void progress(long done, long total) { l.progress(done, total); }
        }, bootAreas(w));
    }

    /**
     * Read only, on any system with root (stock or a trial): the XGIMI set of this projector, both slots hashed, and
     * the dry run of a copy (every read of the real one, every write a WOULD line). Returns the plan, null when this
     * projector has no set.
     */
    public FwPlan fwDry() throws IOException {
        String m = d.prop("ro.boot.xgimi.modelname");
        if (m.isEmpty()) m = d.prop("ro.xgimi.modelname");
        FwModel fm = FwModel.of(m);
        String s = d.prop("ro.boot.slot_suffix");
        if (fm == null || (!"_a".equals(s) && !"_b".equals(s))) { say("no XGIMI set for model " + m + " slot '" + s + "'"); return null; }
        FwSet set = FwSet.of(fm, d.list(d.byName("")));
        for (FwSet.Entry e : set.entries) say("SET\t" + e.name + "\t" + e.verdict + "\t" + e.why);
        FwCopy fc = fwCopy(null, null);
        FwPlan p = fc.plan(set, s, "_a".equals(s) ? "_b" : "_a", new HashMap<>());
        for (String line : p.report()) say(line);
        say("plan " + p.id());
        say("dry run: " + fc.run(p, Mode.DRY, true));
        return p;
    }

    /**
     * The write guard (2026-11-11, Z9X live): every block-device write and every boot HAL change of an install is
     * checked here against the confirmed plan BEFORE anything is opened, in the dry run too, so a wrong profile, a
     * wrong plan or a code path that was never meant to write is refused with nothing written. Allowed, and nothing
     * else: misc bytes 0..2047 (the BCB), the two copies of slot t's LP metadata in super (never a byte of the
     * running slot's metadata), vbmeta_t, the planned copies of the XGIMI set into slot t (apps/core/lumen-fwcopy:
     * only a partition of this check's plan, inside its size, never a {@link Profile#NEVER_WRITE} name; the first boot
     * stage rom_emmc_boot_t only as the plan's copy of the running vendor's file, its area made writable only through
     * {@link #allowWritable}, never an mmcblk name), the dm-linear devices lumen_dsu_system / _blobs /
     * _gapps over exactly their planned extents in free space (the space of stale COW partitions the plan clears counts
     * as free), vbmeta_s only after slot t read back active (the image's updates go to the stock slot); the boot HAL
     * may mark only slot t unbootable; the only
     * device-mapper device of stock that may be unmapped is a stale COW partition the plan clears (allowUnmap); in /metadata/ota
     * only the files of an update that was begun for slot t and never applied (allowEnding).
     * Anything of the stock slot s, boot / vendor / recovery / mboot / GPT / uenv / calibration / project_id: refused.
     */
    final class WriteGuard {
        final Plan p;
        /** slot t read back active (install), or the dry run past its WOULD line for the switch */
        boolean switched;

        WriteGuard(Plan p) { this.p = p; }

        /** null when this write is in the plan, else why not */
        String why(String path, long off, long len) {
            if (p.profile == null || p.lp == null || p.s == null || p.t == null || p.s.equals(p.t)) return "no confirmed plan";
            if (off < 0 || len <= 0) return "odd write " + off + "+" + len;
            String bn = d.byName(""), mp = d.mapper("");
            if (path.startsWith(mp)) {
                String n = path.substring(mp.length());
                return n.equals("lumen_dsu_system") || n.equals("lumen_dsu_blobs") || n.equals("lumen_dsu_gapps") ? null
                        : "device-mapper device " + n + " is not one of the install's own";
            }
            if (!path.startsWith(bn)) return path + " is not a partition by name";
            String name = path.substring(bn.length());
            String base = name.endsWith("_a") || name.endsWith("_b") ? name.substring(0, name.length() - 2) : name;
            if (Profile.NEVER_WRITE.contains(base) || base.startsWith("mmcblk"))
                return name + " is never written by this installer";
            if (name.equals("misc")) return off == 0 && len <= Misc.BCB_SIZE || off == Choice.MISC_OFFSET && len == Choice.MISC_SIZE ? null
                    : "misc: only the boot request (bytes 0..2047) and the statistics choice (48 KiB, 64 bytes)";
            if (name.equals("super")) {
                if (p.lp.targetSlot != p.ti || p.lp.sourceSlot != p.si) return "super: the plan's metadata slots are wrong";
                if (len > p.lp.metadataMaxSize) return "super: " + len + " bytes > one metadata copy";
                if (off != p.lp.primaryOffset && off != p.lp.backupOffset) return "super: only slot " + p.lp.targetSlot + "'s LP metadata";
                try {
                    Lp.Geometry g = Lp.geometry(p.head);
                    for (int sl = 0; sl < g.slotCount; sl++) {
                        if (sl == p.ti) continue;
                        for (long o : Lp.slotOffsets(g, sl)) if (off < o + g.maxSize && o < off + len) return "super: overlaps metadata slot " + sl;
                    }
                    for (long o : Lp.slotOffsets(g, p.ti)) if (off == o) return null;
                } catch (Lp.LpException e) {
                    return "super: " + e.getMessage();
                }
                return "super: not at a metadata copy of slot " + p.ti;
            }
            if (name.equals(Profile.VBMETA + p.t)) return off == 0 ? null : "vbmeta" + p.t + ": only the whole header";
            if (name.equals(Profile.VBMETA + p.s))
                return !switched ? "vbmeta" + p.s + " of stock: only after slot " + p.t.substring(1) + " read back active"
                        : p.vbmetaStockNew == null ? "vbmeta" + p.s + " of stock is not in the plan (flags 3 already)"
                        : off == 0 ? null : "vbmeta" + p.s + ": only the header";
            if (name.endsWith(p.s)) return name + " belongs to the stock slot " + p.s.substring(1);
            if (name.endsWith(p.t) && p.copy.contains(base) && p.fwSet != null && p.fwSet.copy().contains(base)) {
                FwPlan.Part x = p.fw == null || !p.fw.copyNames().contains(base) ? null : p.fw.part(base);
                return x != null && off + len <= x.bytes ? null : name + ": outside the planned copy";
            }
            return name + " is not in the plan";
        }

        void allow(String path, long off, long len) throws Failure {
            String w = why(path, off, len);
            if (w != null) throw new Failure("guard", "refused a write outside the plan: " + w, !switched);
        }

        /** dm-linear for writing: one of the install's own names over exactly its planned extent */
        void allowDm(String name, List<long[]> ex) throws Failure {
            String part = name.equals("lumen_dsu_system") ? Profile.SYSTEM : name.equals("lumen_dsu_blobs") ? Profile.BLOBS
                    : name.equals("lumen_dsu_gapps") ? Google.PART : null;
            if (part == null) throw new Failure("guard", "refused a writable device-mapper device " + name, !switched);
            Lp.Placement pl = p.lp == null ? null : p.lp.placed.get(part + p.t);
            if (pl == null || ex.size() != 1 || ex.get(0)[0] != pl.startSector || ex.get(0)[1] != pl.numSectors)
                throw new Failure("guard", "refused " + name + ": not exactly the planned extent of " + part + p.t, !switched);
            try {   // never over an extent the running slot's table names (stock system_s, vendor_s, ...)
                Lp.Metadata st = Lp.readSlot(p.head, p.si, false);
                for (Lp.Partition q : st.parts) {
                    // a stale COW partition this plan clears (unmapped before any write): its space is the plan's
                    if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;
                    for (Lp.Extent e : q.extents)
                        if (pl.startSector < e.targetData + e.numSectors && e.targetData < pl.startSector + pl.numSectors)
                            throw new Failure("guard", "refused " + name + ": overlaps " + q.name + " of the running slot", !switched);
                }
            } catch (Lp.LpException e) {
                throw new Failure("guard", "refused " + name + ": " + e.getMessage(), !switched);
            }
        }

        /**
         * The only device-mapper change outside the install's own devices: a stale COW partition this plan clears
         * (Lp.Plan.cleared), a -cow partition of the running slot in the running table's cow group, as libsnapshot's
         * UnmapAndDeleteCowPartition unmaps it. Every other name (a stock system_s / vendor_s, a snapshot device) refused.
         */
        void allowUnmap(String name) throws Failure {
            String why;
            if (p.lp == null || !p.lp.cleared.contains(name)) why = name + " is not a leftover this plan clears";
            else if (!name.endsWith(p.s + Snapshots.COW)) why = name + " is not a COW partition of the stock slot " + p.s.substring(1);
            else {
                try {
                    Lp.Partition q = Lp.readSlot(p.head, p.si, false).find(name);
                    why = q != null && Snapshots.COW_GROUP.equals(q.group) ? null : name + " is not in the cow group of the running table";
                } catch (Lp.LpException e) {
                    why = e.getMessage();
                }
            }
            if (why != null) throw new Failure("guard", "refused to unmap " + why, true);
        }

        /** /metadata/ota: only the files that end the begun update of this plan ({@link Plan#ending}), of slot t and before the switch */
        void allowEnding(String path) throws Failure {
            String why = switched ? "the switch is done" : p.update == null || !p.update.begun() || !p.ending.contains(path) ? "is not of an update that this plan ends"
                    : !Snapshots.endable(path) ? "is no file of an update" : path.startsWith(Snapshots.SNAPSHOTS) && !path.endsWith(p.t) ? "is not of slot " + p.t.substring(1) : null;
            if (why != null) throw new Failure("guard", "refused to end " + path + ": " + why, !switched);
        }

        /**
         * force_ro 0 only for the eMMC boot area of slot t that this plan writes the first stage into (a post-install
         * write of the model's data, in the plan's copy), never the running slot's area, never after the switch
         */
        void allowWritable(String node) throws Failure {
            String why = null;
            if (switched) why = "the switch is done";
            else if (p.fw == null || p.s == null || p.t == null || p.s.equals(p.t)) why = "no confirmed plan";
            else {
                boolean planned = false;
                for (FwPlan.Part x : p.fw.toCopy())
                    if (x.post != null && p.copy.contains(x.name) && x.post.node(p.t).equals(node) && !x.post.node(p.s).equals(node)) planned = true;
                if (!planned) why = node + " is not the first-stage area of slot " + p.t.substring(1) + " in this plan";
            }
            if (why != null) throw new Failure("guard", "refused to make " + node + " writable: " + why, !switched);
        }

        /** the boot HAL may mark only slot t unbootable, never the stock slot */
        void unbootable(int slot) throws Failure {
            if (slot != p.ti || slot == p.si) throw new Failure("guard", "refused to mark slot " + slot + " unbootable (the stock slot is " + p.si + ")", true);
        }
    }

    /** Every write: real -> write, sync, read back and compare; dry -> one WOULD line. The guard checks both first. */
    final class Writer {
        final boolean real;
        final WriteGuard g;

        Writer(boolean real, WriteGuard g) { this.real = real; this.g = g; }

        void put(String path, long off, byte[] data, String what) throws IOException, Failure {
            g.allow(path, off, data.length);
            if (!real) { say("WOULD: write " + what + " (" + data.length + " bytes at " + off + " of " + path + ")"); return; }
            try (Blk b = d.open(path, true)) {
                b.write(off, data, 0, data.length);
                b.sync();
            }
            try (Blk b = d.open(path, false)) {
                if (!Arrays.equals(b.read(off, data.length), data)) throw new Failure("write", what + ": read-back differs", false);
            }
            say("written: " + what);
        }

        void saveFile(File f, byte[] data) throws IOException {
            if (!real) { say("WOULD: back up " + f.getName()); return; }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write(data);
                o.getFD().sync();
            }
        }

        void savePartition(String path, File f) throws IOException {
            if (!real) { say("WOULD: back up " + f.getName()); return; }
            long n = d.size(path);
            try (Blk b = d.open(path, false); java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                byte[] buf = new byte[1 << 20];
                for (long off = 0; off < n; ) {
                    int k = (int) Math.min(buf.length, n - off);
                    b.readFully(off, buf, 0, k);
                    o.write(buf, 0, k);
                    off += k;
                }
                o.getFD().sync();
            }
        }

        /** Write n bytes (from a device, or data) into a dm-linear device over pl only, then read it back. */
        void viaDm(String name, Lp.Placement pl, String from, long n, String wantSha, byte[] data) throws IOException, Failure {
            if (n > pl.bytes()) throw new Failure("plan", name + ": " + n + " bytes do not fit the planned " + pl.bytes(), true);
            List<long[]> ex = new ArrayList<>();
            ex.add(new long[] {pl.startSector, pl.numSectors});
            g.allowDm(name, ex);
            g.allow(d.mapper(name), 0, n);
            if (!real) { say("WOULD: dm-linear " + name + " = super sectors " + pl.startSector + "+" + pl.numSectors + ", write " + mib(n) + " MiB"); return; }
            String dev = d.dmCreate(name, ex, false);
            try {
                if (d.size(dev) != pl.bytes()) throw new Failure("plan", name + " is " + d.size(dev) + " bytes, planned " + pl.bytes(), true);
                if (data != null) {
                    try (Blk b = d.open(dev, true)) {
                        b.write(0, data, 0, data.length);
                        b.sync();
                    }
                } else {
                    String got = stream(from, dev, 0, n, l::progress);
                    if (!got.equals(wantSha)) throw new Failure("system", "the running image changed while copying", true);
                }
                try (Blk b = d.open(dev, false)) {
                    if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Failure(name, "read-back differs", true);
                }
                say("written: " + name + " (" + mib(n) + " MiB at sector " + pl.startSector + ")");
            } finally {
                d.dmDelete(name);
            }
        }

        /** Write the n bytes of a file of the DSU's /data (the add-on image) into a dm-linear device over pl, read back. */
        void viaDmFile(String name, Lp.Placement pl, File from, long n, String wantSha) throws IOException, Failure {
            if (pl == null) throw new Failure("plan", name + ": no planned extent", true);
            if (n > pl.bytes()) throw new Failure("plan", name + ": " + n + " bytes do not fit the planned " + pl.bytes(), true);
            if (from.length() != n) throw new Failure("google", name + ": the add-on image has " + from.length() + " bytes, planned " + n, true);
            List<long[]> ex = new ArrayList<>();
            ex.add(new long[] {pl.startSector, pl.numSectors});
            g.allowDm(name, ex);
            g.allow(d.mapper(name), 0, n);
            if (!real) { say("WOULD: dm-linear " + name + " = super sectors " + pl.startSector + "+" + pl.numSectors + ", write " + mib(n) + " MiB"); return; }
            String dev = d.dmCreate(name, ex, false);
            try {
                if (d.size(dev) != pl.bytes()) throw new Failure("plan", name + " is " + d.size(dev) + " bytes, planned " + pl.bytes(), true);
                MessageDigest md = Bin.sha256();
                byte[] buf = new byte[1 << 20];
                try (Blk a = new Blk.Raf(from.getPath(), false, 0); Blk b = d.open(dev, true)) {
                    for (long o = 0; o < n; ) {
                        int k = (int) Math.min(buf.length, n - o);
                        a.readFully(o, buf, 0, k);
                        md.update(buf, 0, k);
                        b.write(o, buf, 0, k);
                        o += k;
                        l.progress(o, n);
                    }
                    b.sync();
                }
                if (!Bin.hex(md.digest()).equals(wantSha)) throw new Failure("google", "the add-on image changed after the check", true);
                try (Blk b = d.open(dev, false)) {
                    if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Failure(name, "read-back differs", true);
                }
                say("written: " + name + " (" + mib(n) + " MiB at sector " + pl.startSector + ")");
            } finally {
                d.dmDelete(name);
            }
        }

        /** Map a partition through the table just written (read-only) and compare its content once more. */
        void checkThroughTable(Lp.Metadata nm, String part, long n, String wantSha) throws IOException, Failure {
            Lp.Partition q = nm.find(part);
            if (q == null) throw new Failure("table", part + " missing from the new table", true);
            List<long[]> ex = new ArrayList<>();
            for (Lp.Extent e : q.extents) ex.add(new long[] {e.targetData, e.numSectors});
            String dev = d.dmCreate("lumen_dsu_check", ex, true);
            try (Blk b = d.open(dev, false)) {
                if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Failure("table", part + " through the new table differs", true);
            } finally {
                d.dmDelete("lumen_dsu_check");
            }
            say("checked through the new table: " + part);
        }

        /** Copy n bytes; returns the sha256 of what was read. */
        String stream(String from, String to, long off, long n, Avb.Progress pr) throws IOException, Failure {
            g.allow(to, 0, n);
            MessageDigest md = Bin.sha256();
            byte[] buf = new byte[1 << 20];
            try (Blk a = d.open(from, false); Blk b = d.open(to, true)) {
                for (long o = 0; o < n; ) {
                    int k = (int) Math.min(buf.length, n - o);
                    a.readFully(off + o, buf, 0, k);
                    md.update(buf, 0, k);
                    b.write(o, buf, 0, k);
                    o += k;
                    if (pr != null) pr.at(o, n);
                }
                b.sync();
            }
            return Bin.hex(md.digest());
        }
    }

    static List<String> concat(List<String> a, List<String> b) {
        List<String> r = new ArrayList<>(a);
        r.addAll(b);
        return r;
    }

    static long mib(long b) { return (b + (1 << 20) - 1) >> 20; }

    /** the copies of an update in the old table of slot t that no device maps */
    private java.util.Set<String> oldCopies(Plan p) { return Snapshots.staleOld(d, slotOrNull(p.head, p.ti, false), slotOrNull(p.head, p.ti, true)); }

    /** a metadata copy of super's head, or null when it does not parse (an empty or never-written copy) */
    static Lp.Metadata slotOrNull(byte[] head, int slot, boolean backup) {
        try {
            return Lp.readSlot(head, slot, backup);
        } catch (Lp.LpException e) {
            return null;
        }
    }

    static String firstLine(String s) {
        String t = s.trim();
        int k = t.indexOf('\n');
        return k < 0 ? t : t.substring(0, k);
    }
}
