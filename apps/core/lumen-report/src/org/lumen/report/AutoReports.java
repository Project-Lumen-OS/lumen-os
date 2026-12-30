// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;
import android.os.DropBoxManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import org.lumen.privacy.NoContact;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.system.FirstSetup;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Automatic reports: looks at the DropBox entries written since the last look (IncidentScan), at the boot reason of
 * this start and at an unexpected stop of the last start (AliveWatch), and queues ONE report for the incidents
 * AutoPolicy lets through. The first look after an install only remembers the time: old history is never sent. An
 * unexpected stop goes in also when the clock went back (a power cut can reset it). A pulled plug is no incident (StartEnd). Worker thread (ReportService).
 */
final class AutoReports {
    private static final String TAG = ReportConfig.TAG;
    /** All of an entry (DropBox caps it): the last kernel log ends with the panic, a freeze with its stacks, a crash with the start of the program. */
    private static final int WHOLE_CHARS = 256 * 1024;
    private static final int SCAN_PER_TAG = 200;

    private static final ReportDraft.Progress SILENT = new ReportDraft.Progress() {
        @Override public void onStep(int step, int total) {}
        @Override public boolean isCanceled() { return false; }
        @Override public void setProcess(Process p) {}
    };

    private AutoReports() {}

    /** True when a report was queued. One after the other: a crash asks for a scan while the report about the start still waits for its logs, and both have one folder. */
    static synchronized boolean scan(Context c) {
        AliveWatch.start(c);
        AliveWatch.awaitCheck();
        long now = System.currentTimeMillis();
        long since = ReportPrefs.scanSince(c);
        int boot = bootCount(c);
        // taken on every scan, also while not allowed: turning the switch on later never sends it
        Incident stop = AliveWatch.takeStop(c);
        boolean allowed = AutoPolicy.allowed(ReportConfig.enabled(), StatisticsConsent.on(c), FirstSetup.done(c),
                NoContact.on(c));
        List<Incident> found = AutoPolicy.dropBoxScan(allowed, since, now) ? find(c, since, now, boot) : new ArrayList<>();
        if (AutoPolicy.withStop(allowed, stop)) found.add(stop);
        // also while not allowed: turning the switch on later never sends what happened before
        ReportPrefs.setScanSince(c, now);
        ReportPrefs.setBootHandled(c, boot);
        List<Incident> pick = AutoPolicy.pick(found, ReportPrefs.autoLog(c), now);
        if (pick.isEmpty()) return false;
        File dir = new File(c.getCacheDir(), "report_auto");
        try {
            deleteDir(dir);
            if (!dir.mkdirs()) throw new java.io.IOException("no dir " + dir);
            ReportKind kind = pick.get(0).kind;
            File zip = new ReportCollector(c, dir, SILENT, kind, pick, "").collect();
            ReportSender.enqueue(c, zip, kind);
            ReportPrefs.setAutoLog(c, AutoPolicy.record(ReportPrefs.autoLog(c), pick, now));
            Log.i(TAG, "automatic " + kind.wire + " report queued for " + pick);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "automatic report: " + t);
            return false;
        } finally {
            deleteDir(dir);
        }
    }

    private static List<Incident> find(Context c, long since, long now, int boot) {
        List<Incident> out = new ArrayList<>();
        DropBoxManager db = c.getSystemService(DropBoxManager.class);
        if (db != null) {
            for (String tag : IncidentScan.tags()) {
                try {
                    long t = since;
                    for (int n = 0; n < SCAN_PER_TAG; n++) {
                        DropBoxManager.Entry e = db.getNextEntry(tag, t);
                        if (e == null) break;
                        try {
                            t = e.getTimeMillis();
                            String text = e.getText(WHOLE_CHARS);
                            Incident i = IncidentScan.of(tag, t, text, since, now);
                            if (i != null) out.add(i);
                        } finally {
                            e.close();
                        }
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "dropbox " + tag + ": " + e);           // SecurityException without READ_LOGS
                }
            }
        }
        if (boot != ReportPrefs.bootHandled(c)) {
            Incident b = IncidentScan.bootReason(ReportConfig.prop("sys.boot.reason"), now - SystemClock.elapsedRealtime());
            if (b != null) out.add(b);
        }
        return out;
    }

    private static int bootCount(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** A report's work folder with everything under it, the kept starts' folders too (ReportDirs). */
    static void deleteDir(File d) {
        for (File f : ReportDirs.deleteTree(d)) Log.w(TAG, "cannot delete " + f);
    }
}
