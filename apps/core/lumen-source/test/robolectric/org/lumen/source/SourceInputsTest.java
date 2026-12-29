// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.FakeInputs;
import org.lumen.testkit.FakePorts;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The port of an input is the one that Android names, whatever number the vendor gave the device behind it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeInputs.Builder.class)
public final class SourceInputsTest {
    private final Application app = RuntimeEnvironment.getApplication();

    private SourceInputs read(int[]... devices) throws Exception {
        new FakeInputs(app, devices).offer(hw -> FakeInputs.input(app, hw), List.of(2));
        return SourceInputs.read(app);
    }

    @Test public void theDevicesOfJmgo() throws Exception {
        SourceInputs s = read(new int[][] {{5, 1}, {6, 2}});
        assertThat(s.ids).isEqualTo(Map.of(1, FakePorts.id(5), 2, FakePorts.id(6)));
        assertThat(s.connected).containsExactly(2);
    }

    @Test public void theDevicesOfXgimi() throws Exception {
        SourceInputs s = read(new int[][] {{1, 1}, {2, 2}, {3, 3}});
        assertThat(s.ids).isEqualTo(Map.of(1, FakePorts.id(1), 2, FakePorts.id(2), 3, FakePorts.id(3)));
        assertThat(s.connected).containsExactly(2);
    }
}
