// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** When the light of a JMGO follows a wake: a second later, and only beside a display that is surely on. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class DlpLightTest {
    private static final String LIGHT = "put 205 1";

    private final FakeShark shark = new FakeShark();
    private final DlpLight light = new DlpLight(RuntimeEnvironment.getApplication(), new DlpPower(shark, shark, m -> { }, false));
    private boolean on = true;

    private List<String> after(long ms) {
        AppProcess.run(ms, 100);
        List<String> out = List.copyOf(shark.calls);
        shark.calls.clear();
        return out;
    }

    private void slept() {
        light.onScreenOff();
        assertThat(after(100)).contains("put 205 0");
    }

    @Test public void theLightComesASecondAfterTheWake() {
        slept();
        light.onScreenOn(() -> on);
        assertThat(after(900)).isEmpty();
        assertThat(after(300)).contains(LIGHT);
    }

    @Test public void aDisplayThatIsNotOnGetsNoLight() {
        slept();
        on = false;
        light.onScreenOn(() -> on);
        assertThat(after(5_000)).isEmpty();
        on = true;
        assertThat(after(1_100)).contains(LIGHT);
    }

    /** The vendor's service starts again just then: the projector stayed dark until the next sleep. */
    @Test public void aVendorThatDoesNotAnswerIsAskedAgain() {
        slept();
        shark.dead = true;
        light.onScreenOn(() -> on);
        assertThat(after(3_500)).contains(LIGHT);
        shark.dead = false;
        assertThat(after(1_100)).contains(LIGHT);
        assertThat(after(5_000)).isEmpty();
    }

    @Test public void aSleepEndsTheTries() {
        slept();
        shark.dead = true;
        light.onScreenOn(() -> on);
        after(3_500);
        light.onScreenOff();
        shark.dead = false;
        assertThat(after(5_000)).doesNotContain(LIGHT);
    }

    @Test public void aSleepEndsTheWait() {
        slept();
        on = false;
        light.onScreenOn(() -> on);
        after(2_000);
        light.onScreenOff();
        on = true;
        assertThat(after(5_000)).isEmpty();
        light.onScreenOn(() -> on);
        assertThat(after(1_100)).contains(LIGHT);
    }
}
