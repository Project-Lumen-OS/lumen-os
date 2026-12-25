// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Root entry point (app_process, started by the image's init service lumen_dsu_install, or by hand from adb root):
 *
 *   RootMain probe                 read-only checks, also outside a DSU try (first live step); no plan id
 *   RootMain check                 read-only checks; publishes the plan id
 *   RootMain dry PLAN_ID           the whole install without a single write (every write printed as WOULD)
 *   RootMain install PLAN_ID [FW]  the install, only with the plan id the user confirmed (sys.lumen.dsu.plan); FW = the
 *                                  plan id the user allowed the copy of the XGIMI files for (FwConsent.request)
 *   RootMain reboot                restart into the recovery wipe (only after a finished install)
 *
 * Progress for the app (all readable properties): sys.lumen.dsu.state = checking | ready | blocked | installing |
 * done | failed | failed_stock_safe; sys.lumen.dsu.step = step id; sys.lumen.dsu.fail = the failing rule (Engine.Failure.step); sys.lumen.dsu.pct = 0..100 (of the whole job);
 * sys.lumen.dsu.plan = plan id; sys.lumen.dsu.live = 1 when a real install of that plan may run; sys.lumen.dsu.fwcopy_plan =
 * the number of XGIMI files the plan copies (FwConsent); sys.lumen.dsu.model /
 * .stock / .gate = model code, stock version, Revisions verdict (publishGate); sys.lumen.dsu.google_kind / _default /
 * _plan = the Google services offer and the choice in the plan (publishGoogle; the app sets sys.lumen.dsu.google
 * before the check); sys.lumen.dsu.msg = last message; sys.lumen.dsu.beat = a new value every 2 s while an install or
 * dry run lives (main only, InstallLock.beat). Report lines in WORK/report.txt (check lines, then one PART line per
 * compared static partition and slot: size, sha256, first 4 KiB, format, stock build), log in WORK/log.txt.
 */
public final class RootMain {
    public static final String WORK = "/data/lumen_dsu";

    public static void main(String[] args) {
        System.exit(alive(new AndroidDevice(WORK), args, System.out));
    }

    /**
     * The run of a command line. An install or a dry run beats as long as it lives (sys.lumen.dsu.beat, InstallLock): the locked
     * install screen gives the keys back when it stops, so a root side that died never leaves the user on a progress screen without keys.
     */
    static int alive(Device d, String[] args, java.io.PrintStream out) {
        String cmd = args.length > 0 ? args[0] : "check";
        String id = args.length > 1 ? args[1] : null;
        String fw = args.length > 2 ? args[2] : "";
        Thread beat = "install".equals(cmd) || "dry".equals(cmd) ? InstallLock.beat(v -> d.setProp(InstallLock.BEAT_PROP, v), InstallLock.BEAT_MS) : null;
        try {
            return run(d, cmd, id, fw, out);
        } finally {
            if (beat != null) beat.interrupt();
        }
    }

    /** For the host tests: the consent to the copy as the root wrapper reads it with the request (Engine.FW_CONSENT). */
    public static int run(Device d, String cmd, String id, java.io.PrintStream out) {
        return run(d, cmd, id, d.prop(Engine.FW_CONSENT), out);
    }

    /** Returns the exit status; fw = the plan id the user allowed the copy of the XGIMI files for ("" = not allowed). */
    public static int run(Device d, String cmd, String id, String fw, java.io.PrintStream out) {
        File report = new File(d.workDir(), "report.txt");
        StringBuilder rep = new StringBuilder();
        final int[] stepN = {0, 1};
        Engine.Listener lis = new Engine.Listener() {
            long lastPct = -1;

            @Override public void step(String sid, int n, int total) {
                stepN[0] = n; stepN[1] = total;
                d.setProp("sys.lumen.dsu.step", sid);
                pct(0, 1);
            }

            @Override public void progress(long done, long total) { pct(done, total); }

            void pct(long done, long total) {
                long p = ((stepN[0] - 1) * 100L + (total > 0 ? done * 100 / total : 0)) / Math.max(stepN[1], 1);
                if (p != lastPct) { lastPct = p; d.setProp("sys.lumen.dsu.pct", Long.toString(p)); }
            }

            @Override public void line(String s) {
                out.println(s);
                rep.append(s).append('\n');
                d.setProp("sys.lumen.dsu.msg", s.length() > 90 ? s.substring(0, 90) : s);
            }
        };
        Engine e = new Engine(d, lis);
        try {
            switch (cmd) {
                case "probe": {   // read-only, also outside a DSU try; never a plan id
                    Engine.Plan p = e.check(true);
                    for (Engine.Check c : p.checks) lis.line(c.level + "\t" + c.id + "\t" + c.text);
                    parts(p, out, rep);
                    if (p.lp != null)
                        for (Lp.Placement pl : p.lp.placed.values()) lis.line("PLACE\t" + pl.name + "\t" + pl.startSector + "+" + pl.numSectors);
                    return p.ok() ? 0 : 1;
                }
                case "check": {
                    String consent = d.prop(Engine.FW_CONSENT);   // kept only when this check gives the same plan
                    d.setProp("sys.lumen.dsu.state", "checking");
                    d.setProp("sys.lumen.dsu.plan", "");
                    d.setProp("sys.lumen.dsu.live", "0");
                    d.setProp(Engine.FW_PLAN, "");
                    Engine.Plan p = e.check();
                    publishGate(d, p);
                    publishGoogle(d, p);
                    for (Engine.Check c : p.checks) lis.line(c.level + "\t" + c.id + "\t" + c.text);
                    parts(p, out, rep);
                    d.setProp(Engine.FW_CONSENT, FwConsent.kept(consent, p.ok() ? p.id : null));
                    boolean ok = p.ok() && publishPlan(d, e, p, lis);
                    end(d, report, rep, ok ? "ready" : "blocked");
                    return ok ? 0 : 1;
                }
                case "dry":
                case "install": {
                    boolean real = "install".equals(cmd);
                    d.setProp("sys.lumen.dsu.fail", "");
                    d.setProp("sys.lumen.dsu.state", "installing");
                    e.install(id, fw, real);
                    d.setProp("sys.lumen.dsu.pct", "100");
                    if (real) writeMarker(d);
                    end(d, report, rep, real ? "done" : "dry_done");
                    return 0;
                }
                case "fwcopy": {   // read-only, on stock or in a trial: the XGIMI set, both slots hashed, the dry run of a copy
                    try {
                        org.lumen.fwcopy.FwPlan p = e.fwDry();
                        return p != null && p.refusal == null ? 0 : 1;
                    } catch (IOException x) {
                        lis.line("the XGIMI set cannot be read: " + x.getMessage());
                        return 1;
                    }
                }
                case "reboot": {
                    if (!new File(d.workDir(), "installed").isFile()) { lis.line("no finished install: not restarting"); return 1; }
                    d.sync();
                    d.reboot("reboot,recovery");
                    return 0;
                }
                default:
                    lis.line("usage: RootMain probe | check | dry PLAN_ID [FW] | install PLAN_ID [FW] | fwcopy | reboot");
                    return 2;
            }
        } catch (Engine.Failure f) {
            d.setProp("sys.lumen.dsu.fail", f.step);
            lis.line("FAILED at " + f.step + ": " + f.getMessage());
            lis.line(f.stockSafe ? "The stock system is unchanged and starts as before." : "CHECK THE SLOTS: the stock slot may have been touched.");
            end(d, report, rep, f.stockSafe ? "failed_stock_safe" : "failed");
            return 1;
        } finally {
            write(report, rep.toString());
        }
    }

    /**
     * The PART lines (SlotPart.reportLine): size, sha256, first 4 KiB, format and build of every static partition the
     * check compared, both slots, then the KERNEL lines of the kernels the slot-set rule compared (Kernel.reportLine).
     * Only stdout and report.txt get them (not sys.lumen.dsu.msg, not the screen).
     */
    static void parts(Engine.Plan p, java.io.PrintStream out, StringBuilder rep) {
        List<String> lines = new ArrayList<>();
        for (SlotPart sp : p.parts.values()) lines.add(sp.reportLine());
        for (Map.Entry<String, Kernel> k : p.kernels.entrySet()) lines.add(k.getValue().reportLine(k.getKey()));
        for (String l : lines) {
            out.println(l);
            rep.append(l).append('\n');
        }
    }

    /**
     * The plan for the app: its id, whether a real install may run and how many XGIMI files it copies (the app's dialog,
     * FwConsent). Each value is read back: one that did not stick would let the app skip the question about the copy,
     * so the check is blocked instead (a line the app shows as an internal error).
     */
    static boolean publishPlan(Device d, Engine e, Engine.Plan p, Engine.Listener lis) {
        lis.line("PLAN\t" + p.id);
        String fw = FwConsent.published(p.copy);
        d.setProp("sys.lumen.dsu.plan", p.id);
        d.setProp("sys.lumen.dsu.live", e.realAllowed(p) ? "1" : "0");
        d.setProp(Engine.FW_PLAN, fw);
        if (p.id.equals(d.prop("sys.lumen.dsu.plan")) && fw.equals(d.prop(Engine.FW_PLAN))) return true;
        lis.line(Engine.FAIL + "\treport\tthe plan could not be handed to the app (sys.lumen.dsu.plan, " + Engine.FW_PLAN
                + " not kept); nothing was written");
        d.setProp("sys.lumen.dsu.plan", "");
        d.setProp("sys.lumen.dsu.live", "0");
        return false;
    }

    /**
     * For the app's own (localized) text: sys.lumen.dsu.model = the model code, .stock = the stock version ("" when
     * unknown), .gate = live | dry | refuse for a profile gated by Revisions, "" otherwise.
     */
    static void publishGate(Device d, Engine.Plan p) {
        d.setProp("sys.lumen.dsu.model", p.model == null ? "" : p.model);
        d.setProp("sys.lumen.dsu.stock", p.stock == null ? "" : p.stock);
        d.setProp("sys.lumen.dsu.gate", p.rev == null ? "" : p.rev.verdict.name().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * For the app: sys.lumen.dsu.google_kind = addon | built_in | none, .google_default = on | off (what the trial runs
     * with), .google_plan = on | off (the choice the plan id holds; "" when the check stopped before it).
     */
    static void publishGoogle(Device d, Engine.Plan p) {
        Google.Offer o = p.googleOffer;
        d.setProp(Google.KIND_PROP, o == null ? "" : o.kind.name().toLowerCase(java.util.Locale.ROOT));
        d.setProp(Google.DEFAULT_PROP, o == null ? "" : o.defaultOn ? "on" : "off");
        d.setProp(Google.PLAN_PROP, p.google == null || p.google.refusal != null ? "" : p.google.word());
    }

    /**
     * The final state of a run, after its report is on disk: the app reads report.txt as soon as the state is final
     * (live X50 1.3.38 trial 2026-11-21: the state came first, the app found no report and showed "something
     * unexpected" instead of the eye protection refusal).
     */
    static void end(Device d, File report, StringBuilder rep, String state) {
        write(report, rep.toString());
        d.setProp("sys.lumen.dsu.state", state);
    }

    static void writeMarker(Device d) {
        write(new File(d.workDir(), "installed"), "done\n");
    }

    /** Whole or not at all: a reader never sees a half-written file (written next to it, then renamed over it). */
    static void write(File f, String s) {
        File t = new File(f.getPath() + ".part");
        try (FileOutputStream o = new FileOutputStream(t)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            t.delete();
            return;
        }
        t.setReadable(true, false);
        if (!t.renameTo(f)) t.delete();
    }
}
