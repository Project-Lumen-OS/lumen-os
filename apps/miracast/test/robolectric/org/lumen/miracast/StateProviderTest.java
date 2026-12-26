// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.miracast.core.WfdQuality;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;

/** What the quick menu, Lumen Home and Lumen AirPlay read and change over the provider, and who may not. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class StateProviderTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private StateProvider provider;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        provider = Robolectric.setupContentProvider(StateProvider.class, "org.lumen.miracast");
    }

    private void allowed() { shadowOf(app).grantPermissions("org.lumen.miracast.permission.CONTROL"); }

    @Test
    public void anAppWithoutThePermissionGetsNothing() {
        assertThrows(SecurityException.class, () -> provider.call("state", null, null));
        assertThrows(SecurityException.class, () -> provider.call("set_enabled", "0", null));
        assertThat(Prefs.enabled(app)).isTrue();
    }

    @Test
    public void aSwitchIsSavedAndReadBack() {
        allowed();
        assertThat(provider.call("state", null, null).getBoolean("enabled")).isTrue();
        Bundle off = provider.call("set_enabled", "0", null);
        assertThat(off.getBoolean("enabled")).isFalse();
        assertThat(off.getString("code")).isEqualTo("OFF");
        assertThat(off.getString("status")).isEqualTo("status_off");
        assertThat(shadowOf(app).getNextStoppedService()).isNotNull();
        assertThat(provider.call("set_ask", "0", null).getBoolean("ask")).isFalse();
        assertThat(provider.call("set_quality", "1", null).getString("quality")).isEqualTo("quality_1080_30");
        assertThat(Prefs.quality(app)).isEqualTo(WfdQuality.P1080_30);
    }

    @Test
    public void aCallThatNobodyUnderstandsChangesNothing() {
        allowed();
        assertThat(provider.call("set_enabled", "off", null)).isNull();
        assertThat(provider.call("set_ask", null, null)).isNull();
        assertThat(provider.call("hold_discovery", "-5", null)).isNull();
        assertThat(provider.call("erase", "1", null)).isNull();
        assertThat(Prefs.enabled(app) && Prefs.ask(app)).isTrue();
    }

    /** Phones list it beside the one of AirPlay. */
    @Test
    public void aProjectorWithoutANameIsCalledByItsModel() {
        ShadowBuild.setModel("JMGO N5S Ultra Max");
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "");
        assertThat(Prefs.name(app)).isEqualTo("JMGO N5S Ultra Max");
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "Living room");
        assertThat(Prefs.name(app)).isEqualTo("Living room");
    }

    /** The old way in of the quick panel and of Home. */
    @Test
    public void theBroadcastIsTheSameSwitch() {
        new BootReceiver().onReceive(app, new Intent("org.lumen.miracast.action.SET_ENABLED").putExtra("enabled", false));
        assertThat(Prefs.enabled(app)).isFalse();
        assertThat(shadowOf(app).getNextStoppedService()).isNotNull();
    }
}
