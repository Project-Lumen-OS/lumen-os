// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.parental.ParentalClient;
import org.lumen.parental.ParentalProvider;
import org.lumen.parental.ParentalSettings;
import org.lumen.parental.PinActivity;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

/** The plain list of apps that Home shows after it has crashed again and again: no way around the child lock. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SafeModeLockTest {
    private static final String FILMS = "com.films.app";
    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aProjectorWithAnApp() throws Exception {
        NamedResources.use(org.lumen.icons.R.class);
        NamedResources.use(R.class);
        ProviderInfo p = new ProviderInfo();
        p.packageName = app.getPackageName();
        p.name = ParentalProvider.class.getName();
        p.authority = ParentalClient.AUTHORITY;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = p.packageName;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(p);
        ShadowContentResolver.registerProviderInternal(ParentalClient.AUTHORITY, Robolectric.setupContentProvider(ParentalProvider.class, ParentalClient.AUTHORITY));
        ComponentName main = new ComponentName(FILMS, FILMS + ".Main");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(main);
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(main, f);
    }

    private static Button last(View v) {
        if (v instanceof Button b) return b;
        Button found = null;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) if (last(g.getChildAt(i)) instanceof Button b) found = b;
        return found;
    }

    /** What the button of the only app starts. */
    private Intent press() {
        Activity home = Robolectric.buildActivity(Activity.class).setup().get();
        last(new SafeModeView(home, () -> { })).performClick();
        return shadowOf(app).getNextStartedActivity();
    }

    @Test
    public void anAppOfTheListAsksForThePassword() {
        assertThat(press().getComponent().getPackageName()).isEqualTo(FILMS);
        assertThat(ParentalClient.setPin(app, "UDLR")).isTrue();
        assertThat(ParentalClient.set(app, ParentalSettings.CHILD, ParentalSettings.ON)).isTrue();
        Intent asked = press();
        assertThat(asked.getComponent().getClassName()).isEqualTo(PinActivity.class.getName());
        assertThat(asked.getParcelableExtra("then", Intent.class).getComponent().getPackageName()).isEqualTo(FILMS);
    }
}
