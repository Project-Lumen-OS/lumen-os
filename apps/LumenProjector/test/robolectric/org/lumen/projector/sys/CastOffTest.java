// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Google's Cast receiver, which senders list and cannot use here. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class CastOffTest {
    private static final String CAST = "com.google.android.apps.mediashell";

    /** The Google add-on may come long after the first boot, and a user who wants the receiver keeps it. */
    @Test
    public void itIsSwitchedOffOnceAndStaysAsTheUserWants() {
        Application app = RuntimeEnvironment.getApplication();
        PackageManager pm = app.getPackageManager();
        CastOff.install(app);
        PackageInfo p = new PackageInfo();
        p.packageName = CAST;
        shadowOf(pm).installPackage(p);
        CastOff.install(app);
        assertThat(pm.getApplicationEnabledSetting(CAST)).isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER);
        pm.setApplicationEnabledSetting(CAST, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0);
        CastOff.install(app);
        assertThat(pm.getApplicationEnabledSetting(CAST)).isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
    }
}
