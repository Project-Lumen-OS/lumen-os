// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Reports without a press: what counts as an incident, consent and limits, and the queue. */
final class AutomaticReportsTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    @Test void whichCrashesAreOfTheImage() {
        long now = 10L * 24 * 3600 * 1000, since = now - 3600_000L, t = now - 60_000L;
        Incident c = IncidentScan.of("system_app_crash", t, "Process: org.lumen.home\nFlags: 0x1\n\njava.lang.NPE", since, now);
        check(c != null && c.kind == ReportKind.CRASH && "org.lumen.home".equals(c.process), "image app crash");
        check(c != null && "crash:org.lumen.home".equals(c.key()), "incident key");
        Incident sub = IncidentScan.of("system_app_anr", t, "Process: com.android.systemui:screenshot\nPID: 4", since, now);
        check(sub != null && sub.kind == ReportKind.ANR && "com.android.systemui".equals(sub.process), "image app ANR");
        check(IncidentScan.of("system_app_crash", t, "Process: com.android.vending\n", since, now) == null, "Play Store crash");
        check(IncidentScan.of("system_app_crash", t, "no header", since, now) == null, "crash without process");
        check(IncidentScan.of("data_app_crash", t, "Process: org.lumen.home\n", since, now) == null, "data_app never");
        check(IncidentScan.of("data_app_anr", t, "Process: ru.kinopoisk.tv\n", since, now) == null, "user app ANR never");
        Incident ss = IncidentScan.of("system_server_anr", t, "Subject: Input dispatching timed out", since, now);
        check(ss != null && ss.kind == ReportKind.ANR && "system_server".equals(ss.process), "system_server ANR");
        Incident wd = IncidentScan.of("system_server_watchdog", t, "Subject: Blocked in handler", since, now);
        check(wd != null && wd.kind == ReportKind.BOOT, "watchdog = boot failure");
        Incident rs = IncidentScan.of("SYSTEM_RESTART", t, "", since, now);
        check(rs != null && rs.kind == ReportKind.BOOT && "system_server".equals(rs.process), "framework restart");
        check(IncidentScan.of("SYSTEM_LAST_KMSG", t, "[    0.000] Booting Linux\n[ 3.1] reboot: Restarting", since, now) == null,
                "last kmsg of a normal restart");
        Incident kp = IncidentScan.of("SYSTEM_LAST_KMSG", t, "...\n[ 99.1] Kernel panic - not syncing: Fatal exception\n", since, now);
        check(kp != null && kp.kind == ReportKind.BOOT && "kernel".equals(kp.process), "kernel panic");
        check(IncidentScan.of("SYSTEM_LAST_KMSG", t, "Last boot reason: kernel_panic\n", since, now) != null, "panic boot reason header");
        check(IncidentScan.of("SYSTEM_LAST_KMSG", t, null, since, now) == null, "kmsg without text");
        check(IncidentScan.of("system_server_crash", since, "x", since, now) == null, "not newer than the last scan");
        check(IncidentScan.of("system_server_crash", now - IncidentScan.MAX_AGE_MS - 1, "x", 0, now) == null, "too old");
        check(IncidentScan.of("SYSTEM_BOOT", t, "x", since, now) == null, "a normal boot is no incident");
        check(IncidentScan.of("SYSTEM_TOMBSTONE", t, "Cmdline: com.lampa", since, now) == null, "tombstones are not watched");
        check(IncidentScan.kindOf("system_app_native_crash") == ReportKind.CRASH, "native crash tag");
        check(IncidentScan.tags().length == 9 && Arrays.asList(IncidentScan.tags()).contains("SYSTEM_RESTART"), "tag list");
        check(IncidentScan.bootReason("kernel_panic", t) != null && IncidentScan.bootReason("watchdog", t) != null
                && IncidentScan.bootReason("hw_wdt_reset", t) != null, "bad boot reasons");
        check(IncidentScan.bootReason("reboot", t) == null && IncidentScan.bootReason("cold,powerkey", t) == null
                && IncidentScan.bootReason("", t) == null && IncidentScan.bootReason(null, t) == null, "normal boot reasons");
        check("org.lumen.x".equals(IncidentScan.process("Build: x\nProcess: org.lumen.x:remote\n")), "process line anywhere");
    }

    private static Incident crash(String process, String... frames) {
        StringBuilder sb = new StringBuilder("Process: " + process + "\nFlags: 0x0\n\njava.lang.SecurityException: refused\n");
        for (String f : frames) sb.append("\tat ").append(f).append('\n');
        return IncidentScan.of("system_server_crash", 2, sb.toString(), 1, 3);
    }

    /** Android books the crash of everything without an app on system_server. */
    @Test void whatIsNoCrashOfSystemServer() {
        String zygote = "com.android.internal.os.ZygoteInit.main(ZygoteInit.java:971)";
        Incident own = crash("system_server", "com.android.server.audio.AudioService.x(AudioService.java:1)", "com.android.server.SystemServer.main(SystemServer.java:1)", zygote);
        check(own != null && "system_server".equals(own.process), "system_server itself");
        check(crash("system_server", "android.os.HandlerThread.run(HandlerThread.java:67)") != null, "a thread of it");
        check(crash("system_server", "com.genymobile.scrcpy.Server.main(Server.java:1)", "com.android.internal.os.RuntimeInit.main(RuntimeInit.java:1)") == null, "scrcpy");
        check(crash("system_server", "com.genymobile.scrcpy.audio.AudioEncoder.run(AudioEncoder.java:1)", "java.lang.Thread.run(Thread.java:1)") == null, "a thread of scrcpy");
        check(crash("system_server", "org.tool.Main.main(Main.java:1)", "com.android.internal.os.RuntimeInit.main(RuntimeInit.java:1)") == null, "any program run by hand");
        check(crash("unknown", "android.app.ActivityThread.main(ActivityThread.java:1)", zygote) == null, "an app of somebody else that Android had forgotten");
        Incident home = crash("unknown", "org.lumen.home.App.onCreate(App.java:1)", "android.app.ActivityThread.main(ActivityThread.java:1)", zygote);
        check(home != null && "crash:org.lumen.home".equals(home.key()), "an app of the image that Android had forgotten");
        Incident ui = crash("unknown", "com.android.systemui.Dock.x(Dock.java:1)", zygote);
        check(ui != null && "com.android.systemui".equals(ui.process), "one of Android too");
    }

    private static Incident freeze(String subject, String first) {
        String text = "Process: org.lumen.home\nPID: 1234\nSubject: Input dispatching timed out (" + subject + ").\n\n----- pid 1234 at 2026-12-18 08:32:27 -----\n"
                + "Cmd line: org.lumen.home\n\n\"main\" prio=5 tid=1 Native\n  | group=\"main\" sCount=1\n  native: #00 pc 0009  libc.so\n  at " + first + "\n  at java.lang.Object.x(x)\n\n"
                + "\"other\" prio=5 tid=2 Waiting\n  at java.lang.Object.wait(Native method)\n\n----- end 1234 -----\n";
        return IncidentScan.of("system_app_anr", 2, text, 1, 3);
    }

    @Test void aFreezeOfAnotherAppIsNotOneOfHome() {
        String nobody = "Application does not have a focused window", idle = "android.os.MessageQueue.nativePollOnce(Native method)";
        check(freeze(nobody, idle) == null, "another app has no window yet, and Home has nothing to do");
        check(freeze(nobody, "org.lumen.home.App.load(App.java:1)") != null, "Home is busy itself");
        check(freeze("c1 HomeActivity (server) is not responding. Waited 5001ms for KeyEvent", idle) != null, "the window of Home got the key");
        check(IncidentScan.of("system_app_anr", 2, "Process: org.lumen.home\nPID: 1234\nSubject: " + nobody, 1, 3) != null, "nothing says what Home did");
    }

    @Test void consentAndLimits() {
        check(AutoPolicy.DEFAULT_ON, "automatic reports are on by default (like the statistics)");
        check(AutoPolicy.allowed(true, true, true, false), "allowed");
        check(!AutoPolicy.allowed(false, true, true, false), "image without a server: never");
        check(!AutoPolicy.allowed(true, false, true, false), "switch off: never");
        check(!AutoPolicy.allowed(true, true, false, false), "before the first-run setup ended: never");
        check(!AutoPolicy.allowed(true, true, true, true), "No contact with Lumen servers: never");
        long now = 100L * 24 * 3600 * 1000;
        List<Incident> found = new ArrayList<>();
        found.add(new Incident("system_app_crash", now - 5000, ReportKind.CRASH, "org.lumen.home"));
        found.add(new Incident("system_app_crash", now - 1000, ReportKind.CRASH, "org.lumen.home"));
        found.add(new Incident("system_server_anr", now - 3000, ReportKind.ANR, "system_server"));
        List<Incident> p = AutoPolicy.pick(found, "", now);
        check(p.size() == 2 && p.get(0).time == now - 1000 && p.get(1).kind == ReportKind.ANR, "one per key, newest first");
        String log = AutoPolicy.record("", p, now);
        check(AutoPolicy.pick(found, log, now + 60_000).isEmpty(), "the same keys are not reported again the same day");
        check(AutoPolicy.pick(found, log, now + AutoPolicy.DAY_MS).size() == 2, "again after a day");
        List<Incident> other = Collections.singletonList(new Incident("system_app_crash", now, ReportKind.CRASH, "org.lumen.store"));
        check(AutoPolicy.pick(other, log, now + 60_000).size() == 1, "another key the same day");
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < AutoPolicy.MAX_PER_DAY; i++) full.append(now - 1000 * i).append(" crash:k").append(i).append('\n');
        check(AutoPolicy.pick(other, full.toString(), now).isEmpty(), "no more than MAX_PER_DAY a day");
        check(AutoPolicy.MAX_PER_DAY == 4, "MAX_PER_DAY is 4");
        check(AutoPolicy.pick(other, "garbage\n12x key\n\n" + (now - 1) + " \n", now).size() == 1, "damaged log lines skipped");
        String old = (now - AutoPolicy.DAY_MS - 1) + " crash:org.lumen.store\n";
        check(AutoPolicy.pick(other, old, now).size() == 1, "entries older than a day do not count");
        String rec = AutoPolicy.record(old + (now - 10) + " anr:system_server\n", other, now);
        check(!rec.contains(String.valueOf(now - AutoPolicy.DAY_MS - 1)) && rec.contains("anr:system_server")
                && rec.endsWith(now + " crash:org.lumen.store\n"), "record prunes and appends");
        List<Incident> many = new ArrayList<>();
        for (int i = 0; i < 9; i++) many.add(new Incident("system_app_crash", now - i, ReportKind.CRASH, "org.lumen.a" + i));
        check(AutoPolicy.pick(many, "", now).size() == AutoPolicy.MAX_PER_REPORT, "at most MAX_PER_REPORT incidents in one report");
        check(AutoPolicy.pick(found, (now + 999_999) + " crash:org.lumen.home\n", now).size() == 2, "a future log line is ignored");
    }

    @Test void theQueue() throws Exception {
        File dir = Files.createTempDirectory("reportqueue").toFile();
        try {
            ReportQueue q = new ReportQueue(new File(dir, "q"));
            long now = 1_000_000_000L;
            check(q.nextDueIn(now) == -1 && q.due(now).isEmpty(), "empty queue");
            ReportQueue.Entry m = q.add(file(dir, "m.zip", 1000), ReportKind.MANUAL, now);
            check(!new File(dir, "m.zip").exists() && m.zip.isFile(), "the zip moves into the queue");
            check(q.due(now).size() == 1 && q.nextDueIn(now) == 0, "a new report is due at once");
            q.failed(q.due(now).get(0), now);
            check(q.due(now + 59_999).isEmpty() && q.due(now + 60_000).size() == 1, "first retry after 1 minute");
            check(q.nextDueIn(now) == 60_000, "next due in 1 minute");
            check(ReportQueue.waitMs(1) == 60_000 && ReportQueue.waitMs(2) == 300_000 && ReportQueue.waitMs(4) == 3_600_000
                    && ReportQueue.waitMs(7) == 12 * 3_600_000L && ReportQueue.waitMs(30) == 12 * 3_600_000L, "growing waits");
            ReportQueue.Entry e = q.due(now + 60_000).get(0);
            check(e.attempts == 1 && e.kind == ReportKind.MANUAL && e.created == now, "meta kept over a retry");
            // caps: the oldest automatic report goes first, the manual one stays
            for (int i = 1; i <= ReportQueue.MAX_ENTRIES; i++) q.add(file(dir, "a" + i + ".zip", 1000), ReportKind.CRASH, now + i);
            List<ReportQueue.Entry> all = q.entries();
            check(all.size() == ReportQueue.MAX_ENTRIES, "at most MAX_ENTRIES (" + all.size() + ")");
            check(all.get(0).kind == ReportKind.MANUAL && all.get(1).created == now + 2, "oldest automatic dropped, manual kept");
            ReportQueue.Entry big = q.add(file(dir, "big.zip", (int) ReportQueue.MAX_BYTES - 3000), ReportKind.BOOT, now + 100);
            long bytes = 0;
            for (ReportQueue.Entry x : q.entries()) bytes += x.zip.length();
            check(bytes <= ReportQueue.MAX_BYTES && big.zip.isFile(), "byte cap keeps the new report (" + bytes + ")");
            for (ReportQueue.Entry x : q.entries()) q.remove(x.id);
            check(q.size() == 0, "removed");
            // expiry by age and by attempts
            q.add(file(dir, "old.zip", 10), ReportKind.ANR, now);
            check(q.due(now + ReportQueue.MAX_AGE_MS + 1).isEmpty() && q.size() == 0, "older than 7 days dropped");
            ReportQueue.Entry t = q.add(file(dir, "t.zip", 10), ReportKind.ANR, now);
            for (int i = 0; i < ReportQueue.MAX_ATTEMPTS; i++) q.failed(q.entries().get(0), now);
            check(q.due(now + ReportQueue.MAX_AGE_MS).isEmpty() && q.size() == 0, "tried MAX_ATTEMPTS times dropped");
            // a damaged meta file is removed, not fatal
            q.add(file(dir, "early.zip", 10), ReportKind.MANUAL, 5_000);
            check(q.due(ReportQueue.CLOCK_SET + 1).size() == 1 && q.nextDueIn(ReportQueue.CLOCK_SET + 1) == 0, "queued before the network set the clock: not too old");
            check(q.due(ReportQueue.CLOCK_SET + ReportQueue.MAX_AGE_MS + 2).isEmpty() && q.size() == 0, "and its age counts from then on");
            q.add(file(dir, "ahead.zip", 10), ReportKind.MANUAL, now + 40 * ReportQueue.MAX_AGE_MS);
            check(q.due(now).size() == 1, "queued under a clock that ran ahead: due at once");
            q.remove(q.due(now).get(0).id);
            q.add(file(dir, "d.zip", 10), ReportKind.CRASH, now);
            File meta = new File(new File(dir, "q"), q.entries().get(0).id + ".meta");
            Files.write(meta.toPath(), "broken".getBytes(StandardCharsets.UTF_8));
            check(q.entries().isEmpty() && new File(dir, "q").list().length == 0, "damaged entry removed");
            check(t.id.endsWith("-anr"), "id names the kind");
        } finally {
            deleteTree(dir);
        }
    }

    private static File file(File dir, String name, int bytes) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), new byte[bytes]);
        return f;
    }

    private static void deleteTree(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File x : fs) deleteTree(x);
        f.delete();
    }
}
