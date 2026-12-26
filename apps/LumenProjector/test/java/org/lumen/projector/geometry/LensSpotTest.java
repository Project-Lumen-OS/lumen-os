// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.LensSpot.Motion;

/** The position of the lens as the stock shift page reads it, and an answer that makes no sense is no position. */
public final class LensSpotTest {
    private static final int DESK = 0, CEILING = 1, REAR_DESK = 2, REAR_CEILING = 3;

    private static LensSpot at(String horizontal, String vertical, int putMode) {
        return LensSpot.of(horizontal, vertical, putMode, Motion.RESTS);
    }

    @Test
    public void theSidesDependOnHowTheProjectorStands() {
        assertThat(at("0.5,0", "0,0", DESK).x).isEqualTo(-0.5f);
        assertThat(at("0.5,0", "0,0", CEILING).x).isEqualTo(0.5f);
        assertThat(at("0,0.25", "0,0", REAR_DESK).x).isEqualTo(0.25f);
        assertThat(at("0,0", "1,0", DESK).atTop()).isTrue();
        assertThat(at("0,0", "0,1", DESK).atBottom()).isTrue();
        assertThat(at("0,0", "1,0", REAR_CEILING).atBottom()).isTrue();
        assertThat(at("0,0", "0,1", REAR_CEILING).atTop()).isTrue();
        assertThat(at("-0.3,0", "0,0", DESK).x).isEqualTo(-0.3f);        // the stock takes the absolute value
    }

    @Test
    public void theEndsBeginAtNinetyNinePercent() {
        assertThat(at("0,1", "0,0", DESK).atRight()).isTrue();
        assertThat(at("1,0", "0,0", DESK).atLeft()).isTrue();
        assertThat(at("0,0.98", "0,0", DESK).atEnd()).isFalse();
        assertThat(at("0,1.6", "0,0", DESK).x).isEqualTo(1f);
        assertThat(at("0,0", "0,0", DESK).atEnd()).isFalse();
        assertThat(at("0,0.99", "0,0", DESK).atRight()).isTrue();
        assertThat(at("0.99,0", "0,0", DESK).atLeft()).isTrue();
        assertThat(at("0,0", "0.99,0", DESK).atTop()).isTrue();
        assertThat(at("0,0", "0,0.99", DESK).atBottom()).isTrue();
    }

    /** Taken for the centre, or a percent for the end, it would show a lens where it is not. */
    @Test
    public void anAnswerThatIsNoPositionIsUnknown() {
        for (String bad : new String[] {null, "", "1", "a,b", "1,2,3", "NaN,0", "Infinity,0", " , ", "0,2", "0,37", "100,0"}) {
            for (LensSpot s : new LensSpot[] {at(bad, "0,0", DESK), at("0,0", bad, DESK)}) {
                assertThat(s.known()).isFalse();
                assertThat(s.atEnd()).isFalse();
                assertThat(s.motion).isEqualTo(Motion.RESTS);          // that one it did answer
            }
        }
        assertThat(at("0,0", "0,0", DESK).known()).isTrue();
    }

    @Test
    public void oneMovingAxisMovesTheLensAndASilentOneLeavesItOpen() {
        assertThat(LensSpot.motion(false, true)).isEqualTo(Motion.MOVES);
        assertThat(LensSpot.motion(null, true)).isEqualTo(Motion.MOVES);
        assertThat(LensSpot.motion(false, false)).isEqualTo(Motion.RESTS);
        assertThat(LensSpot.motion(false, null)).isEqualTo(Motion.UNKNOWN);
        assertThat(at("0,0", "0,0", DESK).moves()).isFalse();
        assertThat(LensSpot.UNKNOWN.moves()).isFalse();
        assertThat(LensSpot.UNKNOWN.with(Motion.MOVES).moves()).isTrue();
    }

    @Test
    public void unknownPlacesAreTheSamePlace() {
        assertThat(LensSpot.UNKNOWN.samePlace(at(null, null, DESK))).isTrue();
        assertThat(LensSpot.UNKNOWN.samePlace(at("0,0", "0,0", DESK))).isFalse();
        assertThat(at("0,0.5", "0,0", DESK).samePlace(at("0,0.5", "0,0", DESK).with(Motion.MOVES))).isTrue();
    }
}
