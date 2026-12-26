// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** "Free up memory" and "Close all" must not take away the keyboard, a remote control app with an accessibility service, or the screensaver. */
@RunWith(RobolectricTestRunner.class)
public final class ServingAppsTest {
    private final Context c = RuntimeEnvironment.getApplication();

    private void set(String key, String value) { Settings.Secure.putString(c.getContentResolver(), key, value); }

    @Test public void everyoneWhoServesBySetting() {
        assertThat(ServingApps.packages(c)).isEmpty();
        set("default_input_method", "org.keyboard/.Ime");
        set("enabled_input_methods", "org.keyboard/.Ime;12;-34:org.second/.Ime");
        set("enabled_accessibility_services", "org.mapper/org.mapper.Service:org.reader/.Service");
        set("enabled_notification_listeners", "org.listener/.L");
        set("screensaver_components", "org.lumen.home/.sky.SkyDreamService,org.photos/.Dream");
        set("voice_recognition_service", "org.speech/.R");
        set("voice_interaction_service", "");
        set("assistant", "org.assistant");
        assertThat(ServingApps.packages(c)).containsExactly("org.keyboard", "org.second", "org.mapper", "org.reader", "org.listener", "org.lumen.home",
                "org.photos", "org.speech", "org.assistant");
    }
}
