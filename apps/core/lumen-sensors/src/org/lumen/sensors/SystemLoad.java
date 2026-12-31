// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How busy the projector is: its processor, memory and network, what had to wait for memory and for the storage, and how warm the processor is. Kernel files only, no
 * vendor call. The sensor card and Lumen Core's capability system look here, and they share one look: a second question within {@link #MIN_MS} gets the answer of
 * the first. Who does not ask costs nothing, there is no timer. A file that cannot be read leaves its fields empty. Any thread.
 */
public final class SystemLoad {
    /** The files of the kernel by their paths. */
    public interface Files {
        String read(String path) throws IOException;
    }

    public static final long MIN_MS = 1_000;
    /** After a longer pause the next look starts anew: a load of the last hour is not the load of now. */
    public static final long STALE_MS = 15_000;
    public static final Files KERNEL = path -> new String(java.nio.file.Files.readAllBytes(Path.of(path)), StandardCharsets.UTF_8);
    static final String STAT = "/proc/stat", MEMORY = "/proc/meminfo", ZONE = "/sys/class/thermal/thermal_zone0/temp", NETWORK = "/proc/net/dev",
            MEMORY_WAITS = "/proc/pressure/memory", STORAGE_WAITS = "/proc/pressure/io";

    /** The one of this app, for everybody in it. Its clock stands still in a sleep, as the counters of the kernel do. */
    public static final SystemLoad HERE = new SystemLoad(KERNEL, () -> System.nanoTime() / 1_000_000);

    /** One look. What this projector does not tell is null, and so is every share of the time in a look that has none before it. */
    public static final class Look {
        /** Percent: the whole processor, its busiest core, and the time in which something stood still for want of memory or for the storage. */
        public Integer cpu, core, memoryWait, storageWait;
        /** Degrees C of the processor. */
        public Integer temp;
        /** MB. Free is what apps can still have, with the caches that the kernel gives up for them. */
        public Integer memory, memoryFree, swap, swapFree;
        /** kbit/s. */
        public Integer down, up;
        /** Cores that are on, 0 unknown. */
        public int cores;

        /** Percent of the memory in use. */
        Integer memoryUsed() { return memory == null || memoryFree == null || memory <= 0 ? null : percent(memory - memoryFree, memory); }
    }

    private static final Pattern WAITED = Pattern.compile("some .*total=(\\d+)");

    private final Files files;
    private final LongSupplier clock;
    private Look last;
    private long at;
    /** The counters of the last look: busy and all ticks of "cpu", "cpu0" ..., microseconds of waiting, bytes in and out of each interface. */
    private Map<String, long[]> ticks = Map.of(), traffic = Map.of();
    private final Map<String, Long> waited = new HashMap<>();

    public SystemLoad(Files files, LongSupplier clock) {
        this.files = files;
        this.clock = clock;
    }

    /** How it is now, at most {@link #MIN_MS} old. */
    public synchronized Look look() {
        long now = clock.getAsLong();
        if (last != null && now - at < MIN_MS) return last;
        if (last == null || now - at > STALE_MS) {
            ticks = traffic = Map.of();
            waited.clear();
        }
        long ms = now - at;
        Look l = new Look();
        processor(l);
        memory(l);
        l.temp = temperature();
        l.memoryWait = waited(MEMORY_WAITS, ms);
        l.storageWait = waited(STORAGE_WAITS, ms);
        network(l, ms);
        at = now;
        last = l;
        return l;
    }

    private String read(String path) {
        try {
            return files.read(path);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** "cpu0 user nice system idle iowait irq softirq steal ...": the core did nothing in idle and iowait. */
    private void processor(Look l) {
        Map<String, long[]> is = new HashMap<>();
        for (String line : read(STAT).lines().takeWhile(s -> s.startsWith("cpu")).toList()) {
            String[] f = line.split("\\s+");
            long all = 0, idle = 0;
            for (int k = 1; k < f.length && k <= 8; k++) {
                all += Long.parseLong(f[k]);
                if (k == 4 || k == 5) idle += Long.parseLong(f[k]);
            }
            long[] was = ticks.get(f[0]);
            is.put(f[0], new long[] {all - idle, all});
            boolean whole = f[0].equals("cpu");
            if (!whole) l.cores++;
            if (was == null || all <= was[1]) continue;                    // the first look, or a core that was off meanwhile
            int busy = percent(all - idle - was[0], all - was[1]);
            if (whole) l.cpu = busy;
            else if (l.core == null || busy > l.core) l.core = busy;
        }
        ticks = is;
    }

    private void memory(Look l) {
        for (String line : read(MEMORY).lines().toList()) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            switch (line.substring(0, colon)) {
                case "MemTotal" -> l.memory = mb(line);
                case "MemAvailable" -> l.memoryFree = mb(line);
                case "SwapTotal" -> l.swap = mb(line);
                case "SwapFree" -> l.swapFree = mb(line);
                default -> { }
            }
        }
    }

    private static int mb(String line) { return (int) (Long.parseLong(line.replaceAll("\\D", "")) / 1024); }

    private Integer temperature() {
        String milli = read(ZONE).trim();
        return milli.matches("-?\\d+") ? SensorValues.temp(Long.parseLong(milli) / 1000.0) : null;
    }

    /** The kernel's own clock of the waiting ("some": at least one task stood still), so nothing between two looks is lost. A kernel without it has no file. */
    private Integer waited(String path, long ms) {
        Matcher m = WAITED.matcher(read(path));
        if (!m.find()) return null;
        long is = Long.parseLong(m.group(1));
        Long was = waited.put(path, is);
        return was == null ? null : percent(is - was, ms * 1000);
    }

    /** The interface that carried the most since the last look. With a VPN or a hotspot the same bytes pass two of them, so they are not added up. */
    private void network(Look l, long ms) {
        Map<String, long[]> is = new HashMap<>();
        long most = -1;
        for (String line : read(NETWORK).lines().toList()) {
            int colon = line.indexOf(':');
            String name = colon < 0 ? "lo" : line.substring(0, colon).trim();
            if (name.equals("lo")) continue;                               // the head of the table, and what the apps say to each other
            String[] f = line.substring(colon + 1).trim().split("\\s+");
            long[] now = {Long.parseLong(f[0]), Long.parseLong(f[8])}, was = traffic.get(name);
            is.put(name, now);
            if (was == null || now[0] < was[0] || now[1] < was[1]) continue;
            long down = now[0] - was[0], up = now[1] - was[1];
            if (down + up <= most) continue;
            most = down + up;
            l.down = (int) (down * 8 / ms);
            l.up = (int) (up * 8 / ms);
        }
        traffic = is;
    }

    static int percent(long part, long whole) { return (int) Math.max(0, Math.min(100, Math.round(part * 100.0 / whole))); }
}
