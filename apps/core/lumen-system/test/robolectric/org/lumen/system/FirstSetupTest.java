// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** When the first setup is over, and that its wizard goes only then. */
@RunWith(RobolectricTestRunner.class)
public final class FirstSetupTest {
    private final Application app = RuntimeEnvironment.getApplication();

    private void flag(String name, int value) { Settings.Secure.putInt(app.getContentResolver(), name, value); }

    private void wizard() {
        ActivityInfo a = new ActivityInfo();
        a.packageName = SetupWizard.ACTIVITY.getPackageName();
        a.name = SetupWizard.ACTIVITY.getClassName();
        a.enabled = true;
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = a.packageName;
        a.applicationInfo.enabled = true;
        a.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM;
        shadowOf(app.getPackageManager()).addOrUpdateActivity(a);
    }

    /** The apps used to differ here: a missing flag was a yes for HDMI and a no for the menu, and most asked for one of the two only. */
    @Test public void bothFlagsAndNothingLess() {
        assertThat(FirstSetup.done(app)).isFalse();
        flag(Settings.Secure.USER_SETUP_COMPLETE, 1);
        assertThat(FirstSetup.done(app)).isFalse();
        flag(Settings.Secure.TV_USER_SETUP_COMPLETE, 1);
        assertThat(FirstSetup.done(app)).isTrue();
        flag(Settings.Secure.USER_SETUP_COMPLETE, 0);
        assertThat(FirstSetup.done(app)).isFalse();
        assertThat(FirstSetup.done(new Refusing(app))).isFalse();
    }

    @Test public void theWizardGoesOnlyWhenTheSetupIsOver() {
        assertThat(SetupWizard.on(app)).isFalse();                  // an image without one
        wizard();
        assertThat(SetupWizard.on(app)).isTrue();
        assertThat(SetupWizard.end(new Refusing(app))).isFalse();
        assertThat(SetupWizard.off(app)).isFalse();
        assertThat(SetupWizard.on(app)).isTrue();
        assertThat(SetupWizard.end(app)).isTrue();
        assertThat(Settings.Global.getInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0)).isEqualTo(1);
        assertThat(SetupWizard.off(app)).isTrue();
        assertThat(SetupWizard.on(app)).isFalse();
    }
}
