// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The guard over the heat turns the light off for good, and who waits for that is told after it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class DlpLightEndTest {
    private final FakeShark shark = new FakeShark();
    private final DlpLight light = new DlpLight(RuntimeEnvironment.getApplication(), new DlpPower(shark, shark, m -> { }));

    @Test public void theLightIsOffBeforeTheProjectorIsAskedTo() {
        List<String> then = new ArrayList<>();
        shark.deadGet = true;
        light.end(() -> then.addAll(shark.calls));
        light.turnOn(() -> { });
        AppProcess.run(5_000, 100);
        assertThat(then).containsAtLeast("put 205 0", "put 208 0").inOrder();
        assertThat(shark.calls).doesNotContain("put 205 1");
    }
}
