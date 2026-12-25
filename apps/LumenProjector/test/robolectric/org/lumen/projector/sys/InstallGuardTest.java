// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** The keys of the remote are ignored exactly while the final install of Lumen OS writes, and come back at every other word of the installer. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class InstallGuardTest {
    @After public void nothingIsInstalled() { installer("", ""); }

    private static boolean installer(String trial, String state) {
        ShadowSystemProperties.override("ro.gsid.image_running", trial);
        ShadowSystemProperties.override("sys.lumen.dsu.state", state);
        return InstallGuard.active();
    }

    @Test public void aTrialThatInstalls() { assertThat(installer("1", "installing")).isTrue(); }

    @Test public void everyOtherStateGivesTheKeysBack() {
        for (String state : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe", "Installing", "installing "}) {
            assertWithMessage("state " + state).that(installer("1", state)).isFalse();
        }
    }

    /** An installed system, and the stock, cannot install from within. */
    @Test public void outsideATrialNothingIsInstalled() {
        for (String trial : new String[] {"", "0", "true", "11"}) assertWithMessage("trial " + trial).that(installer(trial, "installing")).isFalse();
    }
}
