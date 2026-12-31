// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The end of the guard over the heat: lasers that were too hot do not come on again while Android shuts down. */
class DlpEndTest {
    private static final String LIGHT = "put 205 1", ACTUATOR = "put 208 1";

    private final FakeShark hal = new FakeShark();
    private final DlpPower power = hal.power();

    @Test
    void theLightGoesOffAndThenTheActuator() {
        power.end();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("the end: light off");
    }

    /** "Turn off screen" would light it again, for a picture that is not off. */
    @Test
    void aReadThatFailsLeavesItOff() {
        hal.deadGet = true;
        power.end();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aLightThatStaysOnIsAskedThreeTimes() {
        for (int i = 0; i < 3; i++) hal.getAnswers.add(1);
        power.end();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 205 0", "get 205", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).contains("the end: light still on after 3 tries");
    }

    /** A wake or an end of "Turn off screen" that is still under way. */
    @Test
    void nobodyLightsItAnyMore() {
        power.end();
        power.lightOn();
        hal.getAnswers.add(1);
        power.dark();
        assertThat(hal.calls).containsNoneOf(LIGHT, ACTUATOR);
    }

    /** Android slept before it was off: a projector that wakes must not stay dark. */
    @Test
    void theNextWakeLights() {
        power.end();
        power.wake();
        power.lightOn();
        assertThat(hal.calls).contains(ACTUATOR);
        hal.getAnswers.add(1);
        power.dark();
        assertThat(hal.calls).contains(LIGHT);
    }
}
