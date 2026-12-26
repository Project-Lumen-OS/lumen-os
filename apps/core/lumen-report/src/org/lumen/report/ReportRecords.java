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

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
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
        // pass 1: timestamps only (the newest DROPBOX_PER_TAG of every tag), no data read. Entries come
        // oldest first; a crash loop can leave hundreds of one tag, so walk them all (bounded) and keep
        // only the last ones.
        List<long[]> found = new ArrayList<>();                         // {time, tag index}
        try {
            for (int i = 0; i < tags.length; i++) {
                long t = since;
                ArrayDeque<Long> times = new ArrayDeque<>(DROPBOX_PER_TAG + 1);
                for (int n = 0; n < DROPBOX_SCAN_PER_TAG; n++) {
                    DropBoxManager.Entry e = db.getNextEntry(tags[i], t);
                    if (e == null) break;
                    t = e.getTimeMillis();
                    e.close();
                    times.addLast(t);
                    if (times.size() > DROPBOX_PER_TAG) times.removeFirst();
                    if ((n & 63) == 63 && r.canceled()) throw new CanceledException();
                }
                for (long x : times) found.add(new long[] {x, i});
                r.stopIfCanceled();
            }
        } catch (SecurityException e) {
            r.note("dropbox: not allowed (needs READ_LOGS and PACKAGE_USAGE_STATS)");
            return;
        } catch (RuntimeException e) {
            // best effort like every section: a DropBox failure must not cost the whole report
            r.note("dropbox: failed (" + e.getClass().getSimpleName() + ")");
            return;
        }
        // pass 2: newest first until the size cap
        Collections.sort(found, (a, b) -> Long.compare(b[0], a[0]));
        // milliseconds in the name: two entries of one tag in the same second (several apps dying at once)
        // would otherwise give a duplicate zip entry, and ZipOutputStream fails the whole report on that
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMdd-HHmmss.SSS", Locale.US);
        Set<String> names = new HashSet<>();
        long total = 0;
        int added = 0, skipped = 0;
        for (long[] f : found) {
            r.stopIfCanceled();
            if (total >= ReportConfig.CAP_DROPBOX_TOTAL) { skipped++; continue; }
            String tag = tags[(int) f[1]];
            DropBoxManager.Entry e = null;
            try {
                e = db.getNextEntry(tag, f[0] - 1);
                if (e == null || e.getTimeMillis() != f[0]) continue;
                String text = e.getText((int) ReportConfig.CAP_DROPBOX_ENTRY);
                if (text == null) continue;                              // binary entry (tombstone proto)
                // automatic: only the image's own incidents (no record of an app the user installed), after a restart also the native programs
                // of the image that crashed, after an unexpected stop also the start records since
                boolean behind = stop != null && IncidentScan.bootRecord(tag, f[0], records) || IncidentScan.nativeCrash(tag, text);
                if (!r.manual && !behind && IncidentScan.of(tag, f[0], text, 0, now) == null) continue;
                text = Tombstone.clean(text);
                String base = "dropbox/" + fmt.format(new Date(f[0])) + "_" + tag;
                String name = base + ".txt";
                for (int k = 2; !names.add(name); k++) name = base + "_" + k + ".txt";
                r.text(name, text);
                total += text.length();
                added++;
            } catch (Throwable t) {
                Log.w(ReportConfig.TAG, "dropbox " + tag + ": " + t);
            } finally {
                if (e != null) e.close();
            }
        }
        r.note("dropbox: " + added + " entries of the last " + (r.manual ? "7 days" : "day") + (skipped > 0 ? ", " + skipped + " older ones left out" : ""));
    }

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
        Collections.sort(all, (a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (ApplicationExitInfo x : all) {
            if (n++ >= 300) break;
            sb.append(fmt.format(new Date(x.getTimestamp()))).append("  ").append(x.getPackageUid() % 100_000)
                    .append(' ').append(x.getProcessName()).append(" pid ").append(x.getPid()).append("  ")
                    .append(reason(x.getReason())).append(" status=").append(x.getStatus())
                    .append(" importance=").append(x.getImportance())
                    .append(" pss=").append(x.getPss() / 1024).append("M rss=").append(x.getRss() / 1024).append('M');
            String d = x.getDescription();
            if (d != null && !d.isEmpty()) sb.append("  ").append(d.replace('\n', ' '));
            sb.append('\n');
        }
        r.text("exit_reasons.txt", sb.toString());
        r.note("exit_reasons.txt: " + Math.min(n, 300) + " exits of the last 7 days"
                + (dump ? "" : " (this app only: other apps need DUMP)"));
    }

    private static String reason(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_CRASH: return "CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "INITIALIZATION_FAILURE";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE_USAGE";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "USER_STOPPED";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER: return "OTHER";
            case ApplicationExitInfo.REASON_FREEZER: return "FREEZER";
            case ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE: return "PACKAGE_STATE_CHANGE";
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED: return "PACKAGE_UPDATED";
            default: return "UNKNOWN(" + r + ")";
        }
    }
}
