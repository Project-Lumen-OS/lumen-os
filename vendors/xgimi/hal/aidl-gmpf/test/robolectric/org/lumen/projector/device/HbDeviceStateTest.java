// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import static com.google.common.truth.Truth.assertThat;

import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.AidlFeatures;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** What Lumen Home hears of a projector of the Z9X HB line: no battery, and the tiles whose page its menu does not have. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class HbDeviceStateTest {
    private DeviceStateProvider provider;

    @Before public void provider() { provider = Robolectric.setupContentProvider(DeviceStateProvider.class, "org.lumen.projector.device"); }

    @After public void theStockSwitchesAgain() {
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByFile", false);
    }

    @Test public void itHasNoBattery() {
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getBoolean("present", true)).isFalse();
        assertThat(b.getInt("level")).isEqualTo(-1);
        try (Cursor c = provider.query(Uri.parse("content://org.lumen.projector.device/battery"), null, null, null, null)) {
            assertThat(c.moveToFirst()).isTrue();
            assertThat(c.getInt(c.getColumnIndexOrThrow("present"))).isEqualTo(0);
        }
    }

    @Test public void homeHidesTheTilesOfWhatTheStockSwitchesOff() {
        assertThat(provider.call("caps", null, null).getStringArray("unsupported")).isEmpty();
        ReflectionHelpers.setField(AidlFeatures.F.EYE_PROTECTION, "offByFile", true);
        assertThat(provider.call("caps", null, null).getStringArray("unsupported")).asList().containsExactly("section:eye");
        ReflectionHelpers.setField(AidlFeatures.F.GAME_MODE, "offByFile", true);
        assertThat(provider.call("caps", null, null).getStringArray("unsupported")).asList().containsExactly("section:eye", "section:hdmi");
    }

    @Test public void anythingElseHasNoAnswer() {
        assertThat(provider.call("reboot", null, null)).isNull();
        assertThat(provider.query(Uri.parse("content://org.lumen.projector.device/serial"), null, null, null, null)).isNull();
    }
}
