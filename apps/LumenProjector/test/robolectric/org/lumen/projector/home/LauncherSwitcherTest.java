// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.system.HomeApp;
import org.lumen.system.SetupWizard;
import org.lumen.testkit.SettingsAnswers;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

/** The choice of the user when a switch does not come off. Robolectric gives nobody the role of the home screen, so each switch that begins is refused. */
@RunWith(RobolectricTestRunner.class)
public final class LauncherSwitcherTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final SettingsAnswers android = SettingsAnswers.install();

    @Before public void bothHomeScreens() {
        ReflectionHelpers.setStaticField(LauncherSwitcher.class, "sWorker", null);      // the thread of an earlier test has ended
        for (HomeApp h : HomeApp.values()) {
            PackageInfo p = new PackageInfo();
            p.packageName = h.pkg;
            p.applicationInfo = new ApplicationInfo();
            p.applicationInfo.packageName = h.pkg;
            p.applicationInfo.enabled = true;
            shadowOf(app.getPackageManager()).installPackage(p);
        }
    }

    private String word() { return Settings.Secure.getString(app.getContentResolver(), HomeApp.SETTING); }

    private void write(String word) { Settings.Secure.putString(app.getContentResolver(), HomeApp.SETTING, word); }

    private static String toLumen(Context c) {
        Bundle r = LauncherSwitcher.applySync(c, HomeApp.LUMEN, "test", 10_000);
        assertThat(r.getBoolean("ok")).isFalse();
        return r.getString("err");
    }

    @Test public void aRefusedRolePutsBackWhatWasThere() {
        for (String before : new String[] {HomeApp.CLASSIC.id, "later", null}) {
            write(before);
            assertThat(toLumen(app)).isEqualTo("denied");
            assertThat(word()).isEqualTo(before);
        }
    }

    /** The settings do not answer for a moment: a switch that could not be taken back is not begun, and the start repairs nothing. */
    @Test public void aChoiceThatCannotBeReadIsLeftAlone() {
        write(HomeApp.CLASSIC.id);
        assertThat(SetupWizard.end(app)).isTrue();
        Context silent = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }

            @Override public ContentResolver getContentResolver() { throw new IllegalStateException("no answer"); }
        };
        assertThat(toLumen(silent)).isEqualTo("not_ready");
        assertThat(word()).isEqualTo(HomeApp.CLASSIC.id);
        write(null);
        android.dead = true;                                    // null from Settings, and nobody behind it
        assertThat(toLumen(app)).isEqualTo("not_ready");
        LauncherSwitcher.ensure(app);
        assertThat(toLumen(app)).isEqualTo("not_ready");
        assertThat(word()).isNull();
    }
}
