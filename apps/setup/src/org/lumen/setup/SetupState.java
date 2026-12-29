// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.privacy.StatisticsConsent;
import org.lumen.system.HomeApp;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Wizard state in device-protected storage (survives a power cut, wiped with /data, so a factory
 * reset or the wipe-on-flash brings the wizard back). Nothing setup-related lives outside /data.
 */
public final class SetupState {
    public static final String STATE_UI = "ui";
    public static final String STATE_FINISHING = "finishing";
    public static final String STATE_DONE = "done";

    private static final String K_STATE = "state";
    private static final String K_STEP = "step";
    private static final String K_LAUNCHER = "launcher";
    private static final String K_LAUNCHER_APPLIED = "launcherApplied";
    private static final String K_CRASHES = "crashes";
    private static final String K_TZ_SOURCE = "tzSource";
    private static final String K_TZ_MANUAL = "tzManual";
    private static final String K_REMOTE_SEEN = "remoteSeen";
    private static final String K_GEO_CC = "geoCc";
    private static final String K_STATISTICS = "statistics";

    private final SharedPreferences p;

    public SetupState(Context c) {
        Context de = c.createDeviceProtectedStorageContext();
        p = de.getSharedPreferences("setup", Context.MODE_PRIVATE);
    }

    public String state() { return p.getString(K_STATE, STATE_UI); }

    /** Synchronous: a crash or power cut right after must resume the finish, not the UI. */
    public void setState(String s) { p.edit().putString(K_STATE, s).commit(); }

    public String step() { return p.getString(K_STEP, null); }

    public void setStep(String id) { p.edit().putString(K_STEP, id).apply(); }

    /** The home screen that the user chose, null while nobody has. */
    public HomeApp launcher() { return HomeApp.of(p.getString(K_LAUNCHER, null)); }

    /** A new choice is not switched to yet. */
    public void setLauncher(HomeApp h) { p.edit().putString(K_LAUNCHER, h.id).remove(K_LAUNCHER_APPLIED).apply(); }

    public boolean launcherApplied() { return p.getBoolean(K_LAUNCHER_APPLIED, false); }

    public void setLauncherApplied(boolean b) { p.edit().putBoolean(K_LAUNCHER_APPLIED, b).commit(); }

    public String tzSource() { return p.getString(K_TZ_SOURCE, "none"); }

    public void setTzSource(String s) { p.edit().putString(K_TZ_SOURCE, s).apply(); }

    public boolean tzManual() { return p.getBoolean(K_TZ_MANUAL, false); }

    public void setTzManual(boolean b) { p.edit().putBoolean(K_TZ_MANUAL, b).apply(); }

    public boolean remoteSeen() { return p.getBoolean(K_REMOTE_SEEN, false); }

    public void setRemoteSeen(boolean b) { p.edit().putBoolean(K_REMOTE_SEEN, b).apply(); }

    /** Country of the last IP lookup (time-zone picker starts with its zones), or null. */
    public String geoCountry() { return p.getString(K_GEO_CC, null); }

    public void setGeoCountry(String country) { p.edit().putString(K_GEO_CC, country).apply(); }

    /** The answer about the statistics, null while nobody has pressed the switch. */
    public Boolean statistics() { return p.contains(K_STATISTICS) ? p.getBoolean(K_STATISTICS, false) : null; }

    /** Synchronous: a refusal must not get lost with the power. */
    public void setStatistics(boolean on) { p.edit().putBoolean(K_STATISTICS, on).commit(); }

    /**
     * Puts the answer where every app that sends looks for it, and reads it back. The setup writes it itself: a projector app that hangs would
     * lose it, or take an older answer after a newer one. False: it is not there. On the worker of the wizard, one after the other.
     */
    public boolean storeStatistics(Context c) {
        Boolean on = statistics();
        return on == null || on.equals(StatisticsConsent.chosen(c)) || StatisticsConsent.set(c, on) && on.equals(StatisticsConsent.chosen(c));
    }

    /**
     * The setup is over and begins once more, for its flags are gone. A yes from then is forgotten, the user may have taken it back in the settings
     * since. A no stays, and the question shows it.
     */
    public void beginAgain() {
        SharedPreferences.Editor e = p.edit().putString(K_STATE, STATE_UI).remove(K_LAUNCHER_APPLIED);
        if (Boolean.TRUE.equals(statistics())) e.remove(K_STATISTICS);
        e.commit();
    }

    // ------------------------------------------------------------------ crash guard

    /** The start of Android and the time since then. */
    private record Crash(int boot, long elapsed) {}

    private List<Crash> crashes() {
        List<Crash> out = new ArrayList<>();
        for (String s : p.getString(K_CRASHES, "").split(",")) {
            int c = s.indexOf(':');
            if (c <= 0) continue;
            try {
                out.add(new Crash(Integer.parseInt(s.substring(0, c)), Long.parseLong(s.substring(c + 1))));
            } catch (NumberFormatException ignored) {
                // a broken entry is no crash
            }
        }
        return out;
    }

    /**
     * Records one crash ("boot:elapsedRealtime"). Synchronous: called from the uncaught-exception
     * handler right before the process dies. Only the last 8 entries are kept.
     */
    public void recordCrash(int boot, long elapsed) {
        List<Crash> all = crashes();
        all.add(new Crash(boot, elapsed));
        String last = all.stream().skip(Math.max(0, all.size() - 8)).map(c -> c.boot + ":" + c.elapsed).collect(Collectors.joining(","));
        p.edit().putString(K_CRASHES, last).commit();
    }

    /**
     * Crashes in this boot within the last {@code windowMs} since the last completed step. Power
     * cycles and low-memory kills (no exception) never count, so a crash loop is the only trigger.
     */
    public int recentCrashes(int boot, long elapsed, long windowMs) {
        return (int) crashes().stream().filter(c -> c.boot == boot && elapsed >= c.elapsed && elapsed - c.elapsed < windowMs).count();
    }

    /** A step was completed: the UI is alive and usable. */
    public void clearCrashes() {
        if (!p.getString(K_CRASHES, "").isEmpty()) p.edit().putString(K_CRASHES, "").apply();
    }
}
