// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;

import org.lumen.privacy.StatisticsConsent;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.system.SetupWizard;

import java.util.function.Supplier;

/**
 * The end of the setup, step by step ("finish home screen: DONE" in the log). What the setup promises comes first and is read back: the home
 * screen that the user chose, the answer about the statistics, then the flags that say that the setup is over. While one of them is missing
 * the wizard stays on, and the user is asked ({@link Missing}). "finishing" is written before all of it and "done" after it, so a power cut in
 * between runs it again at the next start, and every step may run twice.
 */
public final class Finisher {
    /** What became of a step. */
    private enum Did { DONE, NOT_NEEDED, FAILED }

    /** What the setup could not do. */
    public enum Missing { NOTHING, HOME_SCREEN, END }

    private static final String ACTION_TV_SETTINGS_POST_SETUP = "com.google.android.tungsten.setupwraith.TV_SETTINGS_POST_SETUP";
    private static final String ACTION_SETUP_WIZARD_FINISHED = "com.google.android.setupwizard.SETUP_WIZARD_FINISHED";
    /** The projector app comes back within seconds when it is just being restarted. */
    private static final int HOME_TRIES = 3;
    private static final long HOME_AGAIN_MS = 1_500;

    private Finisher() {}

    /**
     * Worker thread only (the projector app can take seconds). {@code withoutHome}: the user goes on although the home screen could not be
     * switched; the choice is written down, and the projector app follows it at the next start.
     */
    public static Missing run(Context c, SetupState st, boolean withoutHome) {
        long t0 = SystemClock.elapsedRealtime();
        // over already (an update of a projector in use): the home screen is all that is asked, and nobody is told of an end
        boolean ends = SetupState.STATE_FINISHING.equals(st.state()) || !FirstSetup.done(c);
        if (ends) st.setState(SetupState.STATE_FINISHING);
        if (step("home screen", () -> homeScreen(c, st)) == Did.FAILED) {
            if (!withoutHome) return Missing.HOME_SCREEN;
            step("home screen, written down", () -> writeDown(c, st));
        }
        // before the flags, for they let the statistics go: without the answer the setup is not over, and nothing is sent
        if (ends && step("answer about the statistics", () -> answer(c, st)) == Did.FAILED) return Missing.END;
        if (step("end", () -> SetupWizard.end(c) ? Did.DONE : Did.FAILED) == Did.FAILED) return Missing.END;
        // the setup is over: what follows tidies up and promises nothing, a failure is only in the log
        step("Google's wizard off", () -> googlesWizardOff(c));
        step("told", () -> ends ? tell(c) : Did.NOT_NEEDED);
        step("statistics", () -> !ends ? Did.NOT_NEEDED : Bridge.setupOverSync(c) ? Did.DONE : Did.FAILED);
        st.setState(SetupState.STATE_DONE);
        step("off", () -> SetupWizard.off(c) ? Did.DONE : Did.FAILED);
        L.i("finish over ms=" + (SystemClock.elapsedRealtime() - t0));
        return Missing.NOTHING;
    }

    private static Did step(String what, Supplier<Did> step) {
        Did did;
        try {
            did = step.get();
        } catch (RuntimeException e) {
            L.w("finish " + what, e);
            did = Did.FAILED;
        }
        L.i("finish " + what + ": " + did);
        return did;
    }

    /**
     * The one to switch to, null when there is nothing to do: it was switched before, or there is no home screen at all. Once the flags are
     * written, the choice that Android has is the one that counts: this end was cut short behind the home screen, and the user may have
     * switched since. When Android says that there is none, nothing was switched for good, whatever is written here: a power cut can take
     * the last settings. When it does not answer, an {@link IllegalStateException}: a later choice may stand there, and nobody writes over it.
     */
    private static HomeApp wanted(Context c, SetupState st) {
        if (SetupState.STATE_DONE.equals(st.state())) return null;
        if (st.launcherApplied() || FirstSetup.done(c)) {
            HomeChoice now = HomeChoice.read(c);
            for (int i = 1; !now.read && i < HOME_TRIES; i++) {
                SystemClock.sleep(HOME_AGAIN_MS);
                now = HomeChoice.read(c);
            }
            if (!now.read) throw new IllegalStateException("the choice of the home screen cannot be read");
            if (now.app() != null) return null;
        }
        HomeApp choice = st.launcher();
        return choice != null ? choice : HomeApp.first(c);
    }

    /** The projector app switches it and says which home screen Android has then. */
    private static Did homeScreen(Context c, SetupState st) {
        HomeApp h = wanted(c, st);
        if (h == null) return Did.NOT_NEEDED;
        for (int i = 1; i <= HOME_TRIES; i++) {
            Bundle r = Bridge.setLauncherSync(c, h);
            if (Bridge.ok(r) && h.pkg.equals(r.getString("holder"))) {
                st.setLauncherApplied(true);
                return Did.DONE;
            }
            L.w("home screen " + h.id + ", try " + i + ": " + (Bridge.ok(r) ? "the holder is " + r.getString("holder") : Bridge.err(r)));
            if (i < HOME_TRIES) SystemClock.sleep(HOME_AGAIN_MS);
        }
        return Did.FAILED;
    }

    /**
     * What the user has answered in the last step, in case it could not be stored then. Behind the flags the choice that Android has counts, as with
     * the home screen: the answer was stored before them, and the user may have changed it since.
     */
    private static Did answer(Context c, SetupState st) {
        if (st.statistics() == null || FirstSetup.done(c) && StatisticsConsent.chosen(c) != null) return Did.NOT_NEEDED;
        return st.storeStatistics(c) ? Did.DONE : Did.FAILED;
    }

    private static Did writeDown(Context c, SetupState st) {
        HomeApp h = wanted(c, st);
        if (h == null) return Did.NOT_NEEDED;
        HomeApp.choose(c, h);
        return HomeChoice.read(c).app() == h ? Did.DONE : Did.FAILED;
    }

    /** It ends by itself once the flags are written, and the image has it off too. */
    private static Did googlesWizardOff(Context c) {
        PackageManager pm = c.getPackageManager();
        try {
            pm.getActivityInfo(Sys.SETUPWRAITH_MAIN, PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (PackageManager.NameNotFoundException e) {
            return Did.NOT_NEEDED;
        }
        pm.setComponentEnabledSetting(Sys.SETUPWRAITH_MAIN, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        return pm.getComponentEnabledSetting(Sys.SETUPWRAITH_MAIN) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ? Did.DONE : Did.FAILED;
    }

    /** What SetupWraith's performFinishingTasks broadcasts (not its screensaver and its stay-awake: IdleOwner of the projector app has them). */
    private static Did tell(Context c) {
        if (Sys.installed(c, Sys.PKG_TVSETTINGS)) {
            c.sendBroadcast(new Intent(ACTION_TV_SETTINGS_POST_SETUP).setPackage(Sys.PKG_TVSETTINGS), Manifest.permission.WRITE_SECURE_SETTINGS);
        }
        if (Sys.installed(c, Sys.PKG_GMS)) c.sendBroadcast(new Intent(ACTION_SETUP_WIZARD_FINISHED).setPackage(Sys.PKG_GMS));
        return Did.DONE;
    }

    /** The way out. While the wizard is on, HOME would lead back to it, so the home screen is named. */
    public static Intent homeIntent(Context c, SetupState st) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        HomeApp h = HomeChoice.read(c).app();
        if (h == null) h = st.launcher() != null ? st.launcher() : HomeApp.first(c);
        return h == null || !SetupWizard.on(c) ? home : home.setPackage(h.pkg);
    }
}
