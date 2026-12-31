// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.sensors.SystemLoad;

/**
 * Core's capability "system" (level 19): how busy the projector is, and which apps take the most. It only reads: the files of the kernel ({@link SystemLoad}, the one look
 * that the sensor card has too) and what Android itself knows of its apps. The time of the processor comes from the kernel's own sum for each app, for Android hides the
 * processes of one app from every other. The memory of an app is the size that Android measured for its own use a while ago: to measure it anew would stop that app
 * for a moment, and that may be the player. Nothing is looked at while nobody asks. Plain Java.
 */
public final class SystemCap implements CoreCalls.Capability {
    /** Android's side. */
    public interface Unit {
        /** Android itself calls the memory short. */
        boolean lowMemory();

        /** Percent of the time that something waits for memory, at which Android begins to close apps on this projector. */
        int closesAppsAt();

        /** {@code dumpsys activity oom}: the processes with their sizes, null when Android does not say it. */
        String processes();

        /** The name of the app with this user id as the user reads it, null for none. */
        String name(int uid);
    }

    /** So often who takes the most is looked up, and so often the sizes among it: they change slowly, and Android measures them seldom. */
    static final long APPS_MS = 5_000, SIZES_MS = 30_000;
    /** Names in each of the two lists. */
    static final int TOP = 3;
    /** "10123: USER_US SYSTEM_US": the time of the processor that each user id has had since the start, all of its processes together, also those that have ended. */
    static final String TIMES = "/proc/uid_cputime/show_uid_stat";
    /** All of Android and of the vendor: below it no user id is an app. */
    private static final int FIRST_APP = 10_000, FIRST_ISOLATED = 99_000, SYSTEM = 0;
    /** From here on a user id is that of an isolated process, as a page of a browser: Android gives it anew for each one, and only its list knows the app. */
    private static final int FIRST_PAGE = 90_000;
    /** "4321:com.app:remote/u0a123 (", the page of a browser "u0a123i45", the system "/1000". */
    private static final Pattern PROCESS = Pattern.compile("\\d+:\\S+/(?:u\\d+a(\\d+)(?:i(-?\\d+))?|\\S+) \\(");
    /** "lastPss=182MB", "1.2GB". The digits and the point are those of the language that the projector has. */
    private static final Pattern SIZE = Pattern.compile(" last(?:Pss|Rss)=(\\p{Nd}+(?:\\P{Nd}\\p{Nd}+)?)([KMG])B");

    private final SystemLoad load;
    private final SystemLoad.Files files;
    private final Unit unit;
    private final LongSupplier clock;

    private SystemLoad.Look looked;
    private Map<String, Object> said;

    /** Guards all below: Android may take a while for its list, and the numbers of the projector do not wait for it. */
    private final Object who = new Object();
    private Map<String, Object> apps;
    private long appsAt, sizesAt;
    private Map<Integer, Long> times = Map.of(), sizes = Map.of();
    /** The app that an isolated process belongs to, {@link #SYSTEM} for one that Android's list did not have. */
    private final Map<Integer, Integer> owners = new HashMap<>();

    public SystemCap(SystemLoad load, SystemLoad.Files files, Unit unit, LongSupplier clock) {
        this.load = load;
        this.files = files;
        this.unit = unit;
        this.clock = clock;
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.SYSTEM_LOAD, CoreProtocol.SYSTEM_APPS}; }

    @Override public Map<String, String> limits() { return Map.of("min_ms", String.valueOf(SystemLoad.MIN_MS), "apps_ms", String.valueOf(APPS_MS)); }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case CoreProtocol.SYSTEM_LOAD -> load();
            case CoreProtocol.SYSTEM_APPS -> apps();
            default -> null;
        };
    }

    private synchronized Map<String, Object> load() {
        SystemLoad.Look l = load.look();
        if (l == looked) return said;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(CoreProtocol.KEY_CPU, l.cpu);
        m.put(CoreProtocol.KEY_CORE, l.core);
        m.put(CoreProtocol.KEY_TEMP_SOC, l.temp);
        m.put(CoreProtocol.KEY_MEM_TOTAL, l.memory);
        m.put(CoreProtocol.KEY_MEM_FREE, l.memoryFree);
        m.put(CoreProtocol.KEY_SWAP_TOTAL, l.swap);
        m.put(CoreProtocol.KEY_SWAP_FREE, l.swapFree);
        m.put(CoreProtocol.KEY_MEM_LOW, unit.lowMemory() || l.memoryWait != null && l.memoryWait >= unit.closesAppsAt());
        m.put(CoreProtocol.KEY_MEM_WAIT, l.memoryWait);
        m.put(CoreProtocol.KEY_DISK_WAIT, l.storageWait);
        m.put(CoreProtocol.KEY_NET_DOWN, l.down);
        m.put(CoreProtocol.KEY_NET_UP, l.up);
        m.values().removeIf(v -> v == null);
        looked = l;
        said = m;
        return m;
    }

    private Map<String, Object> apps() {
        synchronized (who) {
            long now = clock.getAsLong();
            if (apps == null || now - appsAt >= APPS_MS) apps = apps(now);
            return apps;
        }
    }

    private Map<String, Object> apps(long now) {
        Map<Integer, Long> is = times();
        List<Integer> strangers = is.keySet().stream().filter(uid -> uid >= FIRST_PAGE && !owners.containsKey(uid) && is.get(uid) > times.getOrDefault(uid, 0L)).toList();
        if (apps == null || now - sizesAt >= SIZES_MS || !strangers.isEmpty()) {
            String processes = unit.processes();
            if (processes != null) sizes(processes);                       // a busy Android does not answer in time: what it said before is better than nothing
            strangers.forEach(uid -> owners.putIfAbsent(uid, SYSTEM));
            sizesAt = now;
        }
        Map<Integer, Long> used = new HashMap<>();
        if (!times.isEmpty() && now - appsAt <= SystemLoad.STALE_MS) {
            is.forEach((uid, us) -> used.merge(app(uid), Math.max(0, us - times.getOrDefault(uid, 0L)), Long::sum));
            // of microseconds of one core to percent of all of them
            double percent = (now - appsAt) * 1_000.0 * Math.max(1, load.look().cores) / 100;
            used.replaceAll((app, us) -> Math.round(us / percent));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        most(m, used, true, CoreProtocol.KEY_CPU_APPS, CoreProtocol.KEY_CPU_SHARES);
        // without the system: the list has only what Android has started, not the services of Android and of the vendor beside it, so that number would be far too small
        most(m, sizes, false, CoreProtocol.KEY_MEM_APPS, CoreProtocol.KEY_MEM_SIZES);
        times = is;
        appsAt = now;
        return m;
    }

    private Map<Integer, Long> times() {
        Map<Integer, Long> all = new HashMap<>();
        try {
            for (String line : files.read(TIMES).lines().toList()) {
                String[] f = line.split(":? ");
                all.put(Integer.parseInt(f[0]), Long.parseLong(f[1]) + Long.parseLong(f[2]));
            }
        } catch (IOException | RuntimeException e) {
            return Map.of();                                               // this kernel does not say it, or nobody may read it
        }
        return all;
    }

    /** MB of each app, all of its processes together. */
    private void sizes(String processes) {
        Map<Integer, Long> all = new HashMap<>();
        int app = SYSTEM;
        for (String line : processes.lines().toList()) {
            Matcher p = PROCESS.matcher(line);
            if (p.find()) {
                app = p.group(1) == null ? SYSTEM : FIRST_APP + Integer.parseInt(p.group(1));
                if (p.group(2) != null) owners.put(FIRST_ISOLATED + Integer.parseInt(p.group(2)), app);
                continue;
            }
            Matcher s = SIZE.matcher(line);
            if (s.find()) all.merge(app, mb(s.group(1), s.group(2)), Long::sum);
        }
        sizes = all;
    }

    private static long mb(String number, String unit) {
        StringBuilder plain = new StringBuilder();
        for (char c : number.toCharArray()) plain.append(Character.isDigit(c) ? (char) ('0' + Character.digit(c, 10)) : '.');
        double n = Double.parseDouble(plain.toString());
        return Math.round(unit.equals("G") ? n * 1024 : unit.equals("K") ? n / 1024 : n);
    }

    private int app(int uid) {
        int app = owners.getOrDefault(uid, uid);
        return app < FIRST_APP ? SYSTEM : app;
    }

    /** The first {@link #TOP} with their names. Only they are looked up. What has no name, as an app that was just removed, counts to the system, or to nobody without {@code system}. */
    private void most(Map<String, Object> m, Map<Integer, Long> amounts, boolean system, String names, String numbers) {
        Map<String, Integer> top = new LinkedHashMap<>();
        for (Map.Entry<Integer, Long> e : amounts.entrySet().stream().filter(a -> a.getValue() > 0).sorted(Map.Entry.<Integer, Long>comparingByValue().reversed()).toList()) {
            if (top.size() == TOP) break;
            String name = e.getKey() == SYSTEM ? null : unit.name(e.getKey());
            if (name == null && !system) continue;
            top.merge(name == null ? "" : name, e.getValue().intValue(), Integer::sum);
        }
        m.put(names, top.keySet().toArray(new String[0]));
        m.put(numbers, top.values().stream().mapToInt(n -> n).toArray());
    }
}
