// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

import org.lumen.fwcopy.FwPlan;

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
 * .stock / .gate = model code, stock version, Revisions verdict; sys.lumen.dsu.google_kind / _default /
 * _plan = the Google services offer and the choice in the plan (the app sets sys.lumen.dsu.google
 * before the check); sys.lumen.dsu.msg = last message; sys.lumen.dsu.beat = a new value every 2 s while an install or
 * dry run lives (main only, InstallLock.beat). Report lines in WORK/report.txt (check lines, then one PART line per
 * compared static partition and slot: size, sha256, first 4 KiB, format, stock build), log in WORK/log.txt.
 */
public final class RootMain {
    public static final String WORK = "/data/lumen_dsu";
    private static final String PLAN = "sys.lumen.dsu.plan", LIVE = "sys.lumen.dsu.live", FAIL = "sys.lumen.dsu.fail", PCT = "sys.lumen.dsu.pct", MSG = "sys.lumen.dsu.msg";
    private static final int MSG_MAX = 90;

    public static void main(String[] args) {
        System.exit(alive(new AndroidDevice(WORK), args, System.out));
    }

    /**
     * The run of a command line. An install or a dry run beats as long as it lives (sys.lumen.dsu.beat, InstallLock): the locked
     * install screen gives the keys back when it stops, so a root side that died never leaves the user on a progress screen without keys.
     */
    static int alive(Device d, String[] args, PrintStream out) {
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

    /** Returns the exit status; fw = the plan id the user allowed the copy of the XGIMI files for ("" = not allowed). */
    static int run(Device d, String cmd, String id, String fw, PrintStream out) { return new RootMain(d, out).run(cmd, id, fw); }

    private final Device d;
    private final PrintStream out;
    private final File report;
    private final StringBuilder said = new StringBuilder();
    private final Engine engine;

    private RootMain(Device d, PrintStream out) {
        this.d = d;
        this.out = out;
        report = new File(d.workDir(), "report.txt");
        engine = new Engine(d, new Progress());
    }

    /** what the engine says, for the app and for the report */
    private final class Progress implements Engine.Listener {
        private int step, steps = 1;
        private long lastPct = -1;

        @Override public void step(String id, int n, int total) {
            step = n; steps = total;
            d.setProp("sys.lumen.dsu.step", id);
            progress(0, 1);
        }

        @Override public void progress(long done, long total) {
            long pct = ((step - 1) * 100L + (total > 0 ? done * 100 / total : 0)) / Math.max(steps, 1);
            if (pct != lastPct) { lastPct = pct; d.setProp(PCT, Long.toString(pct)); }
        }

        @Override public void line(String s) { say(s); }
    }

    private void say(String s) {
        note(s);
        d.setProp(MSG, s.length() > MSG_MAX ? s.substring(0, MSG_MAX) : s);
    }

    /** a line for stdout and report.txt only (not sys.lumen.dsu.msg, not the screen) */
    private void note(String s) {
        out.println(s);
        said.append(s).append('\n');
    }

    private int run(String cmd, String id, String fw) {
        try {
            return switch (cmd) {
                case "probe" -> probe();
                case "check" -> check();
                case "dry", "install" -> install(id, fw, "install".equals(cmd));
                case "fwcopy" -> fwcopy();
                case "reboot" -> reboot();
                default -> {
                    say("usage: RootMain probe | check | dry PLAN_ID [FW] | install PLAN_ID [FW] | fwcopy | reboot");
                    yield 2;
                }
            };
        } finally {
            write(report, said.toString());
        }
    }

    /** read-only, also outside a DSU try; never a plan id */
    private int probe() {
        Plan p = engine.check(true);
        sayChecks(p);
        if (p.lp != null) p.lp.placed.forEach((name, at) -> say("PLACE\t" + name + "\t" + at.start() + "+" + at.count()));
        return p.ok() ? 0 : 1;
    }

    private int check() {
        String consent = d.prop(Engine.FW_CONSENT);   // kept only when this check gives the same plan
        d.setProp(InstallLock.STATE_PROP, "checking");
        noPlan();
        d.setProp(Engine.FW_PLAN, "");
        Plan p = engine.check();
        publishGate(p);
        publishGoogle(p);
        sayChecks(p);
        d.setProp(Engine.FW_CONSENT, FwConsent.kept(consent, p.ok() ? p.id : null));
        boolean ok = p.ok() && publishPlan(p);
        end(ok ? "ready" : "blocked");
        return ok ? 0 : 1;
    }

    private int install(String id, String fw, boolean real) {
        d.setProp(FAIL, "");
        d.setProp(InstallLock.STATE_PROP, InstallLock.WRITING);
        try {
            engine.install(id, fw, real);
        } catch (Engine.Failure f) {
            d.setProp(FAIL, f.step);
            say("FAILED at " + f.step + ": " + f.getMessage());
            say(f.stockSafe ? "The stock system is unchanged and starts as before." : "CHECK THE SLOTS: the stock slot may have been touched.");
            end(f.stockSafe ? "failed_stock_safe" : "failed");
            return 1;
        }
        d.setProp(PCT, "100");
        if (real) write(installed(), "done\n");
        end(real ? "done" : "dry_done");
        return 0;
    }

    /** read-only, on stock or in a trial: the XGIMI set, both slots hashed, the dry run of a copy */
    private int fwcopy() {
        try {
            FwPlan p = engine.fwDry();
            return p != null && p.refusal == null ? 0 : 1;
        } catch (IOException e) {
            say("the XGIMI set cannot be read: " + e.getMessage());
            return 1;
        }
    }

    private int reboot() {
        if (!installed().isFile()) { say("no finished install: not restarting"); return 1; }
        d.sync();
        // the recovery of the stock empties the data of a projector with two halves. One half has emptied them already, and its recovery would empty cache too
        Profile here = Profile.of(Engine.model(d));
        d.reboot(here != null && here.spare != null ? "reboot" : "reboot,recovery");
        return 0;
    }

    /** the mark of a finished install */
    private File installed() { return new File(d.workDir(), "installed"); }

    /**
     * The lines of the check, then the PART lines (SlotPart.reportLine): size, sha256, first 4 KiB, format and build of every static partition the
     * check compared, both slots, then the KERNEL lines of the kernels the slot-set rule compared (Kernel.reportLine).
     */
    private void sayChecks(Plan p) {
        for (Check c : p.checks) say(c.level + "\t" + c.id + "\t" + c.text);
        for (SlotPart part : p.parts.values()) note(part.reportLine());
        p.kernels.forEach((name, kernel) -> note(kernel.reportLine(name)));
    }

    /**
     * The plan for the app: its id, whether a real install may run and how many XGIMI files it copies (the app's dialog,
     * FwConsent). Each value is read back: one that did not stick would let the app skip the question about the copy,
     * so the check is blocked instead (a line the app shows as an internal error).
     */
    private boolean publishPlan(Plan p) {
        say("PLAN\t" + p.id);
        String fw = FwConsent.published(p.copy);
        d.setProp(PLAN, p.id);
        d.setProp(LIVE, engine.realAllowed(p) ? "1" : "0");
        d.setProp(Engine.FW_PLAN, fw);
        if (p.id.equals(d.prop(PLAN)) && fw.equals(d.prop(Engine.FW_PLAN))) return true;
        say(Check.FAIL + "\treport\tthe plan could not be handed to the app (" + PLAN + ", " + Engine.FW_PLAN + " not kept); nothing was written");
        noPlan();
        return false;
    }

    private void noPlan() {
        d.setProp(PLAN, "");
        d.setProp(LIVE, "0");
    }

    /**
     * For the app's own (localized) text: sys.lumen.dsu.model = the model code, .stock = the stock version ("" when
     * unknown), .gate = live | dry | refuse for a profile gated by Revisions, "" otherwise.
     */
    private void publishGate(Plan p) {
        d.setProp("sys.lumen.dsu.model", p.model == null ? "" : p.model);
        d.setProp("sys.lumen.dsu.stock", p.stock);
        d.setProp("sys.lumen.dsu.gate", p.rev == null ? "" : p.rev.verdict.name().toLowerCase(Locale.ROOT));
    }

    /**
     * For the app: sys.lumen.dsu.google_kind = addon | built_in | none, .google_default = on | off (what the trial runs
     * with), .google_plan = on | off (the choice the plan id holds; "" when the check stopped before it).
     */
    private void publishGoogle(Plan p) {
        Google.Offer o = p.googleOffer;
        d.setProp(Google.KIND_PROP, o == null ? "" : o.kind.name().toLowerCase(Locale.ROOT));
        d.setProp(Google.DEFAULT_PROP, o == null ? "" : o.defaultOn ? "on" : "off");
        d.setProp(Google.PLAN_PROP, p.google == null || p.google.refusal != null ? "" : p.google.word());
    }

    /**
     * The final state of a run, after its report is on disk: the app reads report.txt as soon as the state is final
     * (live X50 1.3.38 trial 2026-11-21: the state came first, the app found no report and showed "something
     * unexpected" instead of the eye protection refusal).
     */
    private void end(String state) {
        write(report, said.toString());
        d.setProp(InstallLock.STATE_PROP, state);
    }

    /** Whole or not at all: a reader never sees a half-written file (written next to it, then renamed over it). */
    private static void write(File f, String s) {
        File t = new File(f.getPath() + ".part");
        try {
            Files.write(t.toPath(), s.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            t.delete();
            return;
        }
        t.setReadable(true, false);
        if (!t.renameTo(f)) t.delete();
    }
}
