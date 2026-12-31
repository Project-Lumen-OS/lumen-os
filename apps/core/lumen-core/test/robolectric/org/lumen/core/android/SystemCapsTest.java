// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** What the capability system asks Android for. The fault: a projector with little memory is measured by the limit of one with much. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class SystemCapsTest {
    @Test public void appsAreClosedAtTheLimitOfThisProjector() {
        Application app = RuntimeEnvironment.getApplication();
        assertThat(new SystemCaps(app).closesAppsAt()).isEqualTo(7);
        shadowOf(app.getSystemService(ActivityManager.class)).setIsLowRamDevice(true);
        assertWithMessage("little memory").that(new SystemCaps(app).closesAppsAt()).isEqualTo(20);
        ShadowSystemProperties.override("ro.lmk.psi_partial_stall_ms", "150");
        assertWithMessage("the image says it").that(new SystemCaps(app).closesAppsAt()).isEqualTo(15);
    }
}
