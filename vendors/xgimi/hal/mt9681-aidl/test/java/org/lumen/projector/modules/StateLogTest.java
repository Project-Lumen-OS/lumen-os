// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What a problem report reads of the light and the dynamic black: every change while there are few, and the newest one when there are many. */
public final class StateLogTest {
    private long time;
    private final List<String> lines = new ArrayList<>();
    private final StateLog log = new StateLog(() -> time, lines::add);

    @Test
    void aChangeIsOneLine() {
        for (String s : new String[] {"HDR", "HDR", "free", "free", "HDR"}) log.is(s);
        log.look();
        assertThat(lines).containsExactly("HDR", "free", "HDR").inOrder();
    }

    /** A module that switches at every cut of a film fills no log. */
    @Test
    void whatChangesTooOftenIsCounted() {
        for (int i = 0; i < 10; i++, time += 1_000) log.is("state " + i);
        assertThat(lines).hasSize(StateLog.LINES);
        assertThat(lines.get(5)).isEqualTo("state 5");
        time = StateLog.SPAN_MS - 1;
        log.look();
        assertThat(lines).hasSize(StateLog.LINES);
        time = StateLog.SPAN_MS;                                                   // the first line is a minute old
        log.look();
        log.look();
        assertThat(lines).hasSize(StateLog.LINES + 1);
        assertThat(lines.get(6)).isEqualTo("state 9 [3 changes before it left out]");
    }

    @Test
    void whatHappensTwiceIsTwoLines() {
        log.happened("off again");
        log.happened("off again");
        assertThat(lines).containsExactly("off again", "off again");
    }
}
