// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.setup.Finisher.Missing;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.system.SetupWizard;
import org.lumen.testkit.SettingsAnswers;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The end of the setup over a projector app that switches the home screen, or does not, and settings that take a flag, or do not. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class FinisherTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final SetupState st = new SetupState(app);
    private final SettingsAnswers android = SettingsAnswers.install();

    @Before public void aNewProjector() {
        for (HomeApp h : HomeApp.values()) install(h.pkg);
        install(Sys.PKG_GMS);
        ActivityInfo wizard = new ActivityInfo();
        wizard.packageName = SetupWizard.ACTIVITY.getPackageName();
        wizard.name = SetupWizard.ACTIVITY.getClassName();
        wizard.enabled = true;
        wizard.applicationInfo = image(wizard.packageName);
        shadowOf(app.getPackageManager()).addOrUpdateActivity(wizard);
        ProjectorApp.says.clear();
        ProjectorApp.told.clear();
        Updater.told.clear();
        Robolectric.setupContentProvider(ProjectorApp.class, Bridge.AUTHORITY);
        st.setLauncher(HomeApp.CLASSIC);
    }

    private static ApplicationInfo image(String pkg) {
        ApplicationInfo a = new ApplicationInfo();
        a.packageName = pkg;
        a.enabled = true;
        a.flags = ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM;
        return a;
    }

    private void install(String pkg) {
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.applicationInfo = image(pkg);
        shadowOf(app.getPackageManager()).installPackage(p);
    }

    /** Every flag, the state and the wizard say the same. */
    private void over(boolean yes) {
        assertThat(FirstSetup.done(app)).isEqualTo(yes);
        assertThat(st.state()).isEqualTo(yes ? SetupState.STATE_DONE : SetupState.STATE_FINISHING);
        assertThat(SetupWizard.on(app)).isEqualTo(!yes);
        if (yes) assertThat(Settings.Global.getInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0)).isEqualTo(1);
    }

    @Test public void allOfItIsDone() {
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(st.launcherApplied()).isTrue();
        assertThat(ProjectorApp.asked).isEqualTo("classic");
        assertThat(shadowOf(app).getBroadcastIntents().stream().map(Intent::getPackage)).contains(Sys.PKG_GMS);
        assertThat(Finisher.homeIntent(app, st).getPackage()).isNull();
    }

    /**
     * The statistics wait for the end of the setup, and the job of this start has run long before it: whoever sends them hears of the end, the
     * updater too, and only once the flags stand. Else a new projector was first counted at its next start.
     */
    @Test public void theEndStartsTheStatistics() {
        Robolectric.setupContentProvider(Updater.class, Bridge.UPDATER);
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        assertThat(ProjectorApp.told).containsExactly("setup_over");
        assertThat(Updater.told).containsExactly("setup_over");
        assertThat(Updater.over).isTrue();
        assertThat(Updater.choice).isNull();                    // nobody has answered: that is no choice
        // a projector in use has no such end
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        assertThat(Updater.told).hasSize(1);
    }

    /** The projector app is away for good when the user has said no: whoever sends reads the no all the same. */
    @Test public void aRefusalNeedsNoProjectorApp() {
        Robolectric.setupContentProvider(Updater.class, Bridge.UPDATER);
        for (int i = 0; i < 3; i++) ProjectorApp.says.add("not_ready");
        st.setStatistics(false);
        assertThat(Finisher.run(app, st, true)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(Updater.told).containsExactly("setup_over");
        assertThat(Updater.choice).isFalse();
    }

    /** Android does not take the no: the setup is not over, so nothing is sent, and the next start tries it again. */
    @Test public void aRefusalThatIsNotStoredHoldsTheEnd() {
        ContextWrapper refused = new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() {
                if (StackWalker.getInstance().walk(s -> s.anyMatch(f -> f.getClassName().equals(StatisticsConsent.class.getName())))) throw new SecurityException("refused");
                return super.getContentResolver();
            }
        };
        st.setStatistics(false);
        assertThat(Finisher.run(refused, st, false)).isEqualTo(Missing.END);
        over(false);
        assertThat(ProjectorApp.told).isEmpty();
        assertThat(Finisher.run(app, new SetupState(app), false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(StatisticsConsent.chosen(app)).isFalse();
    }

    /** The power went behind the flags. The answer of the setup is not put over what the user has chosen since, and is not lost either. */
    @Test public void aLaterChoiceAboutTheStatisticsStands() {
        for (boolean later : new boolean[] {true, false}) {
            st.setState(SetupState.STATE_FINISHING);
            assertThat(SetupWizard.end(app)).isTrue();
            st.setStatistics(!later);
            assertThat(StatisticsConsent.set(app, later)).isTrue();
            assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
            assertThat(StatisticsConsent.chosen(app)).isEqualTo(later);
        }
        Settings.Global.putString(app.getContentResolver(), "lumen_statistics", null);
        st.setState(SetupState.STATE_FINISHING);
        st.setStatistics(false);
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        assertThat(StatisticsConsent.chosen(app)).isFalse();
    }

    /** The projector app is being restarted, or still at it when it has to answer. */
    @Test public void aLateHomeScreenIsWaitedFor() {
        ProjectorApp.says.add("busy");
        ProjectorApp.says.add("pending");
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(st.launcherApplied()).isTrue();
    }

    @Test public void withoutTheHomeScreenTheWizardStays() {
        for (int i = 0; i < 6; i++) ProjectorApp.says.add(i % 2 == 0 ? "denied" : "pending");
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.HOME_SCREEN);
        over(false);
        assertThat(HomeChoice.read(app).nobody()).isTrue();
        assertThat(Finisher.homeIntent(app, st).getPackage()).isEqualTo(HomeApp.CLASSIC.pkg);
        // the user goes on: the projector app reads the choice at the next start
        assertThat(Finisher.run(app, st, true)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(HomeChoice.read(app).app()).isEqualTo(HomeApp.CLASSIC);
    }

    /** A setting that Android does not take: nothing says that the setup is over, and the next start goes on. */
    @Test public void aFlagThatIsNotWrittenEndsNothing() {
        ContextWrapper refused = new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { throw new SecurityException("refused"); }
        };
        assertThat(Finisher.run(refused, st, false)).isEqualTo(Missing.END);
        over(false);
        assertThat(Finisher.run(app, new SetupState(app), false)).isEqualTo(Missing.NOTHING);
        over(true);
    }

    /** An update of a projector in use: only the home screen is new, nobody hears of the end of a setup, and a later choice is not undone. */
    @Test public void aProjectorInUseOnlyGetsItsHomeScreen() {
        assertThat(SetupWizard.end(app)).isTrue();
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(shadowOf(app).getBroadcastIntents()).isEmpty();
        ProjectorApp.asked = null;
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        assertThat(ProjectorApp.asked).isNull();
    }

    /** The power went behind the last flag and before the rest: the next start does the rest, and leaves the home screen as it is now. */
    @Test public void anEndCutShortBehindTheFlagsGoesOn() {
        st.setState(SetupState.STATE_FINISHING);
        HomeApp.choose(app, HomeApp.CLASSIC);
        assertThat(SetupWizard.end(app)).isTrue();
        assertThat(SetupWizard.on(app)).isTrue();
        HomeApp.choose(app, HomeApp.LUMEN);                     // the user has switched since
        ProjectorApp.asked = null;
        assertThat(Finisher.run(app, new SetupState(app), false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(ProjectorApp.asked).isNull();
        assertThat(HomeChoice.read(app).app()).isEqualTo(HomeApp.LUMEN);
        assertThat(shadowOf(app).getBroadcastIntents().stream().map(Intent::getPackage)).contains(Sys.PKG_GMS);
    }

    /** The same start, and the settings do not say what the user has chosen since: nothing is written over it, and the user is asked. */
    @Test public void aChoiceThatCannotBeReadIsNotReplaced() {
        st.setState(SetupState.STATE_FINISHING);
        assertThat(SetupWizard.end(app)).isTrue();
        ProjectorApp.asked = null;
        android.dead = true;
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.HOME_SCREEN);
        assertThat(SetupWizard.on(app)).isTrue();
        assertThat(Finisher.run(app, st, true)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(ProjectorApp.asked).isNull();
        android.dead = false;
        assertThat(HomeChoice.read(app).nobody()).isTrue();     // the choice of the setup was not written there either
    }

    /** The power went between "done" and the wizard that turns itself off. */
    @Test public void aWizardThatIsStillOnBehindDoneTurnsItselfOff() {
        HomeApp.choose(app, HomeApp.LUMEN);
        assertThat(SetupWizard.end(app)).isTrue();
        st.setState(SetupState.STATE_DONE);
        ProjectorApp.asked = null;
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(ProjectorApp.asked).isNull();
        assertThat(HomeChoice.read(app).app()).isEqualTo(HomeApp.LUMEN);
    }

    /** The settings are younger than what the setup has written itself, and the power cut has taken them: the choice is made again. */
    @Test public void aChoiceThatThePowerCutTookIsMadeAgain() {
        st.setState(SetupState.STATE_FINISHING);
        st.setLauncherApplied(true);
        ProjectorApp.asked = null;
        assertThat(Finisher.run(app, st, false)).isEqualTo(Missing.NOTHING);
        over(true);
        assertThat(ProjectorApp.asked).isEqualTo("classic");
    }

    /** The updater of the image. */
    public static final class Updater extends Quiet {
        static final List<String> told = Collections.synchronizedList(new ArrayList<>());
        /** The flags stood already when it was asked. */
        static volatile boolean over;
        /** What the user had chosen by then. */
        static volatile Boolean choice;

        @Override public Bundle call(String method, String arg, Bundle extras) {
            told.add(method);
            over = FirstSetup.done(getContext());
            choice = StatisticsConsent.chosen(getContext());
            Bundle b = new Bundle();
            b.putBoolean("ok", true);
            return b;
        }
    }

    /** What it says to each request, "" and nothing: the home screen is switched. */
    public static final class ProjectorApp extends Quiet {
        static final Deque<String> says = new ArrayDeque<>();
        static volatile String asked;
        /** The other requests. */
        static final List<String> told = Collections.synchronizedList(new ArrayList<>());

        @Override public synchronized Bundle call(String method, String arg, Bundle extras) {
            if (!method.equals(Bridge.M_SET_LAUNCHER)) {
                told.add(method);
                Bundle b = new Bundle();
                b.putBoolean("ok", true);
                return b;
            }
            asked = extras.getString("target");
            String word = says.isEmpty() ? "" : says.remove();
            Bundle b = new Bundle();
            b.putBoolean("ok", word.isEmpty() || word.equals("pending"));
            if (word.isEmpty()) b.putString("holder", HomeApp.of(asked).pkg);
            else b.putString("err", word);
            return b;
        }
    }

    /** A provider that has nothing but its calls. */
    abstract static class Quiet extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }

        @Override public String getType(Uri uri) { return null; }

        @Override public Uri insert(Uri uri, ContentValues values) { return null; }

        @Override public int delete(Uri uri, String selection, String[] args) { return 0; }

        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
    }
}
