// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which DropBox entries are incidents of the image itself (automatic reports): crashes and freezes of system_server
 * and of the image's own apps, watchdog and framework restarts, a kernel panic of the last start. Crashes of apps the
 * user installed (data_app_*) are never incidents. Plain Java.
 */
final class IncidentScan {
    static final String[] CRASH_TAGS = {"system_server_crash", "system_server_native_crash", "system_app_crash",
            "system_app_native_crash"};
    static final String[] ANR_TAGS = {"system_server_anr", "system_app_anr"};
    static final String[] BOOT_TAGS = {"system_server_watchdog", "SYSTEM_RESTART", "SYSTEM_LAST_KMSG"};
    /** The pseudo tag of a start after a kernel panic or a hardware watchdog (sys.boot.reason). */
    static final String BOOT_REASON = "bootreason";
    /** Entries older than this are history, not news (a scan after a long time off). */
    static final long MAX_AGE_MS = 2L * 24 * 3600 * 1000;

    private static final Pattern PROCESS = Pattern.compile("(?m)^Process: ([\\w.:-]{1,128})");
    /** A program that somebody runs with app_process, from a computer for example (scrcpy). Android books its crash on system_server. */
    private static final Pattern RUN_BY_HAND = Pattern.compile("(?m)^\\s+at (com\\.genymobile\\.|com\\.android\\.internal\\.os\\.RuntimeInit\\.main\\()");
    /** The code of an app of the image in a stack: its package, two words behind org.lumen, com.android and the like. */
    private static final Pattern OWN_FRAME = Pattern.compile(
            "(?m)^\\s+at ((?:org\\.lumen|org\\.lineageos|com\\.android(?!\\.(?:internal|server|okhttp|org)\\.))\\.\\w+)\\.");
    private static final Pattern PID = Pattern.compile("(?m)^PID: (\\d+)");
    private static final Pattern FIRST_CALL = Pattern.compile("\\n\"main\" [^\\n]*\\n(?:  [^a\\n][^\\n]*\\n)*  at ([\\w.$]+)");
    private static final Pattern PANIC = Pattern.compile(
            "Kernel panic - not syncing|Internal error: Oops|Last boot reason: (kernel_panic|watchdog)");
    private static final Pattern BAD_BOOT = Pattern.compile("(panic|watchdog|wdt)");

    private IncidentScan() {}

    static String[] tags() {
        String[] all = new String[CRASH_TAGS.length + ANR_TAGS.length + BOOT_TAGS.length];
        System.arraycopy(CRASH_TAGS, 0, all, 0, CRASH_TAGS.length);
        System.arraycopy(ANR_TAGS, 0, all, CRASH_TAGS.length, ANR_TAGS.length);
        System.arraycopy(BOOT_TAGS, 0, all, CRASH_TAGS.length + ANR_TAGS.length, BOOT_TAGS.length);
        return all;
    }

    /** The tags that an automatic report reads: the watched ones, for a restart the crashes of native programs too, and SYSTEM_BOOT after an unexpected stop. */
    static String[] autoTags(boolean restart, boolean stop) {
        List<String> all = new ArrayList<>(Arrays.asList(tags()));
        if (restart) all.add("SYSTEM_TOMBSTONE");
        if (stop) all.add("SYSTEM_BOOT");
        return all.toArray(new String[0]);
    }

    /**
     * After an unexpected stop the start records go in even without a panic: SYSTEM_BOOT and SYSTEM_LAST_KMSG written {@code since} the start that
     * stopped was last seen alive (the kernel log of that start, when the kernel kept it).
     */
    static boolean bootRecord(String tag, long time, long since) {
        return ("SYSTEM_BOOT".equals(tag) || "SYSTEM_LAST_KMSG".equals(tag)) && time >= since;
    }

    /** Behind a restart of Android: a native program of the image that crashed, as SurfaceFlinger, which takes everything with it. */
    static boolean nativeCrash(String tag, String text) {
        return "SYSTEM_TOMBSTONE".equals(tag) && Tombstone.ofSystem(text);
    }

    static ReportKind kindOf(String tag) {
        for (String t : CRASH_TAGS) if (t.equals(tag)) return ReportKind.CRASH;
        for (String t : ANR_TAGS) if (t.equals(tag)) return ReportKind.ANR;
        for (String t : BOOT_TAGS) if (t.equals(tag)) return ReportKind.BOOT;
        return null;
    }

    /**
     * The incident of one DropBox entry with its {@code text}, or null
     * when automatic reports leave it out: not a watched tag, an app that is not the image's, a program that somebody runs by hand, a freeze
     * that is none of the app that it names, a last kernel log of a normal restart, an entry older than MAX_AGE_MS or not newer than {@code since}.
     */
    static Incident of(String tag, long time, String text, long since, long now) {
        ReportKind k = kindOf(tag);
        if (k == null || time <= since || now - time > MAX_AGE_MS) return null;
        if (tag.equals("system_server_crash") && text != null) {
            if (RUN_BY_HAND.matcher(text).find()) return null;
            // an app that Android had forgotten already: its name is gone, so its code says whether it is one of the image
            if ("unknown".equals(process(text))) {
                Matcher own = OWN_FRAME.matcher(text);
                return own.find() ? new Incident(tag, time, k, own.group(1)) : null;
            }
        }
        if (tag.startsWith("system_server") || tag.equals("SYSTEM_RESTART")) return new Incident(tag, time, k, "system_server");
        if (k == ReportKind.ANR && waitsForAnotherApp(text)) return null;
        if (tag.equals("SYSTEM_LAST_KMSG")) {
            return text != null && PANIC.matcher(text).find() ? new Incident(tag, time, k, "kernel") : null;
        }
        String p = process(text);
        return p != null && OwnApps.own(p) ? new Incident(tag, time, k, p) : null;
    }

    /**
     * No window has the focus, and the main thread of the app that Android names has nothing to do. The app that was started last has no window yet
     * or has crashed before its first one, and the key press is booked on the one that was in front (Home).
     */
    static boolean waitsForAnotherApp(String text) {
        if (text == null || !text.contains("does not have a focused window")) return false;
        Matcher pid = PID.matcher(text);
        if (!pid.find()) return false;
        int at = text.indexOf("\n----- pid " + pid.group(1) + " at ");
        if (at < 0) return false;
        int end = text.indexOf("\n----- end " + pid.group(1), at);
        Matcher first = FIRST_CALL.matcher(end < 0 ? text.substring(at) : text.substring(at, end));
        return first.find() && first.group(1).equals("android.os.MessageQueue.nativePollOnce");
    }

    /** The process named in a crash or ANR header ("Process: org.lumen.home"), without a ":suffix". */
    static String process(String text) {
        if (text == null) return null;
        Matcher m = PROCESS.matcher(text);
        if (!m.find()) return null;
        String p = m.group(1);
        int colon = p.indexOf(':');
        return colon > 0 ? p.substring(0, colon) : p;
    }

    /** A boot reason that names a panic of the kernel or a watchdog. */
    static boolean badReason(String reason) {
        return reason != null && BAD_BOOT.matcher(reason.toLowerCase(Locale.ROOT)).find();
    }

    /** A start after a kernel panic or a watchdog reset (sys.boot.reason), once per start; else null. */
    static Incident bootReason(String reason, long bootTime) {
        if (!badReason(reason)) return null;
        return new Incident(BOOT_REASON, bootTime, ReportKind.BOOT, "kernel");
    }
}
