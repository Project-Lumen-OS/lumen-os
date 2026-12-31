// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The sign of life of a running projector (files/report_alive, one line) and the rules around it. While the picture
 * is on the record says UP with a fresh time (AliveWatch, AliveState); every normal way out (screen off, standby,
 * shutdown, reboot) turns it CLEAN first. A start that finds an UP record of another start and no orderly reboot
 * reason follows an unexpected stop: a freeze and a pulled plug, a hard reset, a kernel panic. That start adds the
 * record to files/report_stop for the next scan (AutoReports), and {@link StartEnd} tells a plug that somebody pulled from a fault. Plain Java.
 *
 * Line: {@code v=1 state=up|clean why=<event> time=<wall ms> up=<ms since start> boot=<boot id> app=<component>
 * input=hdmi|app screensaver=0|1}.
 */
final class Alive {
    static final String UP = "up", CLEAN = "clean";
    /** The pseudo DropBox tag and the process of the incident (Incident key "boot:unexpected_stop"). */
    static final String STOP_TAG = "unexpected_stop";
    /** Lamp-only standby: this activity covers the picture while Android stays awake. */
    static final String STANDBY_ACTIVITY = "org.lumen.projector/org.lumen.projector.power.StandbyActivity";
    /** The HDMI viewer of every model. */
    static final String HDMI_VIEWER = "org.lumen.tvinput/org.lumen.tvinput.PassthroughActivity";
    /** Sub reasons bootstat gives a hardware event under "reboot," or "shutdown," (aliases of bootloader reasons). */
    private static final String[] HARDWARE = {"longkey", "undervoltage", "powerloss", "thermal"};
    /** bootstat knownReasons: a bootloader reason with one of these words is never echoed as "reboot,<reason>". */
    private static final String[] KNOWN = {"watchdog", "kernel_panic", "recovery", "bootloader", "cold", "hard", "warm",
            "shutdown", "reboot"};
    /** Keys of the boot reason lines of a pending stop, in the order of the report. */
    static final String[] REASON_PROPS = {"sys.boot.reason.last", "sys.boot.reason", "ro.boot.bootreason",
            "persist.sys.boot.reason"};
    /** So many stops wait for a report at most, the newest: the image keeps the logs of no more starts (KEEP_BOOTS in lumen_logkeep.sh). */
    static final int MAX_STOPS = 5;

    final String state, why, boot, app;
    final long time, up;
    final boolean hdmi, screensaver;

    Alive(String state, String why, long time, long up, String boot, String app, boolean screensaver) {
        this.state = state;
        this.why = why;
        this.time = time;
        this.up = up;
        this.boot = boot == null ? "" : boot;
        this.app = app == null ? "" : app;
        this.hdmi = HDMI_VIEWER.equals(this.app);
        this.screensaver = screensaver;
    }

    String line() {
        return "v=1 state=" + state + " why=" + token(why) + " time=" + time + " up=" + up + " boot=" + token(boot)
                + " app=" + token(app) + " input=" + (hdmi ? "hdmi" : "app") + " screensaver=" + (screensaver ? 1 : 0);
    }

    /** The record of the first line of {@code text}, or null when it is missing or damaged. */
    static Alive parse(String text) {
        if (text == null) return null;
        int nl = text.indexOf('\n');
        Map<String, String> kv = new LinkedHashMap<>();
        for (String w : (nl < 0 ? text : text.substring(0, nl)).trim().split(" ")) {
            int eq = w.indexOf('=');
            if (eq > 0) kv.put(w.substring(0, eq), w.substring(eq + 1));
        }
        String state = kv.get("state"), why = kv.get("why");
        if (!"1".equals(kv.get("v")) || !(UP.equals(state) || CLEAN.equals(state)) || why == null || why.isEmpty()) {
            return null;
        }
        try {
            long time = Long.parseLong(kv.get("time")), up = Long.parseLong(kv.get("up"));
            if (up < 0) return null;
            return new Alive(state, why, time, up, untoken(kv.get("boot")), untoken(kv.get("app")),
                    "1".equals(kv.get("screensaver")));
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }

    /**
     * Both records belong to one start: the same boot id, or (no boot id on one side) a time since the start that
     * did not go back.
     */
    static boolean sameBoot(Alive m, String boot, long up) {
        if (!m.boot.isEmpty() && boot != null && !boot.isEmpty()) return m.boot.equals(boot);
        return m.up <= up;
    }

    /** The last start ended without any normal way out: its record still says UP and no orderly reason explains it. */
    static boolean stopped(Alive prev, String boot, long up, String last, String reason, String bootloader) {
        return prev != null && UP.equals(prev.state) && !sameBoot(prev, boot, up) && !orderly(last, reason, bootloader);
    }

    /**
     * The start follows a reboot or power off that init carried out on request (bootstat: sys.boot.reason.last,
     * else sys.boot.reason): "reboot,<why>", "shutdown,<why>", shutdown, bootloader, recovery, fastboot. Not orderly:
     * a kernel reason (watchdog, kernel_panic), the bare "reboot" of a power cut, the hardware sub reasons of
     * HARDWARE, and "reboot,<x>" that bootstat only made of an unknown bootloader reason x.
     */
    static boolean orderly(String last, String reason, String bootloader) {
        String r = norm(last).isEmpty() ? norm(reason) : norm(last);
        if (r.isEmpty() || echo(r, bootloader)) return false;
        if (r.equals("shutdown") || r.equals("bootloader") || r.equals("recovery") || r.equals("fastboot")) return true;
        int comma = r.indexOf(',');
        if (comma < 0) return false;
        String head = r.substring(0, comma), sub = r.substring(comma + 1);
        if (!head.equals("reboot") && !head.equals("shutdown")) return false;
        for (String h : HARDWARE) if (sub.startsWith(h)) return false;
        return true;
    }

    /** bootstat's last resort: an unknown bootloader reason x becomes "reboot,x" (it says nothing about init). */
    private static boolean echo(String r, String bootloader) {
        String b = norm(bootloader);
        if (b.isEmpty()) return false;
        for (String w : b.split("[,_-]")) for (String k : KNOWN) if (k.equals(w)) return false;
        if (b.startsWith("reboot")) {
            b = b.substring("reboot".length());
            while (b.startsWith(",") || b.startsWith("_")) b = b.substring(1);
        }
        return !b.isEmpty() && r.equals("reboot," + b);
    }

    /**
     * The clock stood at the time of the image. A projector that had no power has forgotten its clock, and Android sets it to the {@code image} then
     * (SystemClockTime.initializeIfRequired). So a {@code time} that was read {@code up} ms after the start lies at most that long behind it. It says
     * that the power was gone, and it says nothing about the day.
     */
    static boolean clockOfImage(long time, long up, long image) {
        return image > 0 && time >= image && time - image <= up;
    }

    /**
     * The first look of a start: an unexpected stop of the start before goes to {@code pending} (the record, the time with that of the {@code image},
     * and the boot reasons), behind those that no report tells of yet, then {@code marker} gets a record of this start, so a second look in it (the app process
     * started again) finds nothing. True when a stop was noticed. {@code reasons}: the values of REASON_PROPS.
     */
    static boolean bootCheck(File marker, File pending, String boot, long up, long now, long image, String... reasons) {
        Alive prev = parse(AliveFile.read(marker));
        if (prev != null && sameBoot(prev, boot, up)) return false;
        boolean stop = stopped(prev, boot, up, at(reasons, 0), at(reasons, 1), at(reasons, 2));
        if (stop) {
            StringBuilder sb = new StringBuilder(prev.line()).append("\nfound=").append(now).append("\nfound_up=").append(up)
                    .append("\nimage=").append(image);
            for (int i = 0; i < REASON_PROPS.length; i++) sb.append('\n').append(REASON_PROPS[i]).append('=').append(token(at(reasons, i)));
            List<String> all = stops(AliveFile.read(pending));
            all.add(sb.append('\n').toString());
            AliveFile.write(pending, String.join("", all.subList(Math.max(0, all.size() - MAX_STOPS), all.size())));
        }
        AliveFile.write(marker, new Alive(CLEAN, "start", now, up, boot, "", false).line());
        return stop;
    }

    /** The stops in the text of {@code pending} (bootCheck), oldest first, without a damaged one. */
    static List<String> stops(String pending) {
        List<String> out = new ArrayList<>();
        if (pending != null) for (String s : pending.split("(?m)^(?=v=)")) if (parse(s) != null) out.add(s);
        return out;
    }

    /**
     * Whether a pending stop (bootCheck) is a fault. A panic that the boot reason names is one, whatever became of the memory. Where the image has no
     * word about the end, a clock that has fallen back to the time of the image is the second witness of a lost supply: the clock goes on over every warm start.
     */
    static boolean fault(String pending, StartEnd end) {
        Map<String, String> kv = behind(pending);
        for (String p : REASON_PROPS) if (IncidentScan.badReason(kv.getOrDefault(p, ""))) return true;
        if (end != StartEnd.UNKNOWN) return end.fault();
        return !clockOfImage(number(kv, "found"), number(kv, "found_up"), number(kv, "image"));
    }

    /** The incident of a pending stop, with its plain English text, or null. */
    static Incident incident(String pending, StartEnd end, TimeZone tz) {
        Alive prev = parse(pending);
        if (prev == null) return null;
        return new Incident(STOP_TAG, prev.time, ReportKind.BOOT, STOP_TAG, text(prev, end, behind(pending), tz), prev.boot);
    }

    /** What bootCheck wrote behind the record: the times and the boot reasons. */
    private static Map<String, String> behind(String pending) {
        Map<String, String> kv = new LinkedHashMap<>();
        for (String l : pending.split("\n")) {
            int eq = l.indexOf('=');
            if (eq > 0 && !l.startsWith("v=")) kv.put(l.substring(0, eq), untoken(l.substring(eq + 1)));
        }
        return kv;
    }

    /** 0 for one that is missing (an older app wrote the record) or damaged. */
    private static long number(Map<String, String> kv, String key) {
        try {
            return Long.parseLong(kv.getOrDefault(key, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** unexpected_stop.txt of the report: plain English, no semicolons or dashes. */
    static String text(Alive prev, StartEnd end, Map<String, String> kv, TimeZone tz) {
        StringBuilder sb = new StringBuilder();
        sb.append("The projector stopped without shutting down. Its sign of life was still on, and no orderly restart or power off followed.\n");
        switch (end) {
            case KEPT -> sb.append("The log of the kernel is still in memory, so the power was never gone: a freeze, a kernel panic or a hard reset.\n\n");
            case SILENT -> sb.append("Android stopped writing its log at least a minute before the kernel did: a freeze, and then most likely the plug.\n\n");
            default -> sb.append("That start ended in a freeze, a pulled plug, a hard reset or a kernel panic: nothing on this projector tells which.\n\n");
        }
        long found = number(kv, "found"), image = number(kv, "image");
        boolean lost = clockOfImage(prev.time, prev.up, image), lostAgain = clockOfImage(found, number(kv, "found_up"), image);
        sb.append("Last sign of life: ").append(when(prev.time, lost, tz)).append(", ").append(duration(prev.up))
                .append(" after that start\n");
        sb.append("Written because of: ").append(prev.why).append('\n');
        sb.append("App in front: ").append(prev.app.isEmpty() ? "unknown" : prev.app).append('\n');
        sb.append("Input: ").append(prev.hdmi ? "HDMI" : "an app").append('\n');
        sb.append("Screensaver: ").append(prev.screensaver ? "on" : "off").append('\n');
        if (found > 0) sb.append("Noticed at the next start: ").append(when(found, lostAgain, tz)).append('\n');
        sb.append("Boot reasons of that next start:");
        for (String p : REASON_PROPS) {
            String v = kv.get(p);
            sb.append(' ').append(p).append('=').append(v == null || v.isEmpty() ? "none" : v);
        }
        sb.append("\n\nAfter a power cut the clock may be wrong until the network sets it: then the times above are off,\n")
                .append("the time after the start is not.\n");
        if (lost || lostAgain) {
            sb.append("Without power the projector forgets its clock and goes on from the time at which its image was made, ").append(when(image, false, tz))
                    .append(".\nNo date is known for a time that comes from there.\n");
        }
        return sb.toString();
    }

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).withZone(ZoneOffset.UTC),
            LOCAL = DateTimeFormatter.ofPattern("HH:mm:ss 'local time, UTC'xxx", Locale.US);

    /** {@code lost}: the clock came from the image. Its time would look like a date. */
    private static String when(long t, boolean lost, TimeZone tz) {
        if (lost) return "date not known";
        Instant at = Instant.ofEpochMilli(t);
        return UTC.format(at) + " (" + LOCAL.withZone(tz.toZoneId()).format(at) + ")";
    }

    private static String duration(long ms) {
        long m = ms / 60_000;
        return (m / 60) + " h " + (m % 60) + " min";
    }

    private static String at(String[] a, int i) {
        return a != null && i < a.length && a[i] != null ? a[i] : "";
    }

    /** bootstat's transformReason: lower case, blanks become '_'. */
    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s", "_");
    }

    private static String token(String s) {
        return s == null || s.isEmpty() ? "-" : s.replaceAll("\\s", "_");
    }

    private static String untoken(String s) {
        return s == null || s.equals("-") ? "" : s;
    }
}
