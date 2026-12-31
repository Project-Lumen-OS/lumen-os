// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;

/** The files of a report: the zip and its limit, the kept starts, the files of the log helper, the work folders. */
final class ReportFilesTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    private static void gzFile(File f, String text) throws IOException {
        try (java.util.zip.GZIPOutputStream o = new java.util.zip.GZIPOutputStream(new FileOutputStream(f))) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String gunzip(File f) throws IOException {
        try (java.util.zip.GZIPInputStream i = new java.util.zip.GZIPInputStream(new java.io.FileInputStream(f))) {
            return new String(i.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Properties of a fake image: the helper answers {@code answer} for the token it was asked after {@code delay} polls. */
    private static class FakeProps implements RootLogs.Props {
        final java.util.Map<String, String> v = new java.util.HashMap<>();
        final List<String> sets = new ArrayList<>();
        String answer;
        int delay, polls;
        boolean refuseSet;

        @Override public String get(String k) {
            if (RootLogs.PROP_DONE.equals(k) && answer != null && v.containsKey(RootLogs.PROP_REQ) && ++polls > delay) {
                return v.get(RootLogs.PROP_REQ) + " " + answer;
            }
            return v.getOrDefault(k, "");
        }

        @Override public void set(String k, String val) {
            if (refuseSet) throw new RuntimeException("denied");
            sets.add(k + "=" + val);
            v.put(k, val);
        }
    }

    private static final class FakeClock implements RootLogs.Clock {
        long t;
        int cancelAfter = -1, sleeps;

        /** From when on the report has less time. */
        long hurry = Long.MAX_VALUE;

        @Override public long now() { return t; }

        @Override public boolean hurry() { return t >= hurry; }

        /** A wait that never ends is a failure, not a hang: after 100000 polls the fake clock cancels. */
        @Override public boolean sleep(long ms) {
            t += ms;
            return ++sleeps < (cancelAfter < 0 ? 100_000 : cancelAfter);
        }
    }

    /** The helper of an older request ends just then: init starts no second one, and nobody has heard the new request. */
    @Test void aRequestThatNoHelperTookIsSentAgain() {
        String req = RootLogs.PROP_REQ + "=r-1";
        FakeProps p = new FakeProps() {
            @Override public void set(String k, String val) {
                super.set(k, val);
                if (sets.size() == 2) v.put(RootLogs.PROP_DONE, val + " ok");
            }
        };
        p.v.put(RootLogs.PROP_SVC, "stopped");
        FakeClock c = new FakeClock();
        assertThat(RootLogs.request(p, c, "r-1")).isEqualTo(RootLogs.Answer.OK);
        assertThat(p.sets).containsExactly(req, req);
        assertThat(c.t).isEqualTo(RootLogs.AGAIN_MS + RootLogs.POLL_MS);
    }

    @Test void aRequestWaitsForAHelperThatRuns() {
        FakeProps p = new FakeProps();
        p.v.put(RootLogs.PROP_SVC, "running");
        assertThat(RootLogs.request(p, new FakeClock(), "r-1")).isEqualTo(RootLogs.Answer.TIMEOUT);
        assertThat(p.sets).containsExactly(RootLogs.PROP_REQ + "=r-1");
    }

    /** In the first minutes of a start the helper needs longer than half a minute, and two of three automatic reports came without its logs. */
    @Test void aSlowHelperIsWaitedForUnlessTheProjectorIsToSleep() {
        long[][] offAndEnd = {{Long.MAX_VALUE, 90_000}, {0, 30_000}, {50_000, 50_000}};
        for (long[] o : offAndEnd) {
            FakeProps p = new FakeProps();
            p.v.put(RootLogs.PROP_SVC, "running");
            FakeClock c = new FakeClock();
            c.hurry = o[0];
            assertThat(RootLogs.request(p, c, "r-1")).isEqualTo(RootLogs.Answer.TIMEOUT);
            assertThat(c.t).isEqualTo(o[1]);
        }
        FakeProps p = new FakeProps();
        p.answer = "ok";
        p.delay = 700;
        assertThat(RootLogs.request(p, new FakeClock(), "r-1")).isEqualTo(RootLogs.Answer.OK);
    }

    @Test void theSummarySaysWhatIsSlow() {
        String half = "r-1\n75.32 names.txt\n75.40 read logcat.txt\n87.90 scrub logcat.txt\n";
        assertThat(RootLogs.times(half, "r-1", 75_000, 105_000)).isEqualTo("start 0.3 s, names.txt 0.1 s, read logcat.txt 12.5 s, scrub logcat.txt not done after 17.1 s");
        assertThat(RootLogs.times(half + "101.00 kept starts\n103.25 ready\n", "r-1", 75_000, 105_000))
                .isEqualTo("start 0.3 s, names.txt 0.1 s, read logcat.txt 12.5 s, scrub logcat.txt 13.1 s, kept starts 2.3 s, ready");
        assertThat(RootLogs.times(half + "101.", "r-1", 75_000, 105_000)).endsWith("scrub logcat.txt not done after 17.1 s");      // read while the helper writes
        assertThat(RootLogs.times("r-1\n", "r-1", 75_000, 76_000)).isEqualTo("start not done after 1.0 s");
        for (String other : new String[] {null, "", "r-0\n75.32 names.txt\n"}) assertThat(RootLogs.times(other, "r-1", 75_000, 105_000)).isNull();
    }

    @Test void theZip() throws Exception {
        File dir = Files.createTempDirectory("reportzip").toFile();
        try {
            File log = new File(dir, "log.txt");
            try (FileOutputStream o = new FileOutputStream(log)) {
                for (int i = 0; i < 5000; i++) o.write(("line " + i + " some log text here\n").getBytes(StandardCharsets.UTF_8));
            }
            List<ReportZip.Part> parts = new ArrayList<>();
            parts.add(ReportZip.Part.text("summary.txt", "hello"));
            parts.add(ReportZip.Part.file("logcat.txt", log, 10_000));
            parts.add(ReportZip.Part.file("missing.txt", new File(dir, "nope"), 10_000));
            File out = new File(dir, "r.zip");
            int shrink = ReportZip.writeWithin(out, parts, 1_000_000);
            check(shrink == 1, "fits at shrink 1");
            try (ZipFile z = new ZipFile(out)) {
                check(z.getEntry("missing.txt") == null, "missing file part skipped");
                check(read(z, z.getEntry("summary.txt")).equals("hello"), "text part intact");
                String l = read(z, z.getEntry("logcat.txt"));
                check(l.startsWith("[... ") && l.endsWith("line 4999 some log text here\n"), "log keeps the newest lines");
                check(l.length() <= 10_000 + 100, "log part capped (" + l.length() + ")");
                String second = l.split("\n")[1];
                check(second.startsWith("line ") && second.endsWith("here"), "cut at a line start");
            }
            File rnd = new File(dir, "rnd.txt");
            java.util.Random r = new java.util.Random(1);
            try (FileOutputStream o = new FileOutputStream(rnd)) {
                byte[] b = new byte[200_000];
                r.nextBytes(b);
                o.write(b);
            }
            List<ReportZip.Part> big = new ArrayList<>();
            big.add(ReportZip.Part.file("rnd.txt", rnd, 200_000));
            int sh = ReportZip.writeWithin(out, big, 60_000);
            check(sh >= 4 && out.length() <= 60_000, "shrinks until the zip fits (shrink " + sh + ", " + out.length() + " bytes)");
            check(ReportZip.writeWithin(out, big, 1_000) == -1, "reports -1 when nothing fits");
        } finally {
            deleteTree(dir);
        }
    }

    @Test void theKeptStarts() throws Exception {
        // parse: newest start first, chunks in order, pstore, info; junk lines and foreign names skipped
        List<BootLogs.Start> st = BootLogs.parse(Arrays.asList("b000002.log.000002.txt 900", "b000002.log.000001.txt.gz 400",
                "b000001.imp.000001.txt.gz 50", "b000001.pstore.console-ramoops-0.txt 70", "b000001.info.txt 30",
                "budget.txt 99", "../etc/passwd 1", "b000001.log.x.txt 5", "b000001.weird.000001.txt 3", "garbage"));
        check(st.size() == 2 && st.get(0).id.equals("b000002") && st.get(1).id.equals("b000001"), "kept starts newest first");
        List<BootLogs.Item> l2 = st.get(0).streams.get(BootLogs.stream("log"));
        check(l2.size() == 2 && l2.get(0).index == 1 && l2.get(0).gz && !l2.get(1).gz, "chunks in order, gz known");
        check(l2.get(0).raw() == BootLogs.CHUNK_LOG && l2.get(1).raw() == 900, "a finished chunk counts as a whole chunk, an open one its size");
        check(st.get(1).pstore.size() == 1 && st.get(1).info != null, "pstore and info parsed");
        check(st.get(1).streams.get(BootLogs.stream("log")).isEmpty(), "a chunk name that does not parse is skipped");

        // pick: head chunks + tail chunks under the caps, the middle counted
        List<BootLogs.Item> chunks = new ArrayList<>();
        for (int i = 1; i <= 10; i++) chunks.add(new BootLogs.Item(String.format("b000003.log.%06d.txt.gz", i), "b000003", "log", i, 100));
        BootLogs.Pick pk = BootLogs.pick(chunks, 2 * BootLogs.CHUNK_LOG, 3 * BootLogs.CHUNK_LOG);
        check(pk.head.size() == 2 && pk.head.get(0).index == 1 && pk.tail.size() == 3 && pk.tail.get(0).index == 8
                && pk.tail.get(2).index == 10 && pk.skipped == 5 && pk.skippedRaw == 5 * BootLogs.CHUNK_LOG, "pick: first 2, last 3, 5 left out");
        BootLogs.Pick all = BootLogs.pick(chunks.subList(0, 3), 2 * BootLogs.CHUNK_LOG, 3 * BootLogs.CHUNK_LOG);
        check(all.head.size() == 2 && all.tail.size() == 1 && all.skipped == 0, "pick: a short stream goes in whole, never twice");
        BootLogs.Pick tailOnly = BootLogs.pick(chunks, 0, 1);
        check(tailOnly.head.isEmpty() && tailOnly.tail.size() == 1 && tailOnly.tail.get(0).index == 10, "pick: tail only takes at least the newest chunk");
        check(BootLogs.pick(chunks, 0, 0).tail.isEmpty(), "pick: a zero cap takes nothing");

        // write: filter + scrub per line, head / marker / tail, gz out, info and pstore as text; older starts without log
        File dir = Files.createTempDirectory("bootlogs").toFile();
        try {
            File ex = new File(dir, "export"), out = new File(dir, "out");
            ex.mkdirs();
            out.mkdirs();
            List<String> list = new ArrayList<>();
            String sys = "11-28 10:00:00.000  1000  100  100 I ActivityManager: ";
            String app = "11-28 10:00:00.000 u0_a99  200  200 I SomeUserApp: ";
            for (int i = 1; i <= 6; i++) {
                String n = String.format("b000009.log.%06d.txt%s", i, i < 6 ? ".gz" : "");
                String text = sys + "chunk " + i + " password=hunter2\n" + app + "private " + i + "\n";
                if (i < 6) gzFile(new File(ex, n), text); else Files.write(new File(ex, n).toPath(), text.getBytes(StandardCharsets.UTF_8));
                list.add(n + " " + new File(ex, n).length());
            }
            gzFile(new File(ex, "b000009.imp.000001.txt.gz"), sys + "important one\n");
            list.add("b000009.imp.000001.txt.gz 10");
            Files.write(new File(ex, "b000009.info.txt").toPath(), "start=9\nboot_id=x\n".getBytes(StandardCharsets.UTF_8));
            list.add("b000009.info.txt 20");
            gzFile(new File(ex, "b000008.log.000001.txt.gz"), sys + "older start log\n");
            list.add("b000008.log.000001.txt.gz 10");
            gzFile(new File(ex, "b000008.imp.000001.txt.gz"), sys + "older start important\n");
            list.add("b000008.imp.000001.txt.gz 10");
            Files.write(new File(ex, "b000008.pstore.console-ramoops-0.txt").toPath(),
                    "[ 1.0] panic mail anna@example.org\n".getBytes(StandardCharsets.UTF_8));
            list.add("b000008.pstore.console-ramoops-0.txt 30");
            List<BootLogs.Start> starts = BootLogs.parse(list);
            BootLogs.Caps caps = new BootLogs.Caps(2).set("log", 0, BootLogs.CHUNK_LOG, 2 * BootLogs.CHUNK_LOG)
                    .set("imp", 0, 0, BootLogs.CHUNK_SMALL).set("imp", 1, 0, BootLogs.CHUNK_SMALL);
            List<String> notes = new ArrayList<>();
            Scrubber sc = new Scrubber();
            List<BootLogs.Out> outs = BootLogs.write(ex, starts, caps, () -> {
                LogcatFilter f = new LogcatFilter(Collections.emptySet(), 10070, true);
                return f::keep;
            }, sc::scrub, out, () -> false, notes);
            java.util.Map<String, File> by = new java.util.HashMap<>();
            for (BootLogs.Out o : outs) by.put(o.zipName, o.file);
            String log0 = gunzip(by.get("boots/start-0/log.txt.gz"));
            check(log0.contains("chunk 1 ") && !log0.contains("chunk 2 ") && log0.contains("chunk 5 ") && log0.contains("chunk 6 ")
                    && log0.indexOf("chunk 1 ") < log0.indexOf("left out here") && log0.indexOf("left out here") < log0.indexOf("chunk 5 "),
                    "this start: the first chunk, a left-out line, the last two (open one included)");
            check(!log0.contains("hunter2") && !log0.contains("private "), "kept lines scrubbed again, user app lines dropped");
            check(gunzip(by.get("boots/start-0/imp.txt.gz")).contains("important one"), "imp of this start");
            check(!by.containsKey("boots/start-1/log.txt.gz") && gunzip(by.get("boots/start-1/imp.txt.gz")).contains("older start important"),
                    "an older start: its important lines only (caps)");
            String ps = new String(Files.readAllBytes(by.get("boots/start-1/pstore/console-ramoops-0.txt").toPath()), StandardCharsets.UTF_8);
            check(ps.contains("panic") && !ps.contains("anna@"), "pstore of the start that stopped, scrubbed");
            check(by.containsKey("boots/start-0/info.txt"), "info of each start");
            check(notes.size() == 3 && notes.get(0).contains("1 first + 2 last of 6"), "one note per stream: " + notes);

            // the zip takes them whole, uncompressed, outside the limit
            List<ReportZip.Part> parts = new ArrayList<>();
            parts.add(ReportZip.Part.text("summary.txt", "hello"));
            File big = new File(dir, "big.gz");
            byte[] rnd = new byte[300_000];
            new java.util.Random(7).nextBytes(rnd);
            Files.write(big.toPath(), rnd);
            parts.add(ReportZip.Part.raw("boots/start-0/log.txt.gz", big));
            File z = new File(dir, "r.zip");
            check(ReportZip.writeWithin(z, parts, 10_000) == 1, "raw parts do not count against the limit");
            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(z)) {
                java.util.zip.ZipEntry e = zf.getEntry("boots/start-0/log.txt.gz");
                check(e != null && Arrays.equals(zf.getInputStream(e).readAllBytes(), rnd), "a raw part goes in byte for byte");
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** The projector may have started and ended again before anybody looked: the log of the start between says nothing about the fault. */
    @Test void theStartThatEndedHard() throws Exception {
        File dir = Files.createTempDirectory("ended").toFile();
        try {
            File ex = new File(dir, "export"), out = new File(dir, "out");
            ex.mkdirs();
            out.mkdirs();
            List<String> list = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                Files.write(new File(ex, "b00000" + i + ".info.txt").toPath(), ("start=" + i + "\nboot_id=boot-" + i + "\n").getBytes(StandardCharsets.UTF_8));
                list.add("b00000" + i + ".info.txt 20");
            }
            // the second start left the record of a panic and the end of logcat, and nothing else is left of it
            Files.write(new File(ex, "b000002.pstore.dmesg-ramoops-0.txt").toPath(), "Panic#1\n".getBytes(StandardCharsets.UTF_8));
            Files.write(new File(ex, "b000002.pstore.logcat_pmsg.txt").toPath(), ("12-19 12:16:19.559  1000   665   704 I SurfaceFlinger: ours\n"
                    + "12-19 12:16:19.560 10123   700   704 I SomeUserApp: theirs\n").getBytes(StandardCharsets.UTF_8));
            Files.write(new File(ex, "b000003.pstore.console-ramoops-0.txt").toPath(), "reboot: Power down\n".getBytes(StandardCharsets.UTF_8));
            list.addAll(Arrays.asList("b000002.pstore.dmesg-ramoops-0.txt 8", "b000002.pstore.logcat_pmsg.txt 100", "b000003.pstore.console-ramoops-0.txt 19"));
            List<BootLogs.Start> starts = BootLogs.parse(list);
            check(ids(BootLogs.ended(ex, starts, "boot-1")).equals("b000004 b000001"), "the start with this id, three back");
            check(ids(BootLogs.ended(ex, starts, "boot-9")).equals("b000004"), "its log is gone, and no other takes its place");
            check(ids(BootLogs.ended(ex, starts, "")).equals("b000004 b000002"), "without an id the newest one with a panic");
            check(ids(BootLogs.ended(ex, starts.subList(0, 2), "")).equals("b000004 b000003"), "else the one before");
            check(BootLogs.ended(ex, new ArrayList<>(), "").isEmpty(), "nothing is kept");

            java.util.Map<String, File> by = new java.util.HashMap<>();
            for (BootLogs.Out o : BootLogs.write(ex, BootLogs.ended(ex, starts, "boot-2"), BootLogs.Caps.stop(), () -> {
                LogcatFilter f = new LogcatFilter(Collections.emptySet(), 10070, false);
                return f::keep;
            }, new Scrubber()::scrub, out, () -> false, new ArrayList<>())) by.put(o.zipName, o.file);
            check(by.containsKey("boots/start-2/pstore/dmesg-ramoops-0.txt"), "what the kernel had in memory goes along, under its true place: " + by.keySet());
            String pmsg = new String(Files.readAllBytes(by.get("boots/start-2/pstore/logcat_pmsg.txt").toPath()), StandardCharsets.UTF_8);
            check(pmsg.contains("ours") && !pmsg.contains("theirs"), "no lines of apps of the user");

            BootLogs.Caps both = BootLogs.Caps.stop().and(BootLogs.Caps.crash());
            int log = BootLogs.stream("log");
            check(both.starts == 2 && both.tail(log, 0) == BootLogs.Caps.crash().tail(log, 0) && both.tail(log, 1) == BootLogs.Caps.stop().tail(log, 1),
                    "a report about both takes both");
        } finally {
            deleteTree(dir);
        }
    }

    private static String ids(List<BootLogs.Start> starts) {
        StringBuilder sb = new StringBuilder();
        for (BootLogs.Start s : starts) sb.append(sb.length() > 0 ? " " : "").append(s.id);
        return sb.toString();
    }

    @Test void theLogHelper() throws Exception {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String t = RootLogs.token(i % 3 == 0 ? Long.MAX_VALUE : 123_456_789L);
            if (!RootLogs.valid(t)) { check(false, "token in the helper's alphabet: " + t); break; }
            tokens.add(t);
        }
        check(tokens.size() == 200, "tokens are fresh");
        for (String bad : new String[] {"", null, "ABC", "a b", "a;rm", "x$(id)", "../x", "abcdefghijklmnopqrstuvwxy", "k_1"}) {
            check(!RootLogs.valid(bad), "token refused like the helper does: " + bad);
        }
        check(RootLogs.valid("abcdefghijklmnopqrstuvwx"), "24 characters are fine");

        check(RootLogs.parse("t1 ok", "t1") == RootLogs.Answer.OK, "answer ok");
        check(RootLogs.parse("t1 busy", "t1") == RootLogs.Answer.BUSY, "answer busy");
        check(RootLogs.parse("t1 none", "t1") == RootLogs.Answer.NONE, "answer none");
        check(RootLogs.parse("t1 refused", "t1") == RootLogs.Answer.REFUSED, "answer refused");
        check(RootLogs.parse("t1-2 ok", "t1") == null, "another token's answer is not ours");
        check(RootLogs.parse("aa-1 ok", "bb-2") == null, "an older token of the same length is not ours");
        check(RootLogs.parse("t1", "t1") == null && RootLogs.parse("", "t1") == null && RootLogs.parse(null, "t1") == null,
                "no answer yet");
        check(RootLogs.parse("t1 maybe", "t1") == null, "an unknown word is no answer");

        FakeProps p = new FakeProps();
        p.answer = "ok";
        p.delay = 3;
        FakeClock c = new FakeClock();
        check(RootLogs.request(p, c, "r-1") == RootLogs.Answer.OK, "request: the helper's ok");
        check(p.sets.equals(Collections.singletonList(RootLogs.PROP_REQ + "=r-1")), "request: only the token was set");
        check(c.t == 3 * RootLogs.POLL_MS, "request: polled until the answer");

        p = new FakeProps();
        p.v.put(RootLogs.PROP_DONE, "old-1 ok");
        c = new FakeClock();
        check(RootLogs.request(p, c, "r-2") == RootLogs.Answer.TIMEOUT, "request: an older answer is no answer, timeout");
        check(c.t >= RootLogs.TIMEOUT_MS && c.t < RootLogs.TIMEOUT_MS + 2 * RootLogs.POLL_MS, "request: gives up at the timeout");

        p = new FakeProps();
        c = new FakeClock();
        c.cancelAfter = 4;
        check(RootLogs.request(p, c, "r-3") == RootLogs.Answer.CANCELED, "request: cancel stops the wait");
        check(c.t < 1000, "request: cancel stops at once");

        p = new FakeProps();
        check(RootLogs.request(p, new FakeClock(), "BAD token") == RootLogs.Answer.NONE && p.sets.isEmpty(),
                "request: an invalid token is never sent");
        p = new FakeProps();
        p.refuseSet = true;
        check(RootLogs.request(p, new FakeClock(), "r-4") == RootLogs.Answer.NONE, "request: a refused set is none");

        File d = Files.createTempDirectory("rootlogs").toFile();
        check(!RootLogs.fresh(d, "r-5"), "fresh: no token file");
        Files.write(new File(d, "token").toPath(), "r-4\n".getBytes(StandardCharsets.UTF_8));
        check(!RootLogs.fresh(d, "r-5"), "fresh: the files of another request");
        Files.write(new File(d, "token").toPath(), "r-5\n".getBytes(StandardCharsets.UTF_8));
        check(RootLogs.fresh(d, "r-5"), "fresh: the files of this request");

        // an answer that comes after the wait still counts
        p = new FakeProps();
        p.v.put(RootLogs.PROP_DONE, "r-5 ok");
        check(RootLogs.late(p, d, "r-5"), "late: the helper's ok after the wait with its files");
        check(!RootLogs.late(p, d, "r-7"), "late: another token's answer is not ours");
        p.v.put(RootLogs.PROP_DONE, "r-5 busy");
        check(!RootLogs.late(p, d, "r-5"), "late: busy gives no files");
        p.v.put(RootLogs.PROP_DONE, "r-8 ok");
        check(!RootLogs.late(p, d, "r-8"), "late: an ok whose files are gone (token file of another request) is no answer");

        p = new FakeProps();
        RootLogs.ack(p, "r-5");
        check(p.sets.equals(Collections.singletonList(RootLogs.PROP_ACK + "=r-5")), "ack: the token in the ack property");
        p.refuseSet = true;
        RootLogs.ack(p, "r-6");                                   // must not throw

        // a timeout says why the helper gave nothing (three Z9X units sent every report without the system log and the
        // summary said only "timeout"): init's state of the service and the helper's last answer in its own words
        check(RootLogs.PROP_SVC.equals("init.svc.lumen_report"), "wait state: init's property of the helper service");
        check(RootLogs.waitState("", null, "r-9").equals("helper not started in this boot, no answer in this boot"),
                "wait state: never started, no answer: " + RootLogs.waitState("", null, "r-9"));
        check(RootLogs.waitState(null, "", "r-9").equals("helper not started in this boot, no answer in this boot"),
                "wait state: missing values read as not started, no answer");
        check(RootLogs.waitState("running", "old-1 ok", "r-9").equals("helper running, last answer ok to an earlier request"),
                "wait state: still running after an earlier request: " + RootLogs.waitState("running", "old-1 ok", "r-9"));
        check(RootLogs.waitState("stopped", "old-1 busy", "r-9").equals("helper stopped, last answer busy to an earlier request"),
                "wait state: ended, its last word busy to an earlier request");
        check(RootLogs.waitState("stopped", "r-9 ok", "r-9").equals("helper stopped, answered this request ok after the wait"),
                "wait state: answered this request too late: " + RootLogs.waitState("stopped", "r-9 ok", "r-9"));
        check(RootLogs.waitState("running", "r-90 ok", "r-9").equals("helper running, last answer ok to an earlier request"),
                "wait state: a longer token that starts like ours is another request");
        check(RootLogs.waitState("restarting", "old-1 maybe", "r-9").equals("helper restarting, last answer unreadable to an earlier request"),
                "wait state: an unknown answer word is unreadable");
        check(RootLogs.waitState("running", "r-9", "r-9").equals("helper running, last answer unreadable to an earlier request"),
                "wait state: a done value without a word is unreadable");
        check(RootLogs.waitState("run ning; rm", "old-1 ok", "r-9").startsWith("helper unreadable, "),
                "wait state: a service state that is not an init word is unreadable");
        check(!RootLogs.waitState("running", "zz-secret-7 ok", "r-9").contains("zz-secret-7"),
                "wait state: never prints another request's token");

        // the helper's logcat as root goes through the same filter: system and image apps, crash of any app
        LogcatFilter f = new LogcatFilter(new HashSet<>(Collections.singletonList(10057)), 10057, true);
        check(f.keep("--------- beginning of main"), "helper log: divider");
        check(f.keep("11-26 10:00:00.001  1000  1200  1210 I HdmiControlService: <Report Physical Address> 2.0.0.0"),
                "helper log: a system line");
        check(!f.keep("11-26 10:00:00.007 10101  2100  2101 D OkHttp: GET /feed"), "helper log: a user app line stays out");
        check(f.keep("--------- switch to events") && f.keep("11-26 10:00:00.011  1000  1200  1214 I am_proc_start: [0,2000]"),
                "helper log: the events buffer");
        check(f.sawOtherProcesses(), "helper log: counted as full log access");
        for (String k : new String[] {"logcat.txt", "crash.txt", "kernel.txt"}) {
            check(Arrays.asList(RootLogs.LOGCAT, RootLogs.CRASH, RootLogs.KERNEL).contains(k), "helper file name " + k);
        }
        check(Arrays.asList(RootLogs.DUMPSYS).equals(Arrays.asList("hdmi_control", "audio", "power")), "helper dumpsys list");
    }

    @Test void theWorkFolders() throws Exception {
        // a report screen's run folder after a report with the kept starts (BootLogs writes boots/start-N/...)
        File cache = Files.createTempDirectory("lumen_report_dirs").toFile();
        File run = new File(cache, "report/run1");
        File start0 = new File(run, "boots/start-0"), pstore = new File(run, "boots/start-1/pstore");
        check(start0.mkdirs() && pstore.mkdirs(), "work dirs: the fixture folders");
        Files.write(new File(run, "lumen-report.zip").toPath(), new byte[] {1});
        Files.write(new File(run, "summary.txt").toPath(), new byte[] {2});
        Files.write(new File(start0, "log.txt.gz").toPath(), new byte[] {3});
        Files.write(new File(pstore, "console-ramoops-0.txt").toPath(), new byte[] {4});
        // a link inside must go, what it points at must stay
        File outside = new File(cache, "outside.txt");
        Files.write(outside.toPath(), new byte[] {5});
        Files.createSymbolicLink(new File(run, "boots/link").toPath(), outside.toPath());
        File outDir = new File(cache, "outside_dir");
        check(outDir.mkdirs(), "work dirs: the folder outside");
        Files.write(new File(outDir, "keep.txt").toPath(), new byte[] {6});
        Files.createSymbolicLink(new File(start0, "dirlink").toPath(), outDir.toPath());
        List<File> left = ReportDirs.deleteTree(run);
        check(left.isEmpty() && !run.exists(), "work dirs: the run folder goes with boots/start-N/ inside (left " + left + ")");
        // the exact step that failed: the next report of the app makes the same folder again
        check(run.mkdirs(), "work dirs: the same run folder can be made again (was: report failed (COLLECT): no dir)");
        check(outside.isFile() && new File(outDir, "keep.txt").isFile(), "work dirs: a link is deleted, never followed");
        // report_auto: the automatic report's folder, emptied and made again at each report
        File auto = new File(cache, "report_auto");
        File autoBoots = new File(auto, "boots/start-0");
        check(autoBoots.mkdirs(), "work dirs: report_auto fixture");
        Files.write(new File(autoBoots, "imp.txt.gz").toPath(), new byte[] {7});
        check(ReportDirs.deleteTree(auto).isEmpty() && auto.mkdirs(), "work dirs: report_auto comes back for the next automatic report");
        check(ReportDirs.deleteTree(null).isEmpty() && ReportDirs.deleteTree(new File(cache, "none")).isEmpty(),
                "work dirs: nothing to delete is no failure");
        check(ReportDirs.deleteTree(cache).isEmpty() && !cache.exists(), "work dirs: the fixture is gone");
    }

    private static void deleteTree(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File x : fs) deleteTree(x);
        f.delete();
    }

    private static String read(ZipFile z, ZipEntry e) throws Exception {
        try (InputStream in = z.getInputStream(e)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
