// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The log of a problem report says each change of the protection, and is not filled by the look of every second. */
final class LogPaceTest {
    private final LogPace pace = new LogPace();
    private final List<Long> lines = new ArrayList<>();

    private void look(ArmState kind, String why, long now) {
        if (pace.should(LogPace.key(kind, why), now)) lines.add(now);
    }

    @Test
    void aChangeIsALineAndTheSameOneIsOnceInAMinute() {
        for (int s = 0; s < 125; s++) look(ArmState.ARMED, "33 -> 2, hd_server2 pid 812 up " + (12 + s) + " s", 100_000 + s * 1_000L);
        assertThat(lines).containsExactly(100_000L, 160_000L, 220_000L).inOrder();
        lines.clear();
        look(ArmState.ARMED, "33 -> 2, hd_server2 pid 900 up 12 s", 225_000);
        look(ArmState.PENDING, "33 -> 2, hd_server2 pid 900 up 13 s", 226_000);
        look(ArmState.NOT_ARMED, null, 227_000);
        look(ArmState.NOT_ARMED, null, 228_000);
        look(ArmState.NOT_ARMED, null, 286_999);
        look(ArmState.NOT_ARMED, null, 287_000);
        assertThat(lines).containsExactly(225_000L, 226_000L, 227_000L, 287_000L).inOrder();
    }
}
