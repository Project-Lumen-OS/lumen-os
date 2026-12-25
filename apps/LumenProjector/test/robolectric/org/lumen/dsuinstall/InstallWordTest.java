// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * Lumen Installer says that it writes, and two other apps leave their keys alone then: Lumen Home and the projector app. They are three
 * packages and share no class, so the property and its word stand in each of them.
 */
@RunWith(RobolectricTestRunner.class)
public final class InstallWordTest {
    @After public void nothingIsInstalled() { says("", ""); }

    private static void says(String trial, String state) {
        ShadowSystemProperties.override("ro.gsid.image_running", trial);
        ShadowSystemProperties.override(InstallLock.STATE_PROP, state);
    }

    private static void both(boolean quiet) {
        assertWithMessage("the projector app").that(org.lumen.projector.sys.InstallGuard.active()).isEqualTo(quiet);
        assertWithMessage("Lumen Home").that(org.lumen.home.InstallGuard.active()).isEqualTo(quiet);
    }

    @Test public void bothAppsHearTheWordOfTheInstaller() {
        assertThat(InstallLock.writing("1", InstallLock.WRITING)).isTrue();
        says("1", InstallLock.WRITING);
        both(true);
        says("1", InstallLock.DONE);
        both(false);
        says("", InstallLock.WRITING);
        assertThat(InstallLock.writing("", InstallLock.WRITING)).isFalse();
        both(false);
    }
}
