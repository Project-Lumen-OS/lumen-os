// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.geometry.LensSpot.Motion;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.parts.zoom.LensFollow.State;

/** The picture of the lens shows what the vendor answers, for as long as the lens moves, whoever moved it. */
public final class LensFollowTest {
    private final MovingVendor vendor = new MovingVendor();
    private final LensHold lens = new LensHold(vendor.hal);
    private final LensFollow follow = new LensFollow(vendor.hal);

    @BeforeEach
    public void thePageOpens() {
        follow.open();
        follow.read();
        assertThat(follow.again(false)).isFalse();
    }

    @Test
    public void aLensAtRestIsReadOnce() {
        assertThat(follow.state(lens)).isEqualTo(State.RESTS);
    }

    /** The key is up and the stop went out, but the lens runs on. */
    @Test
    public void aCoastingLensIsFollowedToItsRest() {
        follow.begin(LensFollow.AFTER_A_STOP);
        vendor.movesH = true;
        vendor.horizontal = "0,0.2";
        assertThat(follow.read().x).isEqualTo(0.2f);
        assertThat(follow.state(lens)).isEqualTo(State.MOVES);
        vendor.horizontal = "0,0.3";
        assertThat(follow.read().x).isEqualTo(0.3f);
        assertThat(follow.again(false)).isTrue();
        vendor.movesH = false;
        assertThat(follow.read().motion).isEqualTo(Motion.RESTS);
        assertThat(follow.again(false)).isFalse();
    }

    /** 97 has no known caller in the stock: a changed position is proof enough. */
    @Test
    public void aLensMovesWhenItsPositionChangesWhateverTheVendorSays() {
        vendor.movesH = null;
        follow.begin(LensFollow.AFTER_A_STOP);
        vendor.vertical = "0.4,0";
        assertThat(follow.read().moves()).isTrue();
        assertThat(follow.read().motion).isEqualTo(Motion.UNKNOWN);
        assertThat(follow.again(false)).isFalse();
    }

    /** The reset puts back other values first, the lens starts late. */
    @Test
    public void theWayHomeAfterAResetIsShown() {
        vendor.horizontal = "0,0.8";
        follow.open();
        follow.read();
        follow.begin(LensFollow.AFTER_A_RESET);
        for (int i = 0; i < 4; i++) follow.read();
        assertThat(follow.again(false)).isTrue();
        vendor.movesH = true;
        vendor.horizontal = "0,0.4";
        follow.read();
        vendor.movesH = false;
        vendor.horizontal = "0,0";
        assertThat(follow.read().x).isEqualTo(0f);
        while (follow.again(false)) follow.read();
        assertThat(follow.state(lens)).isEqualTo(State.RESTS);
    }

    @Test
    public void aVendorThatAlwaysSaysMovingIsNotBelievedForEver() {
        vendor.movesH = true;
        follow.begin(LensFollow.AFTER_A_STOP);
        int reads = 0;
        do {
            follow.read();
            reads++;
        } while (follow.again(false));
        assertThat(reads).isAtMost(LensFollow.STILL);
        assertThat(follow.state(lens)).isEqualTo(State.RESTS);
    }

    @Test
    public void whereItStoodWhenThePageWasClosedIsNoMove() {
        vendor.horizontal = "0,0.5";
        follow.open();
        assertThat(follow.read().moves()).isFalse();
    }

    /** The reads that a reset asked for are over with its page. */
    @Test
    public void aPageThatOpensAgainReadsALensAtRestOnce() {
        follow.begin(LensFollow.AFTER_A_RESET);
        follow.read();
        thePageOpens();
    }

    /** The vendor said no and the lens went all the same: where it stands now is no refusal. */
    @Test
    public void aLensThatWentInSpiteOfTheNoIsNotRefused() throws Exception {
        vendor.refused.add("shiftMove[" + ZoomHal.SHIFT_RIGHT + "]");
        follow.begin(0);
        lens.press(Way.RIGHT);
        vendor.horizontal = "0,0.5";
        follow.read();
        follow.read();
        assertThat(follow.state(lens)).isEqualTo(State.RESTS);
    }

    @Test
    public void unknownRefusedAndAtTheEndAreNotTheSame() throws Exception {
        vendor.horizontal = null;
        LensSpot nowhere = follow.read();
        assertThat(nowhere.known()).isFalse();
        assertThat(follow.state(lens)).isEqualTo(State.UNKNOWN);

        vendor.horizontal = "0,0";
        vendor.refused.add("shiftMove[" + ZoomHal.SHIFT_RIGHT + "]");
        follow.open();
        follow.read();
        follow.begin(0);
        lens.press(Way.RIGHT);
        follow.read();
        assertThat(follow.again(true)).isTrue();                       // the key is held
        assertThat(follow.state(lens)).isEqualTo(State.REFUSED);

        vendor.horizontal = "0,1";                                     // it said no and moved all the same
        follow.read();
        assertThat(follow.state(lens)).isEqualTo(State.MOVES);
        follow.read();
        assertThat(follow.state(lens)).isEqualTo(State.AT_END);

        follow.begin(0);
        lens.press(Way.RIGHT);                                         // refused because it is there already
        follow.read();
        assertThat(follow.state(lens)).isEqualTo(State.AT_END);
    }
}
