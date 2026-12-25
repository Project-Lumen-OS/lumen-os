// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayDeque;

import org.junit.jupiter.api.Test;

/** A page that reads when it is drawn is drawn again by its own read, and must not read for that drawing. */
public final class RepaintGateTest {
    private final RepaintGate gate = new RepaintGate();
    private final ArrayDeque<Runnable> answers = new ArrayDeque<>();
    private int reads;

    private void draw() {
        if (gate.quiet()) return;
        reads++;
        answers.add(() -> gate.repaint(this::draw));
    }

    @Test
    void aPageReadsOncePerShowing() {
        for (int shown = 1; shown <= 2; shown++) {
            draw();
            for (int i = 0; i < 100 && !answers.isEmpty(); i++) answers.poll().run();
            assertThat(answers).isEmpty();
            assertThat(reads).isEqualTo(shown);
        }
    }

    @Test
    void theGateOpensAgainAfterEveryDrawing() {
        boolean[] quiet = new boolean[2];
        gate.repaint(() -> {
            gate.repaint(() -> quiet[0] = gate.quiet());
            quiet[1] = gate.quiet();
        });
        assertThat(quiet).isEqualTo(new boolean[] {true, true});
        assertThat(gate.quiet()).isFalse();
        assertThrows(IllegalStateException.class, () -> gate.repaint(() -> { throw new IllegalStateException(); }));
        assertThat(gate.quiet()).isFalse();
    }
}
