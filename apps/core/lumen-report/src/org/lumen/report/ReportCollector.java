// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Collects one problem report on a worker thread (never on the main thread) and writes the zip. Model-neutral: the
 * same sections on every projector, a file or property a model does not have is a line in summary.txt.
 * A manual report (the consent screen lists the same):
 *   summary.txt          kind, what happened in the words of the user, model, versions, build, slot, trial or installed, uptime, boot reason, memory, storage,
 *                        displays, thermal status, network TYPE only, section status
 *   props.txt            allow-listed system properties (PropFilter: build, boot, Lumen, display; never serial / MAC)
 *   logcat.txt           main + system + events of the whole buffer, system and image apps only (LogcatFilter)
 *   logcat_crash.txt     crash buffer of this boot (any app)
 *   logcat_kernel.txt    the kernel log of this start (dmesg)
 *   previous_boot/       logcat -L (pstore pmsg), pstore console, /proc/last_kmsg (best effort)
 *   ota_log.txt          updater / update_engine lines of the whole log buffer
 *   dropbox/             crash, ANR, watchdog, tombstone, last kmsg and boot entries of the last 7 days
 *   exit_reasons.txt     ApplicationExitInfo of the last 7 days (all apps with DUMP, else ours)
 *   hdmi.txt             dumpsys hdmi_control (CEC devices, power status, System Audio, ARC, the last CEC messages),
 *                        the CEC messages of logcat.txt with the power polls counted (CecJournal) and the HDMI / ARC /
 *                        System Audio lines of dumpsys audio (HdmiDump)
 *   power.txt            dumpsys power without the wake lock and uid lists (PowerDump)
 *   settings.txt         the settings rows about HDMI, CEC, ARC, eARC and sound, the framework's HDMI-CEC settings and
 *                        the app's own CEC / sound switches (SettingsDump)
 * Every report has what a part of the app says by itself (ReportTexts): heat.txt, what the guard over the heat has found and whether the projector turned itself off for it.
 * A log helper that answers while the app read its own log still gives its files (RootLogs.late).
 * An automatic report (ReportKind CRASH / ANR / BOOT) is smaller: summary.txt with the incidents, props.txt,
 * logcat.txt and logcat_crash.txt (the newest lines that fit its zip) and dropbox/ of the last day, all of them
 * limited to the system and the image's own apps (crash records of apps the user installed stay out too).
 * A report about a restart holds the crashes of native programs of the image (SurfaceFlinger, without their memory), and about a start that ended
 * hard the end of its kept log with what the kernel had in memory (BootLogs.ended) and previous_boot/ (its log lines filtered the automatic way).
 * After an unexpected stop (Alive) unexpected_stop.txt comes on top (last sign of life, app in front, input, boot reasons, in plain English)
 * with the SYSTEM_BOOT and SYSTEM_LAST_KMSG records since, even without a panic.
 * The logs, the kernel log and the dumpsys texts come from the image's root log helper (RootLogs, never a dialog
 * to the user); only when it gives no answer the app runs logcat itself (then logcat.txt may hold this app's lines
 * only, summary.txt says so).
 * Every line passes the Scrubber. Every section is best effort: a failure is a line in summary.txt
 * (Android 14 SELinux keeps pstore and /metadata from a platform app; that is expected, not an error).
 * Permissions used (README): READ_LOGS (logcat of other processes, DropBox), PACKAGE_USAGE_STATS (DropBox), DUMP
 * (exit reasons of other apps), ACCESS_WIFI_STATE (saved Wi-Fi names, only to remove them), BLUETOOTH_CONNECT
 * (paired device names, only to remove them).
 *
 * This class says which sections a report has and in which order. They come from {@link ReportLogs}, {@link ReportRecords},
 * {@link PersonalValues} and {@link ReportSummary}, or are a few lines here; {@link ReportDraft} holds them until the zip is made.
 */
final class ReportCollector {
    private final Context c;
    private final ReportKind kind;
    private final List<Incident> incidents;
    /** What happened, in the words of the user; empty without any. */
    private final String note;
    /** The unexpected stop among the incidents, or null. */
    private final Incident stop;
    private final boolean again;
    private final ReportDraft r;

    /** {@code again}: an automatic report before this one did not get to its end, so this one does not wait long for anything. */
    ReportCollector(Context c, File dir, ReportDraft.Progress progress, ReportKind kind, List<Incident> incidents, String note, boolean again) {
        this.c = c.getApplicationContext();
        this.kind = kind;
        this.note = note;
        this.again = again;
        this.r = new ReportDraft(dir, !kind.automatic(), progress);
        this.incidents = incidents == null ? Collections.emptyList() : incidents;
        Incident s = null;
        for (Incident i : this.incidents) if (Alive.STOP_TAG.equals(i.tag)) s = i;
        this.stop = s;
    }

    /** Collects the sections of this kind and writes {@code dir/lumen-report.zip}; returns it. */
    File collect() throws IOException {
        final long now = System.currentTimeMillis();
        final int minutes = r.manual ? ReportConfig.LOG_MINUTES : ReportConfig.AUTO_LOG_MINUTES;
        final String since = String.format(Locale.US, "%d.000", (now - minutes * 60_000L) / 1000);

        r.step(ReportView.STEP_PERSONAL);
        String bluetooth = PersonalValues.feed(c, r);
        ReportLogs logs = new ReportLogs(r, imageAppIds(), incidents);
        ReportRecords records = new ReportRecords(c, r);

        r.step(ReportView.STEP_PROPS);
        props();

        r.step(ReportView.STEP_HELPER);
        PowerManager power = c.getSystemService(PowerManager.class);
        boolean root = logs.ofThisStart(since, () -> again || power != null && !power.isInteractive());
        helperLogs(logs, new File("/"));
        ReportTexts.into(r);

        if (r.manual) {
            r.step(ReportView.STEP_KERNEL);
            if (!root) {
                logs.logcat("logcat_kernel.txt", ReportConfig.CAP_KERNEL, ReportConfig.SHORT_EXEC_TIMEOUT_MS, false,
                        "-d", "-b", "kernel", "-v", "threadtime", "-v", "uid", "-t", since);
            }

            r.step(ReportView.STEP_PREVIOUS_BOOT);
            logs.previousBoot();

            r.step(ReportView.STEP_SECTIONS);
            logs.logcat("ota_log.txt", ReportConfig.CAP_OTA, ReportConfig.SHORT_EXEC_TIMEOUT_MS, false,
                    "-d", "-b", "main,system", "-v", "threadtime", "-v", "uid",
                    "-s", "lumen_ota:V", "lumen_escape:V", "LumenUpdater:V", "update_engine:V", "update_verifier:V");
            logs.textFile("ota_gate_log.txt", "/metadata/lumen_ota/log.txt", ReportConfig.CAP_OTA);
            miracastDiag();
            hdmi(logs);
            settings(logs);
        } else {
            if (stop != null) {
                r.text("unexpected_stop.txt", stop.detail);
                r.note("unexpected_stop.txt: a start ended without a shutdown");
            }
            if (incidents.stream().anyMatch(Incident::ofAnEarlierStart) && !logs.between) logs.previousBoot();
        }

        r.step(ReportView.STEP_DROPBOX);
        records.dropbox(now, incidents.stream().anyMatch(i -> i.kind == ReportKind.BOOT), stop);

        if (r.manual) {
            r.step(ReportView.STEP_EXITS);
            records.exitReasons(now);
        }

        r.step(ReportView.STEP_ZIP);
        File zip = new File(r.dir, "lumen-report.zip");
        long max = r.manual ? ReportConfig.MAX_ZIP_BYTES : ReportConfig.AUTO_MAX_ZIP_BYTES;
        int shrink = ReportZip.writeWithin(zip, r.parts(ReportZip.Part.text("summary.txt", ReportSummary.text(c, r, kind, note, incidents, bluetooth, now))), max);
        if (shrink < 0) throw new IOException("report does not fit " + max + " bytes");
        Log.i(ReportConfig.TAG, kind.wire + " report zip " + zip.length() + " bytes (shrink " + shrink + ", "
                + r.scrubber.replacedCount() + " replacements)");
        return zip;
    }

    /** App ids of the image's own apps (system apps with an own prefix): their log lines may go in. */
    private Set<Integer> imageAppIds() {
        Set<Integer> ids = new HashSet<>();
        try {
            List<ApplicationInfo> apps = c.getPackageManager().getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY));
            for (ApplicationInfo ai : apps) {
                if (OwnApps.own(ai.packageName)) ids.add(ai.uid % 100_000);
            }
        } catch (Throwable t) {
            r.note("image apps: " + t.getClass().getSimpleName() + " (only system uids in logcat.txt)");
        }
        ids.add(android.os.Process.myUid() % 100_000);
        return ids;
    }

    // ------------------------------------------------------------------ props
    private void props() throws IOException {
        File out = new File(r.dir, "props.txt");
        int kept = 0;
        Process p = null;
        ReportLogs.Timeout kill = null;
        try {
            p = new ProcessBuilder("/system/bin/getprop").redirectErrorStream(true).start();
            r.process(p);
            kill = ReportLogs.Timeout.start(p, ReportConfig.SHORT_EXEC_TIMEOUT_MS);
            try (BufferedReader in = ReportLogs.reader(p); Writer w = ReportLogs.writer(out)) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (!PropFilter.keep(line)) continue;
                    w.write(r.scrubber.scrub(line));
                    w.write('\n');
                    kept++;
                }
            }
            r.add(ReportZip.Part.file("props.txt", out, 256L << 10));
            r.note("props.txt: " + kept + " properties");
        } catch (IOException e) {
            r.stopIfCanceled();
            r.note("props.txt: failed (" + e.getMessage() + ")");
        } finally {
            ReportLogs.finish(r, p, kill);
        }
    }

    /**
     * The screen mirroring receiver's stage report (org.lumen.miracast StateProvider call "diag", permission
     * org.lumen.miracast.permission.CONTROL, held for the quick menu tile): where the last attempt stopped. Best effort.
     */
    private void miracastDiag() {
        try {
            android.os.Bundle b = c.getContentResolver().call("org.lumen.miracast", "diag", null, null);
            if (b == null) {
                r.note("miracast_diag.txt: receiver too old (no diag call)");
                return;
            }
            String text = "verdict: " + b.getString("verdict") + "\n\n" + b.getString("report")
                    + "\nlast finished attempt:\n" + b.getString("last") + "\n";
            r.text("miracast_diag.txt", text);
            r.note("miracast_diag.txt: " + text.length() + " chars");
        } catch (Throwable t) {
            r.note("miracast_diag.txt: not readable (" + t.getClass().getSimpleName() + ")");
        }
    }

    /**
     * hdmi.txt and power.txt (manual): the HDMI-CEC state and history of system_server and the HDMI lines of the audio
     * service (HdmiDump), the power state without the app lists (PowerDump), from the dumps of the image's log helper
     * (RootLogs, read in rootLogs), and the CEC journal fed while logcat.txt was written (log.tag.HDMI lines).
     */
    private void hdmi(ReportLogs logs) {
        String cec = logs.dumps.get("hdmi_control"), audio = logs.dumps.get("audio"), power = logs.dumps.get("power");
        String journal = logs.cec.text(ReportConfig.prop(CecJournal.TAG_PROP));
        r.text("hdmi.txt", HdmiDump.text(cec, journal, audio));
        r.text("power.txt", PowerDump.text(power));
        r.note("hdmi.txt: hdmi_control " + (cec == null ? "not readable" : cec.length() + " chars")
                + ", system log CEC messages " + logs.cec.messages()
                + ", audio " + (audio == null ? "not readable" : audio.length() + " chars")
                + "; power.txt: " + (power == null ? "not readable" : power.length() + " chars"));
    }

    /**
     * settings.txt (SettingsDump): the Settings rows about HDMI, CEC, ARC, eARC and sound, the framework's HDMI-CEC
     * settings and the app's own switches about them. After hdmi(), which fills the hdmi_control dump.
     */
    private void settings(ReportLogs logs) {
        StringBuilder sb = new StringBuilder();
        String[][] tables = {{"Settings.Global", "global"}, {"Settings.Secure", "secure"}, {"Settings.System", "system"}};
        for (String[] t : tables) {
            List<String[]> rows = null;
            String why = null;
            try {
                rows = settingsRows(android.net.Uri.parse("content://settings/" + t[1]));
            } catch (RuntimeException e) {
                why = e.getClass().getSimpleName();
            }
            sb.append(SettingsDump.table(t[0], rows, why)).append('\n');
        }
        sb.append(SettingsDump.cecPart(logs.dumps.get("hdmi_control"))).append('\n');
        sb.append("== The projector app's own settings about CEC, sound, HDMI and power\n");
        File[] files = new File(c.getApplicationInfo().dataDir, "shared_prefs").listFiles();
        int n = 0;
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                if (!SettingsDump.keepPrefsFile(f.getName())) continue;
                sb.append(SettingsDump.prefs(f.getName(), ReportLogs.readText(f, SettingsDump.PREFS_CAP)));
                n++;
            }
        }
        if (n == 0) sb.append("(none)\n");
        r.text("settings.txt", sb.toString());
        r.note("settings.txt: " + sb.length() + " chars, " + n + " app settings files");
    }

    /** The name / value rows of one settings table; throws when the provider refuses it. */
    private List<String[]> settingsRows(android.net.Uri uri) {
        List<String[]> rows = new ArrayList<>();
        try (android.database.Cursor cur = c.getContentResolver().query(uri, new String[] {"name", "value"}, null, null, null)) {
            if (cur == null) throw new IllegalStateException("no cursor");
            while (cur.moveToNext()) rows.add(new String[] {cur.getString(0), cur.getString(1)});
        }
        return rows;
    }

    /**
     * The own logs of the image's root helpers that keep one (report name, path; a tmpfs file readable by the app's
     * group), in every kind of report where the image has them: the EDID bridge of Core's hdmi_audio (lumen_edid.sh of
     * the vendor layer: every refusal and failure with its reason), and what the HDMI receiver saw each time that a source sent
     * nothing (lumen_hdmirx.sh of lumen-signal: 5 V, clock and EDID of each port, eARC).
     */
    static final String[][] HELPER_LOGS = {{"helpers/lumen_edid.txt", "/dev/lumen_edid/log.txt"}, {"helpers/lumen_hdmirx.txt", "/dev/lumen_hdmirx/ports.txt"}};

    /** {@code root}: where the files of the image lie. */
    static void helperLogs(ReportLogs logs, File root) {
        for (String[] h : HELPER_LOGS) {
            File f = new File(root, h[1]);
            if (f.exists()) logs.textFile(h[0], f.getPath(), ReportConfig.CAP_HELPER_LOG);
        }
    }
}
