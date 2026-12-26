// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/** The app itself lowers the light, for its screensaver, beside the modules that do. */
final class LightOfTheAppTest {
    private final LightGovernorTest.Hal hal = new LightGovernorTest.Hal();
    private final LightGovernorTest.Marks marks = new LightGovernorTest.Marks();
    private final long[] now = {1000};
    private final CoreEvents events = new CoreEvents();
    private final LightGovernor g = new LightGovernor(hal, LightGovernorTest.LIM, marks, () -> now[0], events);
    private final Object app = new Object();

    private Map<String, Object> module(int permille) throws Exception { return g.call("dim", Map.of(CoreProtocol.KEY_PERMILLE, permille), LightGovernorTest.A); }

    @Test void downAndBackWithTheMarkBeforeTheWrite() throws Exception {
        assertThat(g.lower(app, 200)).isTrue();
        assertThat(hal.calls).containsExactly("user", "dim 200").inOrder();
        assertThat(marks.owed(LightGovernor.DIM)).isTrue();
        assertThat(g.shown()).isEqualTo(200);
        g.handBack(app);
        assertThat(hal.calls).containsExactly("user", "dim 200", "back").inOrder();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
        g.handBack(app);
        assertThat(hal.calls).hasSize(3);
    }

    /** A module has to say every second or so that it is still there. A screensaver runs for hours. */
    @Test void itIsHeldForHours() throws Exception {
        g.lower(app, 200);
        now[0] += 4 * 3_600_000L;
        g.tick();
        assertThat(hal.calls).containsExactly("user", "dim 200").inOrder();
        assertThat(g.heldDim()).isTrue();
    }

    @Test void neverUpAndNotWithoutKnowingTheUsersLight() throws Exception {
        hal.user = 200;
        assertThat(g.lower(app, 200)).isFalse();
        hal.user = -1;
        assertThat(new LightGovernor(hal, LightGovernorTest.LIM, marks, () -> now[0], events).lower(app, 200)).isFalse();
        assertThat(hal.calls).containsExactly("user", "user");
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
    }

    @Test void theFloorOfTheModelHolds() throws Exception {
        LightGovernor floor = new LightGovernor(hal, new LightGovernor.Limits(150, 1000, 80, 40, 1500, 2000), marks, () -> now[0], events);
        assertThat(floor.lower(app, 100)).isTrue();
        assertThat(hal.calls).containsExactly("user", "dim 150").inOrder();
    }

    @Test void aModuleLosesItsHoldAndWaits() throws Exception {
        module(100);
        long before = events.seq();
        assertThat(g.lower(app, 200)).isTrue();
        assertThat(events.seq()).isEqualTo(before + 1);
        now[0] += 1000;
        assertThat(module(50).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        g.clientGone(LightGovernorTest.A);
        assertThat(hal.calls).containsExactly("user", "dim 100", "user", "dim 200").inOrder();
        g.handBack(app);
        now[0] += 1000;
        assertThat(module(50).containsKey(CoreProtocol.KEY_BUSY)).isFalse();
    }

    @Test void aSleepParksItForTheWake() throws Exception {
        g.lower(app, 200);
        g.sleep();
        g.handBack(app);
        assertThat(g.lower(app, 100)).isFalse();
        assertThat(hal.calls).containsExactly("user", "dim 200").inOrder();
        g.waking().run();
        assertThat(hal.calls).containsExactly("user", "dim 200", "back").inOrder();
    }

    @Test void aRefusedStepGivesTheUsersLightBack() {
        hal.failDim = true;
        assertThrows(IllegalStateException.class, () -> g.lower(app, 200));
        assertThat(hal.calls).containsExactly("user", "back").inOrder();
        assertThat(g.heldDim()).isFalse();
        assertThat(marks.owed(LightGovernor.DIM)).isFalse();
    }
}
