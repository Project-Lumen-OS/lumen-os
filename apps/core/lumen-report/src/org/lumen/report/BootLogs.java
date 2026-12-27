// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The persistent log of the last starts (image/lumen_report.sh keep) in a report. The log helper hands the app hard
 * links of the kept chunks in {@link #DIR} and their list in persist.txt ("&lt;start&gt;.&lt;file&gt; &lt;bytes&gt;"):
 * per start (bNNNNNN, the newest is this start) log.N (logcat main, system, events, crash, radio), imp.N (its
 * important lines), kernel.N (dmesg), snap.N (dumpsys snapshots), anr.N (system_server while an app did not answer), pstore files of its
 * hard stop and info.txt.
 * {@link Caps} says how much of each stream a report takes per start age (0 = this start, 1 = the one before, ...):
 * the whole stream when it fits, else its first chunks (the boot) and its last ones (the moments before the end), with
 * one line naming what was left out between them. Every line passes the report's filter (LogcatFilter for everything of
 * logcat: no lines of apps the user installed) and the Scrubber again, and goes gzipped into the report as
 * boots/start-K/&lt;stream&gt;.txt.gz (stored as is in the zip). Plain Java, host-tested in ReportTest.
 */
final class BootLogs {
    static final String DIR = "/data/misc/lumen_logs/export";
    static final String LIST = "persist.txt";
    /** The chunk sizes of lumen_report.sh (CHUNK_LOG, CHUNK_SMALL): a finished chunk holds about this much text. */
    static final long CHUNK_LOG = 4L << 20, CHUNK_SMALL = 1L << 20;
    static final List<String> STREAMS = List.of("log", "imp", "kernel", "snap", "anr");

    /** Raw bytes per stream and place in the list of starts (0 = this one, 1, then 2 for every other): head + tail. */
    static final class Caps {
        final int starts;
        final long[][] head = new long[STREAMS.size()][3], tail = new long[STREAMS.size()][3];

        Caps(int starts) {
            this.starts = starts;
        }

        Caps set(String stream, int age, long head, long tail) {
            int s = stream(stream);
            this.head[s][age] = head;
            this.tail[s][age] = tail;
            return this;
        }

        long head(int stream, int age) {
            return head[stream][Math.min(age, 2)];
        }

        long tail(int stream, int age) {
            return tail[stream][Math.min(age, 2)];
        }

        /**
         * A manual report: this start (its boot and its last hours: 8 + 40 MiB of log) and the one before (8 + 24 MiB:
         * its boot and the moments before it ended), the important lines, kernel log and snapshots of every start. At
         * most about 134 MiB of text: the app filters and scrubs every line again (Scrubber, about 10 MB/s on a desktop,
         * far less on a projector), zipped about a tenth of it.
         */
        static Caps manual() {
            Caps c = new Caps(6);
            c.set("log", 0, 8L << 20, 40L << 20).set("log", 1, 8L << 20, 24L << 20);
            for (int age = 0; age < 2; age++) c.set("imp", age, 2L << 20, 6L << 20).set("kernel", age, 1L << 20, 3L << 20);
            c.set("snap", 0, 0, 4L << 20).set("snap", 1, 0, 2L << 20).set("anr", 0, 0, 3L << 20).set("anr", 1, 0, 3L << 20);
            return c.set("imp", 2, 1L << 20, 3L << 20).set("kernel", 2, 0, 1L << 20).set("snap", 2, 0, 1L << 20);
        }

        /** An automatic report of a start that ended hard: its end, and how this one began. */
        static Caps stop() {
            return new Caps(2).set("log", 1, 2L << 20, 14L << 20).set("imp", 1, 1L << 20, 3L << 20)
                    .set("kernel", 1, 0, 2L << 20).set("snap", 1, 0, 1L << 20).set("imp", 0, 1L << 20, 0)
                    .set("kernel", 0, 1L << 20, 0);
        }

        /** An automatic crash or ANR report: the minutes before it in this start. */
        static Caps crash() {
            return new Caps(1).set("log", 0, 0, 4L << 20).set("imp", 0, 0, 2L << 20).set("kernel", 0, 0, 1L << 20).set("anr", 0, 0, 3L << 20);
        }

        /** Both, for a report with incidents of both. */
        Caps and(Caps o) {
            Caps c = new Caps(Math.max(starts, o.starts));
            for (int s = 0; s < STREAMS.size(); s++) {
                for (int age = 0; age < 3; age++) {
                    c.head[s][age] = Math.max(head[s][age], o.head[s][age]);
                    c.tail[s][age] = Math.max(tail[s][age], o.tail[s][age]);
                }
            }
            return c;
        }
    }

    static int stream(String name) {
        int i = STREAMS.indexOf(name);
        if (i < 0) throw new IllegalArgumentException(name);
        return i;
    }

    /** One kept file: its export name, start, stream (log, imp, kernel, snap, pstore, info, budget) and index. */
    static final class Item {
        final String name, start, stream;
        final int index;
        final long bytes;
        final boolean gz;

        Item(String name, String start, String stream, int index, long bytes) {
            this.name = name;
            this.start = start;
            this.stream = stream;
            this.index = index;
            this.bytes = bytes;
            this.gz = name.endsWith(".gz");
        }

        /** The text this chunk holds: a finished (compressed) chunk is about a chunk, an open one its size. */
        long raw() {
            long chunk = "log".equals(stream) ? CHUNK_LOG : CHUNK_SMALL;
            return gz ? chunk : bytes;
        }
    }

    /** One start's files, chunks in order. */
    static final class Start {
        final String id;
        final List<List<Item>> streams = new ArrayList<>();
        final List<Item> pstore = new ArrayList<>();
        Item info;
        /** 0 = this start, 1 = the one before it. */
        int age;

        Start(String id) {
            this.id = id;
            for (int i = 0; i < STREAMS.size(); i++) streams.add(new ArrayList<>());
        }
    }

    /** A line of persist.txt: a file of a start ("b000002.log.000001.txt.gz 400"), a chunk of a stream or another one. */
    private static final Pattern FILE = Pattern.compile(
            "(?<name>(?<start>b\\d{6})\\.(?:(?<stream>[a-z]+)\\.(?<index>\\d{6})\\.[\\w.-]+|(?<info>info\\.txt)|pstore\\.[\\w.-]*)) (?<bytes>\\d{1,18})");

    /** The starts of persist.txt, newest first; lines that do not parse are skipped. */
    static List<Start> parse(List<String> lines) {
        TreeMap<String, Start> by = new TreeMap<>(Comparator.reverseOrder());
        for (String l : lines) {
            Matcher m = FILE.matcher(l.trim());
            if (!m.matches()) continue;
            String name = m.group("name"), stream = m.group("stream");
            Start s = by.computeIfAbsent(m.group("start"), Start::new);
            long bytes = Long.parseLong(m.group("bytes"));
            if (m.group("info") != null) {
                s.info = new Item(name, s.id, "info", 0, bytes);
            } else if (stream == null) {
                s.pstore.add(new Item(name, s.id, "pstore", 0, bytes));
            } else if (STREAMS.contains(stream)) {
                s.streams.get(stream(stream)).add(new Item(name, s.id, stream, Integer.parseInt(m.group("index")), bytes));
            }
        }
        List<Start> out = new ArrayList<>(by.values());
        for (Start s : out) for (List<Item> c : s.streams) c.sort(Comparator.comparingInt(i -> i.index));
        for (int i = 0; i < out.size(); i++) out.get(i).age = i;
        return out;
    }

    /**
     * This start and the one that ended hard, which is not always the one before: the projector may have started and ended again before anybody
     * looked. {@code boot} is its id of the kernel. Without one it is the newest start with the record of a panic, else the one before.
     */
    static List<Start> ended(File exportDir, List<Start> starts, String boot) {
        Start found = null;
        for (Start s : starts) {
            if (s.age == 0 || found != null) continue;
            if (boot.isEmpty() ? s.pstore.stream().anyMatch(i -> i.name.contains(".pstore.dmesg-")) : boot.equals(bootId(exportDir, s))) found = s;
        }
        if (found == null && boot.isEmpty() && starts.size() > 1) found = starts.get(1);
        List<Start> out = new ArrayList<>(starts.subList(0, Math.min(1, starts.size())));
        if (found != null) out.add(found);
        return out;
    }

    private static String bootId(File exportDir, Start s) {
        String info = s.info == null ? null : AliveFile.read(new File(exportDir, s.info.name));
        if (info != null) for (String l : info.split("\n")) if (l.startsWith("boot_id=")) return l.substring(8);
        return "";
    }

    /** The chunks a report takes of one stream: the first ones up to head, the last ones up to tail. */
    static final class Pick {
        final List<Item> head = new ArrayList<>(), tail = new ArrayList<>();
        int skipped;
        long skippedRaw;
    }

    static Pick pick(List<Item> chunks, long head, long tail) {
        Pick p = new Pick();
        int n = chunks.size(), i = 0, j = n;
        long h = 0, t = 0;
        while (i < n && head > 0 && (p.head.isEmpty() || h + chunks.get(i).raw() <= head)) {
            h += chunks.get(i).raw();
            p.head.add(chunks.get(i++));
        }
        while (j > i && tail > 0 && (p.tail.isEmpty() || t + chunks.get(j - 1).raw() <= tail)) {
            t += chunks.get(j - 1).raw();
            p.tail.add(0, chunks.get(--j));
        }
        for (int k = i; k < j; k++) {
            p.skipped++;
            p.skippedRaw += chunks.get(k).raw();
        }
        return p;
    }

    /** A file for the report zip (taken as is) under its zip name. */
    static final class Out {
        final String zipName;
        final File file;

        Out(String zipName, File file) {
            this.zipName = zipName;
            this.file = file;
        }
    }

    /**
     * The chosen chunks of every start, filtered and scrubbed, as gz files in {@code outDir}. logFilters gives a
     * fresh filter for each logcat stream (true = the line stays); notes gets one line per stream.
     */
    static List<Out> write(File exportDir, List<Start> starts, Caps caps, Supplier<Predicate<String>> logFilters, UnaryOperator<String> scrub,
                           File outDir, BooleanSupplier cancel, List<String> notes) throws IOException {
        Copy copy = new Copy(exportDir, outDir, logFilters, scrub, cancel, notes);
        for (int at = 0; at < Math.min(caps.starts, starts.size()); at++) {
            Start s = starts.get(at);
            boolean any = false;
            for (int st = 0; st < STREAMS.size(); st++) {
                long head = caps.head(st, at), tail = caps.tail(st, at);
                if (head + tail <= 0 || s.streams.get(st).isEmpty()) continue;
                copy.stream(s, st, head, tail);
                any = true;
            }
            if (any || s.age == 0 || !s.pstore.isEmpty()) copy.plain(s);
        }
        return copy.out;
    }

    /** Writes the files of one report. */
    private static final class Copy {
        private static final int BUFFER = 64 * 1024;
        final List<Out> out = new ArrayList<>();
        private final File from, to;
        private final Supplier<Predicate<String>> logFilters;
        private final UnaryOperator<String> scrub;
        private final BooleanSupplier cancel;
        private final List<String> notes;
        /** of the stream that is written: its lines that were kept and left out, and the characters written so far */
        private long kept, dropped, chars;

        Copy(File from, File to, Supplier<Predicate<String>> logFilters, UnaryOperator<String> scrub, BooleanSupplier cancel, List<String> notes) {
            this.from = from;
            this.to = to;
            this.logFilters = logFilters;
            this.scrub = scrub;
            this.cancel = cancel;
            this.notes = notes;
        }

        private File add(Start s, String name) {
            File f = new File(to, "start" + s.age + "_" + name.replace('/', '_'));
            out.add(new Out(dir(s) + name, f));
            return f;
        }

        private static String dir(Start s) { return "boots/start-" + s.age + "/"; }

        void stream(Start s, int stream, long head, long tail) throws IOException {
            List<Item> chunks = s.streams.get(stream);
            String name = STREAMS.get(stream) + ".txt.gz";
            Pick p = pick(chunks, head, tail);
            Predicate<String> filter = stream <= 1 ? logFilters.get() : l -> true;
            long budget = head + tail + (head + tail) / 4 + BUFFER;
            kept = dropped = chars = 0;
            try (Writer w = writer(new GZIPOutputStream(new FileOutputStream(add(s, name)), BUFFER))) {
                for (Item c : p.head) lines(c, w, filter, budget);
                if (p.skipped > 0) {
                    w.write(String.format(Locale.US, "[... %d chunks of this start (about %d MB) are left out here"
                            + " to keep the report small; imp.txt.gz has their important lines ...]\n",
                            p.skipped, p.skippedRaw >> 20));
                }
                for (Item c : p.tail) lines(c, w, filter, budget);
            }
            notes.add(String.format(Locale.US, "%s%s: %s, chunks %d first + %d last of %d, %d lines, %d left out",
                    dir(s), name, s.id, p.head.size(), p.tail.size(), chunks.size(), kept, dropped));
        }

        /** What the kernel kept of a hard stop, and info.txt. */
        void plain(Start s) throws IOException {
            List<Item> all = new ArrayList<>(s.pstore);
            if (s.info != null) all.add(0, s.info);
            for (Item i : all) {
                String name = i == s.info ? "info.txt" : "pstore/" + i.name.substring(15);
                // the end of logcat as the kernel kept it has the lines of every app
                Predicate<String> filter = name.equals("pstore/logcat_pmsg.txt") ? logFilters.get() : l -> true;
                chars = 0;
                try (Writer w = writer(new FileOutputStream(add(s, name)))) {
                    lines(i, w, filter, 4L << 20);
                }
            }
        }

        private static Writer writer(OutputStream to) { return new BufferedWriter(new OutputStreamWriter(to, StandardCharsets.UTF_8), BUFFER); }

        /** The lines of one file through the filter and the scrub; past {@code budget} characters the stream stops (a safety cap over the chunk choice). */
        private void lines(Item i, Writer w, Predicate<String> filter, long budget) throws IOException {
            try (InputStream raw = new FileInputStream(new File(from, i.name));
                    BufferedReader r = new BufferedReader(new InputStreamReader(i.gz ? new GZIPInputStream(raw, BUFFER) : raw, StandardCharsets.UTF_8), BUFFER)) {
                String line;
                for (long n = 1; (line = r.readLine()) != null; n++) {
                    if ((n & 1023) == 0 && cancel.getAsBoolean()) throw new CanceledException();
                    if (!filter.test(line)) {
                        dropped++;
                        continue;
                    }
                    if (chars > budget) break;
                    String s = scrub.apply(line);
                    w.write(s);
                    w.write('\n');
                    chars += s.length() + 1;
                    kept++;
                }
            } catch (EOFException e) {
                w.write("[... this chunk ends early: it was cut by a power loss ...]\n");
            }
        }
    }
}
