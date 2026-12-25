// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** A settings screen opens by the first way that some app takes. */
@RunWith(RobolectricTestRunner.class)
public final class SystemPagesTest {
    private final Application app = RuntimeEnvironment.getApplication();

    private void takes(String action) throws Exception {
        ComponentName screen = new ComponentName("com.android.tv.settings", "com.android.tv.settings." + action);
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(screen);
        IntentFilter filter = new IntentFilter("android.settings." + action);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(screen, filter);
    }

    @Test public void theBestWayThatThereIs() throws Exception {
        assertThat(SystemPages.open(app, SettingsPage.BLUETOOTH)).isFalse();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        takes("SETTINGS");
        assertThat(SystemPages.has(app, SettingsPage.BLUETOOTH)).isFalse();
        assertThat(SystemPages.open(app, SettingsPage.BLUETOOTH)).isTrue();
        Intent root = shadowOf(app).getNextStartedActivity();
        assertThat(root.getAction()).isEqualTo("android.settings.SETTINGS");
        assertThat(root.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0);
        takes("SLICE_SETTINGS");
        assertThat(SystemPages.has(app, SettingsPage.BLUETOOTH)).isTrue();
        assertThat(SystemPages.open(app, SettingsPage.BLUETOOTH)).isTrue();
        Intent page = shadowOf(app).getNextStartedActivity();
        assertThat(page.getAction()).isEqualTo("android.settings.SLICE_SETTINGS");
        assertThat(page.getPackage()).isEqualTo("com.android.tv.settings");
        assertThat(page.getStringExtra("slice_uri")).isEqualTo("content://com.android.tv.settings.accessories.sliceprovider/general");
    }
}
