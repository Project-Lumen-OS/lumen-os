// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;

/** A lens shift step of the network API says what became of it: done, at the end, or not done. */
public final class LensStepsTest {
    private static final String LEFT = "shiftMove[" + Hal.SHIFT_LEFT + "]";

    private final MovingVendor vendor = new MovingVendor();
    private final Zoom zoom = new Zoom(vendor.hal);
    private final DirectLens steps = new DirectLens(vendor.hal, zoom, new LensOpen(vendor.hal, zoom), new LensHold(vendor.hal), ms -> { });

    @Test
    public void aStepThatRanToItsStopIsDone() {
        assertThat(steps.shift(LensSteps.LEFT, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(vendor.sent.stream().filter(LEFT::equals).count()).isEqualTo(2);
        assertThat(vendor.sent.get(vendor.sent.size() - 1)).isEqualTo("pushPullScreenState[0]");
    }

    @Test
    public void atTheEndNothingMovesAndThePageCloses() {
        vendor.horizontal = "1,0";
        Result r = steps.shift(LensSteps.LEFT, 2);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(vendor.sent).doesNotContain(LEFT);
        assertThat(vendor.sent.get(vendor.sent.size() - 1)).isEqualTo("pushPullScreenState[0]");
        assertThat(steps.shift(LensSteps.RIGHT, 1).kind).isEqualTo(ResultKind.DONE);
    }

    @Test
    public void aVendorThatSaysNoAndDoesNotMoveIsAFailure() {
        vendor.refused.add(LEFT);
        assertThat(steps.shift(LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        vendor.movesH = true;                                           // it said no, but the lens moves
        assertThat(steps.shift(LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.DONE);
    }
}
