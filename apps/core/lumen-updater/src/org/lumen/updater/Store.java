// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;

import org.lumen.privacy.StatisticsConsent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Persistent updater state (device-protected SharedPreferences, survives reboots and OTAs) plus an
 * in-process change bus for the UI. All writes use apply(); readers always see the latest value
 * in this process.
 */
public final class Store implements Newest.Offers {
    /** The update modes (AutoMode: Notify only by default, Off only as a choice saved by an earlier build). */
    public static final int AUTO_OFF = AutoMode.OFF, AUTO_NOTIFY = AutoMode.NOTIFY, AUTO_DOWNLOAD = AutoMode.DOWNLOAD,
            AUTO_INSTALL = AutoMode.INSTALL;

    private static Store sInstance;
    private static final CopyOnWriteArrayList<Runnable> sListeners = new CopyOnWriteArrayList<>();
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    private final SharedPreferences p;
    private final Context app;

    private Store(Context c) {
        app = c.getApplicationContext();
        p = app.createDeviceProtectedStorageContext().getSharedPreferences("ota", Context.MODE_PRIVATE);
        StatisticsConsent.on(app);   // import an old opt-out before the updater sends
        Ota.setBeta(beta());
    }

    public static synchronized Store get(Context c) {
        if (Http.sNet == null) Http.sNet = c.getApplicationContext();
        if (sInstance == null) sInstance = new Store(c);
        return sInstance;
    }

    public static void listen(Runnable r) { sListeners.add(r); }
    public static void unlisten(Runnable r) { sListeners.remove(r); }

    public void changed() {
        sMain.post(() -> { for (Runnable r : sListeners) r.run(); });
    }

    // ---- state
    public UpdateState state() {
        try {
            return UpdateState.valueOf(p.getString("state", "IDLE"));
        } catch (IllegalArgumentException e) {
            return UpdateState.IDLE;
        }
    }

    public void setState(UpdateState s) {
        boolean moved = s != state();
        SharedPreferences.Editor e = p.edit().putString("state", s.name());
        if (s != UpdateState.INSTALLING) e.remove("finish_due");   // the last step belongs to its install only
        // READY / INSTALLING remember their boot (Outcome.staleBootState)
        if (s == UpdateState.READY || s == UpdateState.INSTALLING) e.putString("state_boot", bootId()); else e.remove("state_boot");
        e.apply();
        changed();
        if (moved) Ota.announce(app, s);   // Lumen Home's update chip reads the state again
    }

    /** The boot that saved READY / INSTALLING ("" = none saved). */
    public String stateBoot() { return p.getString("state_boot", ""); }

    /** /proc/sys/kernel/random/boot_id, "" when unreadable. */
    public static String bootId() {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/sys/kernel/random/boot_id"))) {
            String l = r.readLine();
            return l == null ? "" : l.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Error message: string resource name + optional argument (shown in the current language). */
    public void setError(String resName, String arg) {
        try {   // the screen names no technical detail (plain words), the reason stays in the log for help
            android.util.Log.i(Ota.TAG, "error " + resName + (arg == null || arg.isEmpty() ? "" : " (" + arg + ")"));
        } catch (Throwable ignored) {   // the host test has no android.util.Log
        }
        p.edit().putString("state", UpdateState.ERROR.name()).putString("err", resName).putString("err_arg", arg)
                .remove("state_boot").apply();
        changed();
    }

    public String errorRes() { return p.getString("err", ""); }
    public String errorArg() { return p.getString("err_arg", ""); }

    // ---- manifest + chosen package
    public void setOffer(String manifestJson, String packageJson, boolean usb, String usbPath) {
        p.edit().putString("manifest", manifestJson).putString("pkg", packageJson)
                .putBoolean("usb", usb).putString("usb_path", usbPath)
                .putLong("dl_bytes", 0).putString("dl_etag", "").apply();
        changed();
        Ota.announce(app, state());   // a newer offer: the chip names its version
    }

    public String manifestJson() { return p.getString("manifest", ""); }
    public String packageJson() { return p.getString("pkg", ""); }
    public boolean fromUsb() { return p.getBoolean("usb", false); }
    public String usbPath() { return p.getString("usb_path", ""); }

    /** The downloaded files of the offer (Ota.deleteFiles). */
    @Override
    public void deleteFiles() { Ota.deleteFiles(app); }

    /** The deltas that failed on the running build: "build_id|sha256,sha256", empty for any other build. */
    public Set<String> refusedDeltas() {
        String v = p.getString("delta_refused", "");
        int bar = v.indexOf('|');
        if (bar <= 0 || !v.substring(0, bar).equals(Ota.buildId())) return Collections.emptySet();
        Set<String> s = new TreeSet<>(Arrays.asList(v.substring(bar + 1).split(",")));
        s.remove("");
        return s;
    }

    public void refuseDelta(String sha256) {
        Set<String> s = new TreeSet<>(refusedDeltas());
        s.add(sha256);
        p.edit().putString("delta_refused", Ota.buildId() + "|" + String.join(",", s)).apply();
    }

    /** Installs of package {@code sha256} that ended with update_engine's code 20 on the running build (ApplyEnd). */
    public int applyFailures(String sha256) {
        return ApplyEnd.failures(p.getString("apply_failed", ""), Ota.buildId(), sha256);
    }

    public void addApplyFailure(String sha256) {
        p.edit().putString("apply_failed", ApplyEnd.failed(p.getString("apply_failed", ""), Ota.buildId(), sha256)).apply();
    }

    // ---- the install job of this process (not saved: a new process runs no job)
    private static volatile boolean sInstallQueued;
    private static final AtomicBoolean sRetry = new AtomicBoolean();

    /**
     * An install job runs (InstallJob.run), from its last check until update_engine ends: the states it
     * passes through before the writing starts are shown as the install (Shown).
     */
    public boolean installQueued() { return sInstallQueued; }

    public void setInstallQueued(boolean on) {
        if (sInstallQueued == on) return;
        sInstallQueued = on;
        changed();
        Ota.announce(app, Shown.of(state(), on));   // Lumen Home's chip says the update runs, not that one waits
    }

    /** update_engine's end asks for the same package once more (ApplyEnd.Next.RETRY): the worker following it does it. */
    public void requestRetry() { sRetry.set(true); }

    /** Takes the request of {@link #requestRetry}: true once per request. */
    public boolean takeRetry() { return sRetry.getAndSet(false); }

    public void clearOffer() {
        p.edit().remove("manifest").remove("pkg").remove("usb").remove("usb_path")
                .remove("dl_bytes").remove("dl_total").remove("dl_etag").remove("progress").apply();
        changed();
    }

    // ---- download progress
    public long dlBytes() { return p.getLong("dl_bytes", 0); }
    public long dlTotal() { return p.getLong("dl_total", 0); }
    public String dlEtag() { return p.getString("dl_etag", ""); }
    public long dlSpeed() { return p.getLong("dl_speed", 0); }

    public void setDownload(long bytes, long total, String etag, long speed) {
        p.edit().putLong("dl_bytes", bytes).putLong("dl_total", total).putString("dl_etag", etag)
                .putLong("dl_speed", speed).apply();
        changed();
    }

    // ---- install progress 0..1
    public float progress() { return p.getFloat("progress", 0f); }

    public void setProgress(float f) {
        p.edit().putFloat("progress", f).apply();
        changed();
    }

    // ---- check bookkeeping
    public long lastCheck() { return p.getLong("last_check", 0); }
    public void setLastCheck(long t) { p.edit().putLong("last_check", t).apply(); changed(); }

    // ---- the user's word
    /** The sha256 of the package the user confirmed on the update screen (Newest.confirmed); "" = none. */
    public String confirmedSha() { return p.getString("confirmed_sha", ""); }
    public void setConfirmedSha(String sha) { p.edit().putString("confirmed_sha", sha == null ? "" : sha).apply(); }

    /** The sha256 of the package Install automatically started in the idle window (IdleInstall); "" = none. */
    public String autoSha() { return p.getString("auto_sha", ""); }
    public void setAutoSha(String sha) { p.edit().putString("auto_sha", sha == null ? "" : sha).apply(); }

    // ---- settings
    /** The user's mode, else the default (Notify only; the default of older versions was never saved). */
    public int autoMode() { return p.getInt("auto", AutoMode.DEFAULT); }
    public void setAutoMode(int m) { p.edit().putInt("auto", m).apply(); changed(); }

    /** "Beta updates": true on, false off, null never chosen (the build type decides, Ota.betaOn). */
    public Boolean beta() { return p.contains("beta") ? p.getBoolean("beta", false) : null; }

    public void setBeta(boolean on) {
        p.edit().putBoolean("beta", on).apply();
        Ota.setBeta(on);
        changed();
    }

    /** The last check found a verified beta manifest (Checker.probeBeta); false until one is found. */
    public boolean betaPublished() { return p.getBoolean("beta_published", false); }
    public void setBetaPublished(boolean on) {
        if (on != betaPublished()) { p.edit().putBoolean("beta_published", on).apply(); changed(); }
    }

    /**
     * This install saw the statistics choice: the first setup's Done page (StateProvider "stats_seen") or the
     * one-time notice after an update (Notice). Not cleared by the switch.
     */
    public boolean statsSeen() { return p.getBoolean("stats_seen", false); }
    public void setStatsSeen(boolean b) { p.edit().putBoolean("stats_seen", b).apply(); }

    /** Version code of the last boot (Notice: a change makes the notice due) and whether it is due. */
    public int noticeVc() { return p.getInt("notice_vc", 0); }
    public void setNoticeVc(int vc) { p.edit().putInt("notice_vc", vc).apply(); }
    public boolean noticeDue() { return p.getBoolean("notice_due", false); }
    public void setNoticeDue(boolean b) { p.edit().putBoolean("notice_due", b).apply(); }

    /** The random install id of Stats, made on first use. */
    void resetStatsDelivery() {
        StatisticsConsent.resetDelivery(app, p, "stats_id", "stats_day", "stats_try", "stats_vc", "stats_version", "stats_boot");
    }

    public synchronized String statsId() {
        String id = p.getString("stats_id", "");
        if (id.isEmpty()) {
            id = Stats.newId();
            p.edit().putString("stats_id", id).apply();
        }
        return id;
    }

    /** UTC day (yyyy-MM-dd) of the last statistics sent. */
    public String statsDay() { return p.getString("stats_day", ""); }

    /** After a send: the day, and the version it reported (the next send after a change names it as previous). */
    public void setStatsSent(String day, int versionCode, String version, int boot) {
        p.edit().putString("stats_day", day).putInt("stats_vc", versionCode).putString("stats_version", version)
                .putInt("stats_boot", boot).apply();
    }

    /** Settings.Global.BOOT_COUNT of the last send (Stats.due: once per start). */
    public int statsBoot() { return p.getInt("stats_boot", -1); }

    /** Version code and name of the last send; 0 = never sent by this install id. */
    public int statsVc() { return p.getInt("stats_vc", 0); }
    public String statsVersion() { return p.getString("stats_version", ""); }

    /** How the update to build statsMethodBuild() was installed (ota_full, ota_delta, usb), set at its install. */
    public String statsMethod() { return p.getString("stats_method", ""); }
    public String statsMethodBuild() { return p.getString("stats_method_build", ""); }
    public long statsTry() { return p.getLong("stats_try", 0); }
    public void setStatsTry(long t) { p.edit().putLong("stats_try", t).apply(); }

    /** The user allowed, once, that an update copies XGIMI firmware unchanged into the other slot. */
    public boolean firmwareConsent() { return p.getBoolean("consent_fw", false); }
    public void setFirmwareConsent(boolean b) { p.edit().putBoolean("consent_fw", b).apply(); }

    // ---- what we expect after the restart
    public void setPending(String targetBuildId, String targetVersion, String fromBuildId, String fromVersion) {
        String method = fromUsb() ? "usb" : "ota";
        try {
            if (!fromUsb()) method = "ota_" + UpdateManifest.Pkg.parse(packageJson()).type;
        } catch (JSONException ignored) {
            // "ota" says enough
        }
        p.edit().putString("stats_method", method).putString("stats_method_build", targetBuildId).apply();
        p.edit().putString("pend_target", targetBuildId).putString("pend_version", targetVersion)
                .putString("pend_from", fromBuildId).putString("pend_from_version", fromVersion).apply();
    }

    public String pendingTarget() { return p.getString("pend_target", ""); }
    public String pendingVersion() { return p.getString("pend_version", ""); }
    public String pendingFrom() { return p.getString("pend_from", ""); }
    public String pendingFromVersion() { return p.getString("pend_from_version", ""); }

    /**
     * update_engine wrote the other half without the slot switch (52) and the last copy is due (Finish). Kept across a
     * restart of this app, so the worker that follows the install after it (watch) still does the step.
     */
    public boolean finishDue() { return p.getBoolean("finish_due", false); }

    public void setFinishDue(boolean due) {
        p.edit().putBoolean("finish_due", due).apply();
        changed();
    }

    public void clearPending() {
        p.edit().remove("pend_target").remove("pend_version").remove("pend_from").remove("pend_from_version").apply();
    }

    /**
     * Last result shown once in the UI after a restart: "ok:<version>", "unhealthy:<version>" (runs, but
     * the boot gate's check found a problem: {@link #lastWhy}) or "rollback:<version>". Recorded with the
     * running build id ({@link #lastResultBuild}): it is about that build only (Outcome.resultStale).
     */
    public String lastResult() { return p.getString("result", ""); }
    public void setLastResult(String r) { setLastResult(r, ""); }

    public void setLastResult(String r, String why) {
        p.edit().putString("result", r).putString("result_why", why)
                .putString("result_build", r.isEmpty() ? "" : Ota.buildId()).apply();
        changed();
    }

    /** The gate's reason (sys.lumen.ota.why) that goes with an "unhealthy:" result, else "". */
    public String lastWhy() { return p.getString("result_why", ""); }

    /** Build id that ran when the last result was recorded; "" for results of the 1.0 / 1.0.0 updater. */
    public String lastResultBuild() { return p.getString("result_build", ""); }

    /** Version whose first boot still waits for the boot gate's verdict (CheckJob JOB_GATE), else "". */
    public String gateWatch() { return p.getString("gate_watch", ""); }
    public void setGateWatch(String version) { p.edit().putString("gate_watch", version).apply(); }
}
