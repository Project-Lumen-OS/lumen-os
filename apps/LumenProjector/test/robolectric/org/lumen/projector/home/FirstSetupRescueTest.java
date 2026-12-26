// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.system.SetupWizard;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;

/** A boot of a projector whose first setup is not over: somebody has to end it. */
@RunWith(RobolectricTestRunner.class)
public final class FirstSetupRescueTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aNewProcess() {
        ReflectionHelpers.setStaticField(LauncherSwitcher.class, "sWorker", null);      // the thread of an earlier test has ended
    }

    private void activity(ComponentName name, String category) {
        ActivityInfo a = new ActivityInfo();
        a.packageName = name.getPackageName();
        a.name = name.getClassName();
        a.enabled = a.exported = true;
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = a.packageName;
        a.applicationInfo.enabled = true;
        a.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM;
        shadowOf(app.getPackageManager()).addOrUpdateActivity(a);
        if (category == null) return;
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(category);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(name, f);
    }

    private Intent started() {
        FirstSetupRescue.atBoot(app);
        shadowOf(Looper.getMainLooper()).idle();
        return shadowOf(app).getNextStartedActivity();
    }

    @Test public void withoutAWizardTheProjectorIsSetUp() {
        assertThat(started()).isNull();
        assertThat(FirstSetup.done(app)).isTrue();
    }

    @Test public void anotherSetupAppKeepsItsPlace() {
        activity(new ComponentName("com.example.setup", "com.example.setup.Wizard"), Intent.CATEGORY_SETUP_WIZARD);
        assertThat(started()).isNull();
        assertThat(FirstSetup.done(app)).isFalse();
    }

    /** A power cut after the home screen got its role and before the flags. */
    @Test public void aWizardThatNobodyWouldStartGoesOn() {
        activity(SetupWizard.ACTIVITY, null);
        activity(new ComponentName(HomeApp.LUMEN.pkg, "org.lumen.home.HomeActivity"), Intent.CATEGORY_HOME);
        assertThat(started().getComponent()).isEqualTo(SetupWizard.ACTIVITY);
        assertThat(FirstSetup.done(app)).isFalse();
    }

    /** A power cut behind the flags and before the wizard was off: it goes on at each start until it is off, and the home screen is looked after meanwhile. */
    @Test public void aWizardThatIsOnBehindTheFlagsGoesOnToo() {
        activity(SetupWizard.ACTIVITY, null);
        activity(new ComponentName(HomeApp.LUMEN.pkg, "org.lumen.home.HomeActivity"), Intent.CATEGORY_HOME);
        HomeApp.choose(app, HomeApp.LUMEN);
        assertThat(SetupWizard.end(app)).isTrue();
        assertThat(started().getComponent()).isEqualTo(SetupWizard.ACTIVITY);
        assertThat(started().getComponent()).isEqualTo(SetupWizard.ACTIVITY);
        LauncherSwitcher.ensure(app);
        LauncherSwitcher.applySync(app, HomeApp.CLASSIC, "behind it, and not installed", 5_000);
        assertThat(ShadowLog.getLogsForTag("LumenLauncher").stream().map(l -> l.msg).anyMatch(m -> m.startsWith("ensure: mode=" + HomeApp.LUMEN.id))).isTrue();
        assertThat(HomeChoice.read(app).app()).isEqualTo(HomeApp.LUMEN);
        assertThat(SetupWizard.off(app)).isTrue();
        assertThat(started()).isNull();
    }

    @Test public void aWizardThatIsTheHomeScreenNeedsNobody() {
        activity(SetupWizard.ACTIVITY, Intent.CATEGORY_HOME);
        assertThat(started()).isNull();
        assertThat(FirstSetup.done(app)).isFalse();
    }
}
