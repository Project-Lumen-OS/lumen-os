// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The way through the steps, forward and back, while some of them are not there or have nothing to do. */
final class StepPathTest {
    private final Set<Integer> missing = new HashSet<>(), skipping = new HashSet<>(), once = new HashSet<>();
    private final List<Integer> skipped = new ArrayList<>();
    private final StepPath path = new StepPath(5, i -> !missing.contains(i), skipping::contains, i -> !once.contains(i));

    private int next() { return path.next(skipped::add) ? path.at() : -1; }

    private int back() { return path.back() ? path.at() : -1; }

    @Test
    void forwardPassesWhatIsNotThereAndWhatSkipsItself() {
        missing.add(1);
        skipping.add(2);
        assertThat(next()).isEqualTo(0);
        assertThat(next()).isEqualTo(3);
        assertThat(skipped).containsExactly(2);
        assertThat(next()).isEqualTo(4);
        assertThat(next()).isEqualTo(-1);
        assertThat(path.at()).isEqualTo(4);
    }

    @Test
    void backGoesTheWayThatWasSeen() {
        next();
        next();
        next();
        once.add(1);                                       // nothing left to do there
        assertThat(back()).isEqualTo(0);
        assertThat(back()).isEqualTo(-1);
        assertThat(path.at()).isEqualTo(0);
    }

    @Test
    void aStepThatWentAwayIsNotShownAgain() {
        next();
        next();
        next();
        missing.add(1);
        assertThat(back()).isEqualTo(0);
    }

    @Test
    void aJumpReturnsToWhereItCameFrom() {
        next();
        next();
        path.jump(4);
        assertThat(path.at()).isEqualTo(4);
        assertThat(back()).isEqualTo(1);
        assertThat(back()).isEqualTo(0);
    }

    /** after a power cut: the stored step, or the nearest one before it that can be shown now; BACK has the steps before it */
    @Test
    void theWizardGoesOnWhereItWas() {
        missing.add(3);
        skipping.add(1);
        assertThat(path.resume(3)).isTrue();
        assertThat(path.at()).isEqualTo(2);
        assertThat(back()).isEqualTo(0);
        assertThat(new StepPath(5, i -> true, i -> false, i -> true).resume(-1)).isFalse();
        assertThat(new StepPath(5, i -> true, i -> false, i -> true).resume(0)).isFalse();
        assertThat(new StepPath(5, i -> i == 0, i -> false, i -> true).resume(4)).isFalse();
    }
}
