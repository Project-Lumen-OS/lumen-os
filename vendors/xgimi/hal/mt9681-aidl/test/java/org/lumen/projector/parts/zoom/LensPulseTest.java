// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.LensPulse;

/** The focus steps of the network API: short presses, and whatever comes between, the motor does not run on. */
public final class LensPulseTest {
    private final List<Object> did = new ArrayList<>();
    private boolean startIsLost, stopIsLost;
    private int cutAt = -1;
    private final LensPulse.Motor motor = new LensPulse.Motor() {
        @Override public void start() throws IOException { does("start", startIsLost); }

        @Override public void stop() throws IOException { does("stop", stopIsLost); }
    };

    private void does(String what, boolean lost) throws IOException {
        did.add(what);
        if (lost) throw new IOException("lost");
    }

    private int steps(int n) throws Exception {
        did.clear();
        int[] waits = {0};
        return LensPulse.run(motor, n, LensPulse.FOCUS_MS, ms -> {
            if (waits[0]++ == cutAt) throw new InterruptedException();
            did.add(ms);
        });
    }

    /** The step of the stock settings. */
    @Test
    void eachStepRunsAsLongAsThatOfTheStock() throws Exception {
        assertThat(steps(3)).isEqualTo(3);
        assertThat(did).containsExactly("start", 400L, "stop", 150L, "start", 400L, "stop", 150L, "start", 400L, "stop").inOrder();
        assertThat(steps(0)).isEqualTo(0);
        assertThat(did).isEmpty();
    }

    @Test
    void whoeverEndsTheRunStopsTheMotor() throws Exception {
        cutAt = 0;
        assertThat(steps(2)).isEqualTo(0);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(did).containsExactly("start", "stop").inOrder();
        cutAt = 1;
        assertThat(steps(3)).isEqualTo(1);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(did).containsExactly("start", 400L, "stop").inOrder();
    }

    @Test
    void aCallThatGotLostEndsTheRun() {
        startIsLost = true;
        assertThrows(IOException.class, () -> steps(2));
        assertThat(did).containsExactly("start", "stop").inOrder();
        startIsLost = false;
        stopIsLost = true;
        assertThrows(IOException.class, () -> steps(2));
        assertThat(did).containsExactly("start", 400L, "stop").inOrder();
    }
}
