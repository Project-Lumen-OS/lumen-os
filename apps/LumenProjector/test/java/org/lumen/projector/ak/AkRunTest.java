// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** An auto keystone whose screen the user has hidden: which events of the vendor are dropped, and when the projector is free again. */
final class AkRunTest {
    private static final long T = 50_000;
    private final AkRun run = new AkRun();

    private boolean step(int type, long at) { return run.drops(type, true, at); }

    @Test
    void aRunThatIsShownIsNotDropped() {
        for (int type : new int[] {106, 107, 109, 113, 114, 118}) assertWithMessage("" + type).that(step(type, T)).isFalse();
        assertThat(run.inFlight(T)).isFalse();
    }

    @Test
    void theRestOfAHiddenRunIsDropped() {
        step(107, T);
        run.hiddenByUser(T + 3_000);
        assertThat(step(109, T + 4_000)).isTrue();
        assertThat(step(113, T + 9_000)).isTrue();
        assertThat(run.inFlight(T + 17_000)).isTrue();
        assertWithMessage("a vendor that is stuck frees the projector").that(run.inFlight(T + 17_001)).isFalse();
        assertWithMessage("its last step").that(step(114, T + 10_000)).isTrue();
        assertThat(run.inFlight(T + 10_001)).isFalse();
    }

    /** the result card is shown also for a run whose screen the user hid */
    @Test
    void itsResultIsNotDropped() {
        for (int end : new int[] {105, 110}) {
            run.hiddenByUser(T);
            assertThat(run.drops(end, false, T + 1_000)).isFalse();
            assertThat(run.hidden()).isFalse();
        }
    }

    @Test
    void anotherRunIsShownAgain() {
        run.hiddenByUser(T);
        assertThat(step(106, T + 500)).isFalse();
        assertThat(step(107, T + 1_000)).isFalse();
        run.hiddenByUser(T + 2_000);
        assertWithMessage("8 s of silence belong to the same run").that(step(107, T + 10_000)).isTrue();
        assertWithMessage("more is another run").that(step(107, T + 18_001)).isFalse();
    }

    /** events that are no steps of this screen neither end the run nor keep it alive */
    @Test
    void otherEventsSayNothing() {
        run.hiddenByUser(T);
        assertThat(run.drops(120, false, T + 7_000)).isFalse();
        assertThat(run.hidden()).isTrue();
        assertThat(run.inFlight(T + 8_001)).isFalse();
    }
}
