// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** The power-on source of an older image goes to its HDMI app once, and a choice made there wins. */
public class BootSourceHandoverTest {
    static final class Hdmi implements BootSourceHandover.Hdmi {
        Integer value;
        boolean takes = true, keeps = true;
        final List<Integer> writes = new ArrayList<>();

        Hdmi(Integer value) {
            this.value = value;
        }

        @Override public Integer get() {
            return value;
        }

        @Override public boolean set(int port) {
            writes.add(port);
            if (takes && keeps) value = port;
            return takes;
        }
    }

    @Test
    public void theOldPortGoesOverHome() {
        for (int port : new int[] {1, 2}) {
            Hdmi h = new Hdmi(0);
            assertThat(BootSourceHandover.move(port, h)).isTrue();
            assertThat(h.value).isEqualTo(port);
        }
    }

    @Test
    public void aPortChosenInTheHdmiAppStays() {
        Hdmi h = new Hdmi(1);
        assertThat(BootSourceHandover.move(2, h)).isTrue();
        assertThat(h.value).isEqualTo(1);
        assertThat(h.writes).isEmpty();
    }

    @Test
    public void homeAndNonsenseBringNothing() {
        for (int old : new int[] {0, 3, -1}) {
            Hdmi h = new Hdmi(0);
            assertThat(BootSourceHandover.move(old, h)).isFalse();
            assertThat(h.writes).isEmpty();
        }
    }

    @Test
    public void whoeverDoesNotAnswerIsAskedAgainNextTime() {
        Hdmi silent = new Hdmi(null);
        assertThat(BootSourceHandover.move(1, silent)).isFalse();
        assertThat(silent.writes).isEmpty();
        Hdmi refuses = new Hdmi(0);
        refuses.takes = false;
        assertThat(BootSourceHandover.move(1, refuses)).isFalse();
        Hdmi forgets = new Hdmi(0);
        forgets.keeps = false;
        assertThat(BootSourceHandover.move(1, forgets)).isFalse();
    }
}
