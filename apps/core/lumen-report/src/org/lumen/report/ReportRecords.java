// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.DropBoxManager;
import android.os.SystemClock;
import android.util.Log;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** What Android itself wrote down about crashes: the DropBox and the reasons why processes ended. */
final class ReportRecords {
    /** DropBox tags worth a report; binary entries (tombstone protos) are skipped by the IS_TEXT check. */
    private static final String[] DROPBOX_TAGS = {
            "system_server_crash", "system_server_native_crash", "system_server_anr", "system_server_watchdog",
            "system_server_wtf", "system_server_lowmem", "system_app_crash", "system_app_native_crash",
            "system_app_anr", "data_app_crash", "data_app_native_crash", "data_app_anr", "SYSTEM_TOMBSTONE",
            "SYSTEM_LAST_KMSG", "SYSTEM_BOOT", "SYSTEM_RESTART", "SYSTEM_RECOVERY_LOG", "SYSTEM_RECOVERY_KMSG",
            "SYSTEM_FSCK", "SYSTEM_AUDIT",
    };
    private static final int DROPBOX_PER_TAG = 5;
    /** Upper bound of entries walked per tag (DropBox itself keeps about 1000 files in all). */
    private static final int DROPBOX_SCAN_PER_TAG = 1000;
    private static final int EXITS_MAX = 300;

    private final Context c;
    private final ReportDraft r;

    ReportRecords(Context c, ReportDraft r) { this.c = c; this.r = r; }

    /** The incidents that Android kept, the newest first; {@code restart}: Android or the projector started again; {@code stop}: a start ended without a shutdown. */
    void dropbox(long now, boolean restart, Incident stop) throws CanceledException {
        DropBoxManager db = c.getSystemService(DropBoxManager.class);
        if (db == null) {
            r.note("dropbox: no service");
            return;
        }
        long since = now - (r.manual ? ReportConfig.HISTORY_MS : ReportConfig.AUTO_HISTORY_MS);
        final String[] tags = r.manual ? DROPBOX_TAGS : IncidentScan.autoTags(restart, stop != null);
        // the records of a start are written by the one behind it, which may have ended before anybody looked
        final long records = stop == null ? 0 : Math.min(stop.time, now - SystemClock.elapsedRealtime());
        List<Found> found = new ArrayList<>();
        try {
            for (String tag : tags) found.addAll(newest(db, tag, since));
        } catch (SecurityException e) {
            r.note("dropbox: not allowed (needs READ_LOGS and PACKAGE_USAGE_STATS)");
            return;
        } catch (RuntimeException e) {
            // best effort like every section: a DropBox failure must not cost the whole report
            r.note("dropbox: failed (" + e.getClass().getSimpleName() + ")");
            return;
        }
        // newest first until the size cap
        found.sort(Comparator.comparingLong(Found::time).reversed());
        // milliseconds in the name: two entries of one tag in the same second (several apps dying at once)
        // would otherwise give a duplicate zip entry, and ZipOutputStream fails the whole report on that
        DateTimeFormatter fmt = local("yyyyMMdd-HHmmss.SSS");
        Set<String> names = new HashSet<>();
        long total = 0;
        int added = 0, skipped = 0;
        for (Found f : found) {
            r.stopIfCanceled();
            if (total >= ReportConfig.CAP_DROPBOX_TOTAL) { skipped++; continue; }
            try (DropBoxManager.Entry e = db.getNextEntry(f.tag, f.time - 1)) {
                if (e == null || e.getTimeMillis() != f.time) continue;
                String text = e.getText((int) ReportConfig.CAP_DROPBOX_ENTRY);
                if (text == null) continue;                              // binary entry (tombstone proto)
                // automatic: only the image's own incidents (no record of an app the user installed), after a restart also the native programs
                // of the image that crashed, after an unexpected stop also the start records since
                boolean behind = stop != null && IncidentScan.bootRecord(f.tag, f.time, records) || IncidentScan.nativeCrash(f.tag, text);
                if (!r.manual && !behind && IncidentScan.of(f.tag, f.time, text, 0, now) == null) continue;
                text = Tombstone.clean(text);
                String base = "dropbox/" + fmt.format(Instant.ofEpochMilli(f.time)) + "_" + f.tag;
                String name = base + ".txt";
                for (int k = 2; !names.add(name); k++) name = base + "_" + k + ".txt";
                r.text(name, text);
                total += text.length();
                added++;
            } catch (Throwable t) {
                Log.w(ReportConfig.TAG, "dropbox " + f.tag + ": " + t);
            }
        }
        r.note("dropbox: " + added + " entries of the last " + (r.manual ? "7 days" : "day") + (skipped > 0 ? ", " + skipped + " older ones left out" : ""));
    }

    /** An entry of the DropBox. */
    private record Found(long time, String tag) { }

    /**
     * The newest entries of a tag by their times, no data read. They come oldest first; a crash loop can leave hundreds, so all are
     * walked (bounded) and only the last ones kept.
     */
    private List<Found> newest(DropBoxManager db, String tag, long since) throws CanceledException {
        ArrayDeque<Found> out = new ArrayDeque<>();
        long t = since;
        for (int n = 0; n < DROPBOX_SCAN_PER_TAG; n++) {
            try (DropBoxManager.Entry e = db.getNextEntry(tag, t)) {
                if (e == null) break;
                t = e.getTimeMillis();
            }
            out.addLast(new Found(t, tag));
            if (out.size() > DROPBOX_PER_TAG) out.removeFirst();
            if ((n & 63) == 63) r.stopIfCanceled();
        }
        r.stopIfCanceled();
        return List.copyOf(out);
    }

    private static DateTimeFormatter local(String pattern) { return DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(ZoneId.systemDefault()); }

    /** Why the apps of the last days ended. */
    void exitReasons(long now) throws CanceledException {
        ActivityManager am = c.getSystemService(ActivityManager.class);
        if (am == null) return;
        long since = now - ReportConfig.HISTORY_MS;
        List<ApplicationExitInfo> all = new ArrayList<>();
        boolean dump = true;
        try {
            // our own package first (always allowed), then every other one while DUMP is granted
            List<String> pkgs = new ArrayList<>();
            pkgs.add(c.getPackageName());
            for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(0))) {
                if (!c.getPackageName().equals(ai.packageName)) pkgs.add(ai.packageName);
            }
            for (String pkg : pkgs) {
                r.stopIfCanceled();
                try {
                    for (ApplicationExitInfo x : am.getHistoricalProcessExitReasons(pkg, 0, 10)) {
                        if (x.getTimestamp() >= since) all.add(x);
                    }
                } catch (SecurityException e) {
                    dump = false;                               // no DUMP: other packages are refused alike
                    break;
                } catch (IllegalArgumentException e) {
                    // package removed meanwhile
                }
            }
        } catch (CanceledException e) {
            throw e;
        } catch (Throwable t) {
            r.note("exit_reasons.txt: failed (" + t.getClass().getSimpleName() + ")");
            return;
        }
        all.sort(Comparator.comparingLong(ApplicationExitInfo::getTimestamp).reversed());
        if (all.size() > EXITS_MAX) all.subList(EXITS_MAX, all.size()).clear();
        DateTimeFormatter fmt = local("yyyy-MM-dd HH:mm:ss");
        StringBuilder sb = new StringBuilder();
        for (ApplicationExitInfo x : all) {
            sb.append(fmt.format(Instant.ofEpochMilli(x.getTimestamp()))).append("  ").append(x.getPackageUid() % 100_000)
                    .append(' ').append(x.getProcessName()).append(" pid ").append(x.getPid()).append("  ")
                    .append(reason(x.getReason())).append(" status=").append(x.getStatus())
                    .append(" importance=").append(x.getImportance())
                    .append(" pss=").append(x.getPss() / 1024).append("M rss=").append(x.getRss() / 1024).append('M');
            String d = x.getDescription();
            if (d != null && !d.isEmpty()) sb.append("  ").append(d.replace('\n', ' '));
            sb.append('\n');
        }
        r.text("exit_reasons.txt", sb.toString());
        r.note("exit_reasons.txt: " + all.size() + " exits of the last 7 days"
                + (dump ? "" : " (this app only: other apps need DUMP)"));
    }

    private static String reason(int r) {
        return switch (r) {
            case ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF";
            case ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED";
            case ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY";
            case ApplicationExitInfo.REASON_CRASH -> "CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR -> "ANR";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE";
            case ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER -> "OTHER";
            case ApplicationExitInfo.REASON_FREEZER -> "FREEZER";
            case ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE";
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "PACKAGE_UPDATED";
            default -> "UNKNOWN(" + r + ")";
        };
    }
}
