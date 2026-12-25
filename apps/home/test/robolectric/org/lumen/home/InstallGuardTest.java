// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.view.KeyEvent;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * InstallGuard (Lumen Home): while the Lumen OS installer writes its final install (a trial, state "installing"), Home
 * takes no key and hands the screen back to the installer, at most once per BACK_GAP_MS; every other state leaves
 * Home alone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class InstallGuardTest {
    @Test
    public void whileTheInstallerWrites() {
        assertWithMessage("a trial in the writing state").that(InstallGuard.writing("1", "installing")).isTrue();
        for (String st : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe",
                "Installing", "installing ", null})
            assertWithMessage("state '" + st + "': Home as usual").that(InstallGuard.writing("1", st)).isFalse();
        for (String run : new String[] {"", "0", "true", "11", null})
            assertWithMessage("ro.gsid.image_running '" + run + "': Home as usual").that(InstallGuard.writing(run, "installing")).isFalse();
        Map<String, String> p = new HashMap<>();
        p.put("ro.gsid.image_running", "1");
        p.put("sys.lumen.dsu.state", "installing");
        assertWithMessage("reads ro.gsid.image_running and sys.lumen.dsu.state").that(InstallGuard.writing(k -> p.getOrDefault(k, ""))).isTrue();
        p.put("sys.lumen.dsu.state", "done");
        assertWithMessage("the end read from sys.lumen.dsu.state").that(!InstallGuard.writing(k -> p.getOrDefault(k, ""))).isTrue();
        p.put("sys.lumen.dsu.state", "installing");
        p.put("ro.gsid.image_running", "0");
        assertWithMessage("the trial read from ro.gsid.image_running").that(!InstallGuard.writing(k -> p.getOrDefault(k, ""))).isTrue();
        assertWithMessage("unreadable properties: Home as usual").that(InstallGuard.writing(k -> null)).isFalse();
    }

    @Test
    public void oneHandBackAtATime() {
        long g = InstallGuard.BACK_GAP_MS;
        assertWithMessage("hand-back gap " + g + " ms").that(g >= 300 && g <= 3000).isTrue();
        assertWithMessage("the first hand-back goes at once (also at uptime 0)").that(InstallGuard.mayHandBack(0, -1)).isTrue();
        assertWithMessage("the first hand-back goes at once").that(InstallGuard.mayHandBack(123_456, -1)).isTrue();
        assertWithMessage("never twice at once (a key's DOWN and UP, onResume)").that(InstallGuard.mayHandBack(10_000, 10_000)).isFalse();
        assertWithMessage("never twice within the gap").that(InstallGuard.mayHandBack(10_000 + g - 1, 10_000)).isFalse();
        assertWithMessage("again after the gap (Home came back again)").that(InstallGuard.mayHandBack(10_000 + g, 10_000)).isTrue();
    }

    /** No key opens an app or a page of Home meanwhile, however often it is pressed. */
    @Test
    public void everyKeyLeadsBackToTheInstaller() {
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        ShadowSystemProperties.override("sys.lumen.dsu.state", "installing");
        HomeActivity home = Robolectric.buildActivity(HomeActivity.class).get();
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_LEFT}) {
            for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
                assertWithMessage("key %s", key).that(home.dispatchKeyEvent(new KeyEvent(action, key))).isTrue();
        }
        Intent back = shadowOf(home).getNextStartedActivity();
        assertThat(back.getPackage()).isEqualTo("org.lumen.dsuinstall");
        assertThat(back.getAction()).isEqualTo("org.lumen.dsuinstall.action.INSTALL");
        assertWithMessage("once, not for every key").that(shadowOf(home).getNextStartedActivity()).isNull();
    }
}
