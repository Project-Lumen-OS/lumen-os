// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Device;
import org.lumen.projector.battery.Battery;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** What Lumen Home hears of the Play 6: its battery as it was read last. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Play6DeviceStateTest {
    private static final Uri BATTERY = Uri.parse("content://org.lumen.projector.device/battery");

    private final Application app = RuntimeEnvironment.getApplication();
    private DeviceStateProvider provider;

    @Before public void aPlay6() {
        ReflectionHelpers.setStaticField(Device.class, "sPlay6", true);
        read(null);
        provider = Robolectric.setupContentProvider(DeviceStateProvider.class, "org.lumen.projector.device");
    }

    @After public void nothingIsRead() {
        ReflectionHelpers.setStaticField(Battery.class, "sApp", null);
        read(null);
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

    @Test public void theBatteryAsItWasReadLast() {
        read(state(64, true, false, true));
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getInt("level")).isEqualTo(64);
        for (String yes : new String[] {"present", "adapter", "charging", "eco"}) assertThat(b.getBoolean(yes)).isTrue();
        assertThat(b.getBoolean("full", true)).isFalse();
    }

    @Test public void aFullBatteryDoesNotCharge() {
        read(state(100, true, true, false));
        Bundle b = provider.call("battery", null, null);
        assertThat(b.getBoolean("full")).isTrue();
        assertThat(b.getBoolean("charging", true)).isFalse();
    }

    /** The first level, then one that is the same, then another one. */
    @Test public void homeHearsOfEveryChangeOnce() {
        int[] heard = {0};
        app.getContentResolver().registerContentObserver(BATTERY, false, new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override public void onChange(boolean self) { heard[0]++; }
        });
        ReflectionHelpers.setStaticField(Battery.class, "sApp", app);
        for (int level : new int[] {64, 64, 63}) {
            ReflectionHelpers.callStaticMethod(Battery.class, "commit", ClassParameter.from(Battery.State.class, state(level, false, false, false)));
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertThat(heard[0]).isEqualTo(2);
    }

    @Test public void anythingElseHasNoAnswer() { assertThat(provider.call("reboot", null, null)).isNull(); }
}
