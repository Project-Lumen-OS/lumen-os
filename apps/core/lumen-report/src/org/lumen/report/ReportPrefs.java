// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Report preferences (file lumen_report): the random install id of the reports (made on the first report, never
 * derived from a hardware id, not the statistics id), the last manual and automatic report codes, the log of sent automatic reports, the time of the last DropBox scan,
 * how many automatic reports did not get to their end and how often the power went away.
 */
final class ReportPrefs {
    private static final String PREFS = "lumen_report";
    private static final String K_INSTALL_ID = "install_id";
    private static final String K_AUTO_LOG = "auto_log";
    private static final String K_SCAN = "scan_since";
    private static final String K_BOOT = "boot_handled";
    private static final String K_TRIES = "auto_tries";

    private ReportPrefs() {}

    private static SharedPreferences prefs(Context c) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        org.lumen.privacy.StatisticsConsent.resetDelivery(c, p, K_AUTO_LOG, K_INSTALL_ID);
        return p;
    }

    /** 24 lowercase hex characters (96 random bits); the server accepts [0-9a-f]{16,64}. */
    static synchronized String installId(Context c) {
        SharedPreferences p = prefs(c);
        String id = p.getString(K_INSTALL_ID, null);
        if (id != null && id.matches("[0-9a-f]{24}")) return id;
        byte[] b = new byte[12];
        new SecureRandom().nextBytes(b);
        id = HexFormat.of().formatHex(b);
        p.edit().putString(K_INSTALL_ID, id).apply();
        return id;
    }

    static String autoLog(Context c) {
        return prefs(c).getString(K_AUTO_LOG, "");
    }

    /** DropBox entries up to this time were looked at; 0 = never (the first scan starts now, no old history). */
    static long scanSince(Context c) {
        return prefs(c).getLong(K_SCAN, 0);
    }

    static void setScanSince(Context c, long t) {
        prefs(c).edit().putLong(K_SCAN, t).apply();
    }

    /** The boot count whose boot reason was looked at already. */
    static int bootHandled(Context c) {
        return prefs(c).getInt(K_BOOT, -1);
    }

    /** Automatic reports that were begun since the last one that got to its end. */
    static int tries(Context c) {
        return prefs(c).getInt(K_TRIES, 0);
    }

    /** On the disk when it returns: the projector can stop while the report is made. */
    static void setTries(Context c, int n) {
        prefs(c).edit().putInt(K_TRIES, n).commit();
    }

    /** Everything up to {@code t} and the start {@code boot} was looked at, and {@code log} is what was reported of it. On the disk when it returns, all or nothing. */
    static void setHandled(Context c, long t, int boot, String log) {
        prefs(c).edit().putLong(K_SCAN, t).putInt(K_BOOT, boot).putString(K_AUTO_LOG, log).putInt(K_TRIES, 0).commit();
    }

    /** The projector lost its power at {@code timeMs}: no fault and no report, but the next report says how often. */
    static void countPowerCut(Context c, boolean asleep, long timeMs) {
        SharedPreferences p = prefs(c);
        String k = asleep ? "power_cuts_asleep" : "power_cuts";
        p.edit().putInt(k, p.getInt(k, 0) + 1).putLong("power_cut_last", timeMs).apply();
    }

    /** {while the picture was on, asleep}. */
    static int[] powerCuts(Context c) {
        return new int[] {prefs(c).getInt("power_cuts", 0), prefs(c).getInt("power_cuts_asleep", 0)};
    }

    static long lastPowerCut(Context c) {
        return prefs(c).getLong("power_cut_last", 0);
    }

    static void setLast(Context c, ReportKind kind, String code, long timeMs) {
        String k = kind.automatic() ? "auto" : "manual";
        prefs(c).edit().putString("last_code_" + k, code).putLong("last_time_" + k, timeMs).apply();
    }

    static String lastCode(Context c, boolean automatic) {
        return prefs(c).getString("last_code_" + (automatic ? "auto" : "manual"), null);
    }

    static long lastTime(Context c, boolean automatic) {
        return prefs(c).getLong("last_time_" + (automatic ? "auto" : "manual"), 0);
    }

    /** Reports waiting for the server (files/report_queue). */
    static ReportQueue queue(Context c) {
        return new ReportQueue(new File(c.getApplicationContext().getFilesDir(), "report_queue"));
    }
}
