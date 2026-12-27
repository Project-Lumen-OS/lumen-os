// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.home.HomeScreens;
import org.lumen.projector.recents.RecentsActivity;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The home screen and the recent apps in the menu of every projector. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class HomeRowsTest {
    private Application app;
    private HomeRows rows;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        rows = new HomeRows(app, new HomeScreens(app));
        setup(1);
    }

    private void setup(int done) {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", done);
        Settings.Secure.putInt(app.getContentResolver(), "tv_user_setup_complete", done);
    }

    private void install(String pkg) {
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        shadowOf(app.getPackageManager()).installPackage(p);
    }

    private String home() {
        MenuState.Builder b = MenuState.builder();
        rows.read(MenuState.builder().build(), b);
        return b.build().get(FeatureId.SETTINGS_LAUNCHER);
    }

    private ResultKind set(FeatureId f, String value) {
        List<Result> got = new ArrayList<>();
        rows.set(f, value, got::add);
        return got.get(0).kind;
    }

    /** Only the Google add-on brings the classic home screen: without it there is nothing to choose. */
    @Test
    public void theHomeScreenIsAChoiceWhereThereAreTwo() {
        install("org.lumen.home");
        assertThat(rows.available(FeatureId.SETTINGS_LAUNCHER)).isFalse();
        assertThat(home()).isNull();
        assertThat(rows.available(FeatureId.SETTINGS_RECENTS)).isTrue();
        install("com.google.android.tvlauncher");
        assertThat(rows.available(FeatureId.SETTINGS_LAUNCHER)).isTrue();
        assertThat(home()).isNull();                                                         // nobody has chosen, and Android names none
        Settings.Secure.putString(app.getContentResolver(), "z9x_launcher", "classic");      // what Lumen Setup wrote down
        assertThat(home()).isEqualTo("classic");
    }

    @Test
    public void theHomeScreenAsksFirstWithTheTextOfTheNewOne() {
        assertThat(rows.confirm(FeatureId.SETTINGS_LAUNCHER, "classic", null).message).isEqualTo("launcher_confirm_classic");
        assertThat(rows.confirm(FeatureId.SETTINGS_LAUNCHER, "lumen", null).message).isEqualTo("launcher_confirm_lumen");
        assertThat(rows.confirm(FeatureId.SETTINGS_RECENTS, null, null)).isNull();
        assertThat(set(FeatureId.SETTINGS_LAUNCHER, "another")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.SETTINGS_RECENTS, "lumen")).isEqualTo(ResultKind.FAILED);
    }

    /** The answer is that of Android, not of the request: it takes the role, or it does not. */
    @Test
    public void aSwitchIsDoneWhenAndroidHasTheNewOne() {
        List<Consumer<Boolean>> asked = new ArrayList<>();
        rows = new HomeRows(app, new HomeRows.Owner() {
            @Override public boolean choice() { return true; }

            @Override public Boolean classic() { return false; }

            @Override public Confirm question(boolean classic) { return null; }

            @Override public void choose(boolean classic, Consumer<Boolean> done) { asked.add(done); }

            @Override public void openRecents() { }
        });
        List<Result> got = new ArrayList<>();
        rows.set(FeatureId.SETTINGS_LAUNCHER, "classic", got::add);
        rows.set(FeatureId.SETTINGS_LAUNCHER, "classic", got::add);
        assertThat(got).isEmpty();
        asked.get(0).accept(true);
        asked.get(1).accept(false);
        assertThat(got.get(0).kind).isEqualTo(ResultKind.DONE);
        assertThat(got.get(1).kind).isEqualTo(ResultKind.REFUSED);
    }

    @Test
    public void bothWaitForTheFirstSetup() {
        for (FeatureId f : rows.features()) assertThat(rows.blocked(f, null, null)).isNull();
        setup(0);
        for (FeatureId f : rows.features()) assertThat(rows.blocked(f, null, null).res).isEqualTo("lumen_m_toast_setup_running");
    }

    @Test
    public void theRecentAppsAreAScreenOfThisApp() {
        assertThat(rows.open(FeatureId.SETTINGS_RECENTS, null)).isTrue();
        assertThat(shadowOf(app).getNextStartedActivity().getComponent().getClassName()).isEqualTo(RecentsActivity.class.getName());
        assertThat(rows.open(FeatureId.SETTINGS_LAUNCHER, null)).isFalse();
    }
}
