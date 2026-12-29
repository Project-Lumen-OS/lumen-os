// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;

import org.lumen.fwcopy.FwPlan;

/**
 * Install Lumen OS from a DSU try into the INACTIVE A/B slot, without a computer. Lumen runs as the DSU on top of
 * the projector's stock system (ro.gsid.image_running=1); the stock slot s stays as it is and remains the fallback.
 *
 * <p>{@link #check} is read-only ({@link Planner}) and returns a {@link Plan} with every check and a plan id. {@link #install} runs that plan only when the caller
 * passes the same plan id (the one the user saw and confirmed) and re-checks everything first. The run itself is {@link Install}. Order of the writes,
 * all on the target slot t, each read back:
 * <ol>
 * <li>slot t is marked unbootable through the boot HAL (a half-written t is never tried by MBOOT),</li>
 * <li>an update of the stock that was begun for slot t and never applied is ended, as Android does it before the next one,</li>
 * <li>backups of what is overwritten go to the DSU's own /data (for a retry; they are lost with the wipe),</li>
 * <li>the XGIMI set (vendors/xgimi/modules/lumen-fwcopy: what XGIMI's own update writes into the other slot) is copied s -> t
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
 *
 * <p>A projector with one half has no slot t: {@link Spare} says what is written there, {@link SpareCheck} asks and {@link SpareInstall} runs.
 */
public final class Engine {
    public interface Listener {
        void step(String id, int n, int total);

        void progress(long done, long total);

        void line(String s);
    }

    /** X50: the last read of the stock eye-protection switch, published by org.lumen.x50.projector ("1" on, "0" off). */
    public static final String EYE_PROP = "sys.lumen.eye";

    public static final class Failure extends Exception {
        public final String step;
        public final boolean stockSafe;

        Failure(String step, String m, boolean stockSafe) { super(m); this.step = step; this.stockSafe = stockSafe; }
    }

    final Device d;
    final Listener l;

    public Engine(Device d, Listener l) {
        this.d = d;
        this.l = new Listener() {                                    // whoever follows the install, and every line also in the log
            @Override public void step(String id, int n, int total) { if (l != null) l.step(id, n, total); }

            @Override public void progress(long done, long total) { if (l != null) l.progress(done, total); }

            @Override public void line(String s) {
                if (l != null) l.line(s);
                d.log(s);
            }
        };
    }

    /** The checks of {@link Planner}; its plan is the one to show and to confirm. */
    public Plan check() { return check(false); }

    /**
     * probe=true: the same read-only checks on a system that is NOT a DSU try (the first live step on the HB: the
     * adapters, the live LP table, misc, slots, vbmeta and HAL on the real unit). A probe never yields a plan id, so
     * nothing can be installed from it.
     */
    public Plan check(boolean probe) { return new Planner(d, l, probe).check(); }

    /** The model code of this projector, "" unknown. */
    static String model(Device d) {
        String m = d.prop("ro.boot.xgimi.modelname");
        return m.isEmpty() ? d.prop("ro.xgimi.modelname") : m;
    }

    /**
     * May a real install run on this projector: null = yes, else why not. Only a LIVE row of (model code, stock version) in
     * {@link Revisions} writes; no switch opens the rest.
     */
    public String writeGate(Profile pr) {
        String m = model(d);
        String v = Revisions.stockVersion(d);
        Revisions.Row r = Revisions.lookup(pr.id, m, v);
        if (r == null) return pr.name + ": projector " + m + " is not in its support table";
        if (r.verdict != RevisionVerdict.LIVE)
            return r.label + ": " + m + " on stock " + (v.isEmpty() ? "of unknown version" : v) + " is not cleared for a real install ("
                    + r.note + "); cleared: " + String.join(", ", Revisions.live(pr.id));
        return null;
    }

    /** sys.lumen.dsu.live for the app: a real install of this plan may run (a LIVE row of its projector). */
    public boolean realAllowed(Plan p) { return p.profile != null && writeGate(p.profile) == null; }

    // ===================================================================================== install

    public static final String[] STEPS = {"check", "verify", "unbootable", "backup", "slots", "vbmeta", "system", "blobs",
            "google", "table", "wipe", "activate", "dsu"};
    /** those of a projector with one half ({@link SpareInstall}) */
    static final String[] SPARE_STEPS = {"check", "verify", "backup", "system", "table", "wipe", "activate", "dsu"};

    /**
     * Run the plan the user confirmed. copyConsent: the plan id the user allowed the copy of the XGIMI files for, carried
     * by the install request itself (FwConsent.request), so no other step can take it away. real=false: every read and
     * check runs, every write is reported as WOULD and skipped (the same path the tests take before the real one).
     * Returns the plan that ran.
     */
    public Plan install(String confirmedId, String copyConsent, boolean real) throws Failure {
        l.step(STEPS[0], 1, STEPS.length);
        Plan p = check();
        for (Check c : p.checks) l.line(c.toString());
        String why = whyNot(p, confirmedId, real);
        if (why != null) throw new Failure("check", why + "; nothing was written", true);
        // the XGIMI files are copied only with the user's consent to exactly this plan (2026-11-15); a dry run
        // only says whether it was given
        boolean copyAllowed = p.id.equals(copyConsent);
        if (!p.copy.isEmpty()) {
            String copy = "the copy of the XGIMI files (" + String.join(", ", p.copy) + ")";
            if (!real) l.line(copy + ": " + (copyAllowed ? "allowed by the user" : "not allowed yet, a real install stops here"));
            else if (!copyAllowed) throw new Failure("check", copy + " was not allowed for this plan; nothing was written", true);
        }
        (p.spare == null ? new Install(d, l, p, copyAllowed, real) : new SpareInstall(d, l, p, real)).run();
        return p;
    }

    /** null when this plan may run, else why not */
    private String whyNot(Plan p, String confirmedId, boolean real) {
        if (!p.ok()) return "the checks failed";
        if (!p.id.equals(confirmedId))
            return "the projector changed since the plan was shown (plan " + p.shortId() + ", confirmed "
                    + (confirmedId == null ? "none" : confirmedId.substring(0, Math.min(12, confirmedId.length()))) + ")";
        return real ? writeGate(p.profile) : null;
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

    /** The XGIMI set of this projector and a dry run of its copy ({@link XgimiCopy#dry}). */
    public FwPlan fwDry() throws IOException { return new XgimiCopy(d, l).dry(); }
}
