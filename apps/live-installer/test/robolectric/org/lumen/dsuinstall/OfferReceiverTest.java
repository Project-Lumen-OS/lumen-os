// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.SystemProperties;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The entry of the installer on the home screen is there in a try alone, and an installed system starts the app for it once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class OfferReceiverTest {
    private final Application app = RuntimeEnvironment.getApplication();

    private void boot(String running, String allowed) {
        SystemProperties.set("ro.gsid.image_running", running);
        SystemProperties.set("ro.lumen.dsu_install", allowed);
        new OfferReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
    }

    private int entry() { return app.getPackageManager().getComponentEnabledSetting(new ComponentName(app, "org.lumen.dsuinstall.Offer")); }
    private int receiver() { return app.getPackageManager().getComponentEnabledSetting(new ComponentName(app, OfferReceiver.class)); }

    @Test public void aTryOffersTheInstallAtEveryBoot() {
        boot("1", "");
        assertThat(entry()).isEqualTo(COMPONENT_ENABLED_STATE_ENABLED);
        assertThat(receiver()).isEqualTo(COMPONENT_ENABLED_STATE_DEFAULT);
        boot("1", "0");
        assertThat(entry()).isEqualTo(COMPONENT_ENABLED_STATE_DISABLED);
        assertThat(receiver()).isEqualTo(COMPONENT_ENABLED_STATE_DEFAULT);
    }

    @Test public void anInstalledSystemIsNotAskedAgain() {
        boot("", "1");
        assertThat(entry()).isEqualTo(COMPONENT_ENABLED_STATE_DISABLED);
        assertThat(receiver()).isEqualTo(COMPONENT_ENABLED_STATE_DISABLED);
    }

    @Test public void anotherBroadcastChangesNothing() {
        new OfferReceiver().onReceive(app, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertThat(entry()).isEqualTo(COMPONENT_ENABLED_STATE_DEFAULT);
    }
}
