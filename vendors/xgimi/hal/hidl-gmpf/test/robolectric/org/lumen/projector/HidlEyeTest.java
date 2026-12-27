// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.eye.EyeGuard;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The eye protection of the Z9X, of an RS 20 of each build of its vendor, and of the T10. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlEyeTest extends EyeEvenings {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static List<Object[]> models() { return List.of(new Object[] {"g0082"}, new Object[] {"g0063"}, new Object[] {"g0088"}, new Object[] {"g0070"}); }

    public HidlEyeTest(String model) { super(new HidlFamily(), model); }

    @Override public String calls() { return "1(14|15|47|48|51|52)\\(.*"; }

    @Override public String light() { return "148(1)"; }

    @Override public String off() { return "152(0)"; }

    @Override public String isOn() { return "151"; }

    /** Else nobody would give its light back, if the app died too. */
    @Test public void aVendorThatStartsAgainUnderTheMaskGetsItsWatchdogBack() {
        event(500, "");
        run(500);
        assertThat(EyeGuard.isActive()).isTrue();
        order();
        die();
        settle();
        Vendor.up = true;
        run(2_000);
        assertThat(order()).contains("115(NativeUIWatch, 1, 3000)");
        event(601, "");
        run(500);
        assertThat(order()).contains("115(NativeUIWatch, 0, 3000)");
    }
}
