// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Device;
import org.lumen.projector.battery.Battery;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** What Lumen Home hears of the Play 6: its battery as it was read last, and the tiles that this unit cannot offer. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Play6DeviceStateTest {
    private static final Uri BATTERY = Uri.parse("content://org.lumen.projector.device/battery");

    private final Application app = RuntimeEnvironment.getApplication();
    private DeviceStateProvider provider;

    @Before public void aPlay6() {
        ReflectionHelpers.setStaticField(Device.class, "sPlay6", true);
        ReflectionHelpers.setStaticField(DeviceStateProvider.class, "sNotified", null);
        read(null);
        provider = Robolectric.setupContentProvider(DeviceStateProvider.class, "org.lumen.projector.device");
    }

    /** The state that the battery module agreed on. */
    private static void read(Battery.State state) { ReflectionHelpers.setStaticField(Battery.class, "sStable", state); }

    private static Battery.State state(Integer level, boolean adapter, boolean full, boolean eco) {
        return ReflectionHelpers.callConstructor(Battery.State.class, ClassParameter.from(Integer.class, level),
                ClassParameter.from(int.class, level == null ? -1 : level), ClassParameter.from(Boolean.class, adapter), ClassParameter.from(Boolean.class, full),
                ClassParameter.from(Integer.class, null), ClassParameter.from(Integer.class, null), ClassParameter.from(Boolean.class, eco));
    }

    @Test public void beforeTheFirstReadThereIsNoBatteryToShow() {
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getBoolean("present", true)).isFalse();
        assertThat(b.getInt("level")).isEqualTo(-1);
        assertThat(b.getBoolean("charging", true)).isFalse();
    }

    @Test public void theBatteryIsToldInBothWays() {
        read(state(64, true, false, true));
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getInt("level")).isEqualTo(64);
        for (String yes : new String[] {"present", "adapter", "charging", "eco"}) assertThat(b.getBoolean(yes)).isTrue();
        assertThat(b.getBoolean("full", true)).isFalse();
        try (Cursor c = provider.query(BATTERY, null, null, null, null)) {
            assertThat(c.getColumnNames()).asList().containsExactly("level", "adapter", "charging", "full", "present", "eco").inOrder();
            assertThat(c.moveToFirst()).isTrue();
            int[] row = new int[c.getColumnCount()];
            for (int i = 0; i < row.length; i++) row[i] = c.getInt(i);
            assertThat(row).isEqualTo(new int[] {64, 1, 1, 0, 1, 1});
        }
    }

    @Test public void aFullBatteryDoesNotCharge() {
        read(state(100, true, true, false));
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getBoolean("full")).isTrue();
        assertThat(b.getBoolean("charging", true)).isFalse();
    }

    @Test public void observersHearOfAChangeOnce() {
        int[] heard = {0};
        app.getContentResolver().registerContentObserver(BATTERY, false, new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override public void onChange(boolean self) { heard[0]++; }
        });
        read(state(64, false, false, false));
        DeviceStateProvider.batteryRead(app);
        DeviceStateProvider.batteryRead(app);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(heard[0]).isEqualTo(1);
        read(state(63, false, false, false));
        DeviceStateProvider.batteryRead(app);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(heard[0]).isEqualTo(2);
    }

    @Test public void homeHidesTheTilesThatThisUnitCannotOffer() {
        assertThat(unsupported()).asList().containsExactly("section:eye", "miracast");
        ProviderInfo receiver = new ProviderInfo();
        receiver.packageName = receiver.authority = "org.lumen.miracast";
        receiver.name = "org.lumen.miracast.StateProvider";
        shadowOf(app.getPackageManager()).addOrUpdateProvider(receiver);
        ShadowSystemProperties.override("sys.lumen.nui_fifo", "ready");
        assertThat(unsupported()).isEmpty();
    }

    private String[] unsupported() { return provider.call("caps", null, null).getStringArray("unsupported"); }
}
