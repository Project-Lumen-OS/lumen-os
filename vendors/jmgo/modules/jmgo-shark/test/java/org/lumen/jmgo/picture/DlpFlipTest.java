// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.picture;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.lumen.jmgo.power.FakeShark;

/** The calls of a new projection mode against hippo of 1.1.52.6 (DlpDevicePolicy.setProjectionModelDelay, setProjectionModelImpl). */
class DlpFlipTest {
    private final FakeShark hal = new FakeShark();
    private long now = 10_000;
    private final DlpFlip flip = new DlpFlip(hal, ms -> {
        hal.calls.add("wait " + ms);
        now += ms;
    }, () -> now, hal.log::add);

    @Test
    void thePictureStandsStillWhileItIsTurned() {
        hal.getAnswers.add(DlpFlip.FRONT_CEILING);
        assertThat(flip.set(DlpFlip.FRONT_CEILING)).isTrue();
        assertThat(hal.calls).containsExactly("put 204 1", "wait 50", "put 202 2", "put 261 1", "wait 50", "put 204 0", "get 202").inOrder();
        assertThat(hal.log).containsExactly("projection mode 2");
    }

    @Test
    void theLoudspeakersChangeUnderTheCeilingAlone() {
        String[] sides = {"put 261 0", "put 261 0", "put 261 1", "put 261 1"};
        for (int mode = DlpFlip.FRONT; mode <= DlpFlip.REAR_CEILING; mode++) {
            hal.calls.clear();
            hal.getAnswers.add(mode);
            assertThat(flip.set(mode)).isTrue();
            assertThat(hal.calls).containsAtLeast("put 202 " + mode, sides[mode], "put 204 0").inOrder();
        }
    }

    @Test
    void twoTurnsAreHalfASecondApart() {
        flip.set(DlpFlip.FRONT);
        assertThat(hal.calls.get(0)).isEqualTo("put 204 1");
        hal.calls.clear();
        now += 100;
        flip.set(DlpFlip.FRONT);
        // 50 and 50 of the first turn have gone by, and 100
        assertThat(hal.calls.get(0)).isEqualTo("wait 300");
        hal.calls.clear();
        now += 400;
        flip.set(DlpFlip.FRONT);
        assertThat(hal.calls.get(0)).isEqualTo("put 204 1");
    }

    @Test
    void theVeryFirstTurnWaitsForNothing() {
        now = 0;
        flip.set(DlpFlip.FRONT);
        assertThat(hal.calls.get(0)).isEqualTo("put 204 1");
    }

    @Test
    void aFrozenPictureGoesOnWhateverFails() {
        hal.dead = true;
        assertThat(flip.set(DlpFlip.REAR)).isFalse();
        assertThat(hal.calls).containsExactly("put 204 1", "wait 50", "put 202 1", "put 261 0", "wait 50", "put 204 0", "get 202").inOrder();
        assertThat(hal.log).containsExactly("DISPLAY_SET_FREEZE 1: not running", "DISPLAY_SET_FLIP 1: not running", "AMP_SET_CHANNEL_SWITCH 0: not running",
                "DISPLAY_SET_FREEZE 0: not running", "projection mode not read: not running", "projection mode 1 not read back").inOrder();
    }

    @Test
    void aRefusedCallIsSaidAndAModeThatDidNotComeIsNoSuccess() {
        hal.putAnswers.add(0);
        hal.putAnswers.add(-1);
        hal.getAnswers.add(DlpFlip.FRONT);
        assertThat(flip.set(DlpFlip.REAR)).isFalse();
        assertThat(hal.log).containsExactly("DISPLAY_SET_FLIP 1 refused by the vendor", "projection mode 1 not read back").inOrder();
    }

    @Test
    void onlyTheFourModesAreModes() {
        hal.getAnswers.add(3);
        hal.getAnswers.add(4);
        hal.getAnswers.add(-1);
        assertThat(flip.read()).isEqualTo(3);
        assertThat(flip.read()).isNull();
        assertThat(flip.read()).isNull();
        assertThat(flip.read()).isEqualTo(0);
        assertThat(hal.log).containsExactly("projection mode 4 is none of the four", "projection mode -1 is none of the four").inOrder();
        hal.calls.clear();
        assertThat(assertThrows(IllegalArgumentException.class, () -> flip.set(4))).hasMessageThat().isEqualTo("projection mode 4");
        assertThrows(IllegalArgumentException.class, () -> flip.set(-1));
        assertThat(hal.calls).isEmpty();
    }
}
