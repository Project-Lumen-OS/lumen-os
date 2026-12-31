// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * The logs of a report: those that the image's root log helper gives, those that the app can read itself without it, and what is left
 * of the starts before. Every line passes {@link LogcatFilter} and the scrubber.
 */
final class ReportLogs {
    /** The system log section, also the source of the CEC journal. */
    private static final String LOGCAT = "logcat.txt";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final ReportDraft r;
    private final Set<Integer> imageAppIds;
    /** The kernel's id of the start that ended hard, empty if only the boot reason or the log of the kernel tells of it; null: the report is not about one. */
    private final String ended;
    /** Something of this start is in the report too. */
    private final boolean ofThisStart;
    /** Another start lies between the one that ended hard and this one: what the kernel holds now is of that one. */
    boolean between;
    /** The log helper's dumpsys texts by service (RootLogs.DUMPSYS); empty without its answer. */
    final Map<String, String> dumps = new HashMap<>();
    /** The CEC messages of logcat.txt for hdmi.txt (CecJournal), fed while logcat.txt is written. */
    CecJournal cec = new CecJournal();

    ReportLogs(ReportDraft r, Set<Integer> imageAppIds, List<Incident> incidents) {
        this.r = r;
        this.imageAppIds = imageAppIds;
        String boot = null;
        boolean here = false;
        for (Incident i : incidents) {
            if (!i.ofAnEarlierStart()) here = true;
            else if (boot == null || boot.isEmpty()) boot = i.boot;
        }
        ended = boot;
        ofThisStart = here;
    }

    /** The root log helper's properties (RootLogs). */
    private static final RootLogs.Props PROPS = new RootLogs.Props() {
        @Override public String get(String k) { return ReportConfig.prop(k); }

        @Override public void set(String k, String v) { android.os.SystemProperties.set(k, v); }
    };

    /**
     * The logs of this start from the image's root log helper: logcat.txt and logcat_crash.txt, for a manual report
     * also the kernel log and the dumpsys summaries. Without an answer (an image without the helper, busy, a timeout)
     * the app runs logcat itself, which Android limits to this app's own lines on most models. True = the helper's.
     * {@code hurry}: whether an automatic report must not wait long ({@link RootLogs#SHORT_TIMEOUT_MS}).
     */
    boolean ofThisStart(String since, BooleanSupplier hurry) throws IOException {
        String token = RootLogs.token(SystemClock.uptimeMillis());
        long asked = SystemClock.elapsedRealtime();
        RootLogs.Answer a = RootLogs.request(PROPS, new RootLogs.Clock() {
            @Override public long now() { return SystemClock.uptimeMillis(); }

            @Override public boolean sleep(long ms) {
                try {
                    Thread.sleep(ms);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                return !r.canceled();
            }

            @Override public boolean hurry() { return !r.manual && hurry.getAsBoolean(); }
        }, token);
        if (a == RootLogs.Answer.CANCELED || r.canceled()) throw new CanceledException();
        File root = new File(RootLogs.DIR);
        if (a == RootLogs.Answer.OK && RootLogs.fresh(root, token)) {
            times(root, token, asked);
            helperFiles(root, token);
            r.note("logs: the image's log helper (full system log)");
            return true;
        }
        r.note("logs: the image's log helper gave no logs (" + (a == RootLogs.Answer.OK ? "old files" : a.name().toLowerCase(Locale.US))
                + "), the app's own logcat instead");
        logcat("logcat.txt", ReportConfig.CAP_LOGCAT, ReportConfig.SHORT_EXEC_TIMEOUT_MS,
                true, "-d", "-b", "main,system", "-v", "threadtime", "-v", "uid", "-t", since);
        logcat("logcat_crash.txt", ReportConfig.CAP_CRASH, ReportConfig.SHORT_EXEC_TIMEOUT_MS, false,
                "-d", "-b", "crash", "-v", "threadtime", "-v", "uid");
        times(root, token, asked);
        // a helper slower than the wait (a busy unit) still answers while the app read its own log: take its files then
        if (a == RootLogs.Answer.TIMEOUT && RootLogs.late(PROPS, root, token)) {
            r.drop(LOGCAT);
            r.drop("logcat_crash.txt");
            cec = new CecJournal();
            helperFiles(root, token);
            r.note("logs: the image's log helper answered late, its full system log replaces the app's own");
            return true;
        }
        // no system log in this report: say why the helper gave none (its service state and last answer)
        if (a == RootLogs.Answer.TIMEOUT) {
            r.note("logs: " + RootLogs.waitState(PROPS.get(RootLogs.PROP_SVC), PROPS.get(RootLogs.PROP_DONE), token));
        }
        return false;
    }

    /** How long the steps of the helper took, also of one that is not done yet. Before the acknowledgement, with which the file goes. */
    private void times(File root, String token, long asked) {
        String t = RootLogs.times(readText(new File(root, RootLogs.TIMES), 4096), token, asked, SystemClock.elapsedRealtime());
        if (t != null) r.note("log helper: " + t);
    }

    /** The helper's files of {@code token} into the report, then its acknowledgement (it removes them). */
    private void helperFiles(File root, String token) throws IOException {
        try {
            KnownNames.feed(readText(new File(root, KnownNames.FILE), 64 << 10), r.scrubber);
            r.step(ReportView.STEP_SYSTEM_LOG);
            filtered("logcat.txt", ReportConfig.CAP_LOGCAT, new File(root, RootLogs.LOGCAT), true);
            filtered("logcat_crash.txt", ReportConfig.CAP_CRASH, new File(root, RootLogs.CRASH), false);
            if (r.manual) {
                textFile("logcat_kernel.txt", new File(root, RootLogs.KERNEL).getPath(), ReportConfig.CAP_KERNEL);
                for (String s : RootLogs.DUMPSYS) dumps.put(s, readText(new File(root, s + ".txt"), HdmiDump.CAP * 4));
            }
            r.step(ReportView.STEP_KEPT_STARTS);
            keptStarts(root);
        } finally {
            RootLogs.ack(PROPS, token);
        }
    }

    /**
     * The persistent log of the last starts (BootLogs), read while the helper's export is there (before its ack): a
     * manual report takes this start and the one before in full or their first and last chunks, the important lines,
     * kernel log and snapshots of every start; a start that ended hard its end and what the kernel had in memory; a crash the
     * minutes before it.
     */
    private void keptStarts(File root) throws IOException {
        File list = new File(root, BootLogs.LIST);
        if (!list.isFile()) {
            r.note("kept starts: none (this image keeps no log of its starts)");
            return;
        }
        BootLogs.Caps caps = r.manual ? BootLogs.Caps.manual() : ended == null ? BootLogs.Caps.crash()
                : ofThisStart ? BootLogs.Caps.stop().and(BootLogs.Caps.crash()) : BootLogs.Caps.stop();
        try {
            List<String> files = Files.readAllLines(list.toPath(), StandardCharsets.UTF_8);
            List<BootLogs.Start> starts = BootLogs.parse(files);
            final int kept = starts.size();
            if (!r.manual && ended != null) {
                starts = BootLogs.ended(new File(BootLogs.DIR), starts, ended);
                between = starts.size() > 1 ? starts.get(1).age > 1 : kept > 1;
                r.note(starts.size() < 2 ? "kept starts: the log of the start that stopped is gone" : "kept starts: start-" + starts.get(1).age + " is the one that stopped");
            }
            File out = new File(r.dir, "boots");
            if (!out.isDirectory() && !out.mkdirs()) throw new IOException("no dir " + out);
            List<String> lines = new ArrayList<>();
            final int uid = android.os.Process.myUid();
            for (BootLogs.Out o : BootLogs.write(new File(BootLogs.DIR), starts, caps, () -> {
                LogcatFilter f = new LogcatFilter(imageAppIds, uid, r.manual);
                return f::keep;
            }, r.scrubber::scrub, out, r::canceled, lines)) {
                r.add(ReportZip.Part.raw(o.zipName, o.file));
            }
            if (files.stream().anyMatch(l -> l.startsWith("budget.txt "))) {
                textFile("boots/budget.txt", new File(BootLogs.DIR, "budget.txt").getPath(), 4096);
            }
            r.note("kept starts: " + kept + " on the projector (start-0 = this one), "
                    + Math.min(starts.size(), caps.starts) + " in this report");
            for (String l : lines) r.note(l);
        } catch (CanceledException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            r.note("kept starts: failed (" + e + ")");
        }
    }

    /** A helper file through LogcatFilter and the Scrubber, like a logcat run of the app. */
    private void filtered(String name, long cap, File from, boolean expectOthers) throws IOException {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(from),
                StandardCharsets.UTF_8), 64 * 1024)) {
            keepLines(name, cap, in, expectOthers, null, 0);
        } catch (CanceledException e) {
            throw e;
        } catch (IOException e) {
            r.stopIfCanceled();
            r.note(name + ": failed (" + e.getMessage() + ")");
        }
    }

    /**
     * Runs logcat with {@code args}, keeps the lines LogcatFilter allows (crash and kernel buffers are not
     * uid-filtered by the filter itself: crash = any app by design; kernel = uid 0), scrubs them into a file.
     */
    void logcat(String name, long cap, long timeoutMs, boolean expectOthers, String... args) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("/system/bin/logcat");
        Collections.addAll(cmd, args);
        Process p = null;
        Timeout kill = null;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            r.process(p);
            kill = Timeout.start(p, timeoutMs);
            try (BufferedReader in = reader(p)) {
                keepLines(name, cap, in, expectOthers, kill, timeoutMs);
            }
        } catch (CanceledException e) {
            throw e;
        } catch (IOException e) {
            r.stopIfCanceled();
            r.note(name + ": failed (" + e.getMessage() + ")");
        } finally {
            finish(r, p, kill);
        }
    }

    private void keepLines(String name, long cap, BufferedReader in, boolean expectOthers, Timeout kill, long timeoutMs)
            throws IOException {
        File out = new File(r.dir, name.replace('/', '_'));
        LogcatFilter f = new LogcatFilter(imageAppIds, android.os.Process.myUid(), r.manual);
        long lines = 0;
        String odd = null;
        try (Writer w = writer(out)) {
            String line;
            try {
                while ((line = in.readLine()) != null) {
                    if ((++lines & 1023) == 0 && r.canceled()) throw new CanceledException();
                    if (!f.keep(line)) {
                        // logcat's own error message (no log prefix) is worth a note, never the line itself
                        if (odd == null && !line.isEmpty() && !Character.isDigit(line.charAt(0))) {
                            odd = line.length() > 120 ? line.substring(0, 120) : line;
                        }
                        continue;
                    }
                    String kept = r.scrubber.scrub(line);
                    w.write(kept);
                    w.write('\n');
                    if (LOGCAT.equals(name)) cec.add(kept);
                }
            } catch (IOException e) {
                // the time limit closed logcat's stream ("Stream closed"): keep what was read, the note says it stopped
                if (kill == null || !kill.fired) throw e;
            }
        }
        r.add(ReportZip.Part.file(name, out, cap));
        StringBuilder n = new StringBuilder(name).append(": ").append(f.kept()).append(" lines kept, ")
                .append(f.dropped()).append(" left out");
        if (expectOthers) {
            n.append(f.sawOtherProcesses() ? ", full log access" : ", LIMITED log access (only this app's lines)");
        }
        if (kill != null && kill.fired) n.append(", stopped after ").append(timeoutMs / 1000).append(" s");
        if (f.kept() == 0 && odd != null) n.append(", logcat said: ").append(r.scrubber.scrub(odd));
        r.note(n.toString());
    }

    /** Destroys a child process that runs too long. */
    static final class Timeout implements Runnable {
        private final Process p;
        volatile boolean fired;

        private Timeout(Process p) { this.p = p; }

        static Timeout start(Process p, long ms) {
            Timeout t = new Timeout(p);
            MAIN.postDelayed(t, ms);
            return t;
        }

        @Override public void run() {
            fired = true;
            p.destroy();
        }
    }

    static void finish(ReportDraft r, Process p, Timeout kill) {
        if (kill != null) MAIN.removeCallbacks(kill);
        r.process(null);
        if (p != null) p.destroy();
    }

    static BufferedReader reader(Process p) {
        return new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8), 64 * 1024);
    }

    static Writer writer(File f) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8), 64 * 1024);
    }

    /** A helper file as text, at most {@code max} characters; null when it is not readable. */
    static String readText(File f, int max) {
        try (Reader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while (sb.length() < max && (n = in.read(buf)) > 0) sb.append(buf, 0, n);
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The start before this one, as far as the kernel and logd kept it (all best effort). */
    void previousBoot() throws IOException {
        // -D: crash is mixed with main/system here; without dividers no "switch to main" follows the first
        // crash entry and LogcatFilter would take every later line (user apps too) as crash buffer
        logcat("previous_boot/logcat_pmsg.txt", ReportConfig.CAP_PREV_BOOT, ReportConfig.SHORT_EXEC_TIMEOUT_MS, false,
                "-L", "-d", "-D", "-b", "main,system,crash", "-v", "threadtime", "-v", "uid");
        String pstore = "/sys/fs/pstore/console-ramoops-0";
        if (!new File(pstore).exists()) pstore = "/sys/fs/pstore/console-ramoops";
        textFile("previous_boot/pstore_console.txt", pstore, ReportConfig.CAP_PSTORE);
        textFile("previous_boot/last_kmsg.txt", "/proc/last_kmsg", ReportConfig.CAP_PSTORE);
    }

    void textFile(String name, String path, long cap) {
        File f = new File(path);
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            long len = in.length();
            long start = Math.max(0, len - cap);
            in.seek(start);
            byte[] b = new byte[(int) Math.min(cap, len)];
            in.readFully(b);
            String text = new String(b, StandardCharsets.UTF_8);
            if (start > 0) {
                int nl = text.indexOf('\n');
                text = "[... " + start + " earlier bytes left out ...]\n" + (nl >= 0 ? text.substring(nl + 1) : text);
            }
            r.text(name, text);
            r.note(name + ": " + len + " bytes");
        } catch (Throwable t) {
            // expected for pstore and /metadata (SELinux / root-only); the note says which one it was
            r.note(name + ": not readable (" + t.getClass().getSimpleName() + ")");
        }
    }
}
