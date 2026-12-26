// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** What the stock does with a picture setting, write for write, and what becomes of a write that the service does not take. */
class TvPictureTest {
    private static final int CINEMA = 9, VIVID = 3, BRIGHT = 5, DARK = 6;

    private final FakeTv tv = new FakeTv();
    private final TvPicture picture = tv.picture();

    @Test
    void aSettingIsOneWriteThatIsReadBack() {
        assertThat(picture.set(TvKey.CONTRAST, 61)).isTrue();
        assertThat(tv.writes).containsExactly("CONTRAST 61");
        assertThat(picture.read(TvKey.CONTRAST)).isEqualTo(61);
        assertThat(tv.log).isEmpty();
    }

    @Test
    void aWriteThatIsRefusedOrForgottenOrLostIsNone() {
        tv.refuses = true;
        assertThat(picture.set(TvKey.CONTRAST, 61)).isFalse();
        tv.refuses = false;
        tv.forgets = true;
        assertThat(picture.set(TvKey.CONTRAST, 61)).isFalse();
        tv.dead = true;
        assertThat(picture.set(TvKey.CONTRAST, 61)).isFalse();
        assertThat(picture.read(TvKey.CONTRAST)).isNull();
        assertThat(tv.log).containsExactly("CONTRAST refused", "CONTRAST 61 not kept, it is 50", "CONTRAST not running", "CONTRAST not read: CONTRAST not running").inOrder();
    }

    @Test
    void aNumberThatTheStockNeverSendsIsRefusedBeforeItIsSent() {
        assertThrows(IllegalArgumentException.class, () -> picture.mode(4));
        assertThat(tv.writes).isEmpty();
    }

    /** The service has a motion compensation for each mode, the stock one for all of them. */
    @Test
    void anotherModeKeepsTheMotionCompensation() {
        tv.with(TvKey.MOTION, 2);
        assertThat(picture.mode(CINEMA)).isTrue();
        assertThat(tv.writes).containsExactly("PICTURE_MODE 9", "wait 100", "MOTION 2").inOrder();
        tv.writes.clear();
        assertThat(picture.mode(TvPicture.STANDARD)).isTrue();
        assertWithMessage("it is 2 there already").that(tv.writes).containsExactly("PICTURE_MODE 7", "wait 100").inOrder();
    }

    @Test
    void officeIsForAComputerAndHasNoMotionCompensation() {
        tv.with(TvKey.PICTURE_MODE, TvPicture.OFFICE).with(TvKey.MOTION, 3).with(TvKey.PICTURE_MODE, TvPicture.STANDARD).with(TvKey.MOTION, 2);
        assertThat(picture.mode(TvPicture.OFFICE)).isTrue();
        assertThat(tv.writes).containsExactly("PICTURE_MODE 8", "PC_MODE 1", "wait 100", "MOTION 0").inOrder();
        tv.writes.clear();
        assertThat(picture.mode(TvPicture.STANDARD)).isTrue();
        assertThat(tv.writes).containsExactly("PICTURE_MODE 7", "PC_MODE 0", "wait 100").inOrder();
        assertWithMessage("not the 0 of Office").that(tv.has(TvKey.MOTION)).isEqualTo(2);
    }

    @Test
    void aMotionCompensationThatNobodyKnowsIsNotCarriedOver() {
        tv.with(TvKey.MOTION, 255);
        assertThat(picture.mode(CINEMA)).isTrue();
        assertThat(tv.writes).containsExactly("PICTURE_MODE 9", "wait 100").inOrder();
    }

    @Test
    void aModeThatTheServiceDoesNotTakeEndsThere() {
        tv.forgets = true;
        assertThat(picture.mode(VIVID)).isFalse();
        assertThat(tv.writes).containsExactly("PICTURE_MODE 3");
        tv.forgets = false;
        for (TvKey no : new TvKey[] {TvKey.PICTURE_MODE, TvKey.PC_MODE, TvKey.MOTION}) {
            tv.with(TvKey.PICTURE_MODE, TvPicture.OFFICE).with(TvKey.MOTION, 3).with(TvKey.PICTURE_MODE, TvPicture.STANDARD).with(TvKey.PC_MODE, 0).no = no;
            assertWithMessage("%s", no).that(picture.mode(TvPicture.OFFICE)).isFalse();
            assertThat(tv.log).contains(no + " refused");
        }
        tv.dead = true;
        assertThat(picture.mode(VIVID)).isFalse();
    }

    /** The mode is there, and the motion compensation of the user is not. */
    @Test
    void aMotionCompensationThatIsLostIsSaid() {
        tv.with(TvKey.MOTION, 2).loses = TvKey.MOTION;
        assertThat(picture.mode(CINEMA)).isFalse();
        assertThat(tv.log).containsExactly("MOTION 2 not kept, it is 0");
    }

    @Test
    void aResetIsForTheModeOnScreenAndLeavesTheMotionCompensation() {
        tv.with(TvKey.PICTURE_MODE, CINEMA).with(TvKey.MOTION, 1).with(TvKey.DOLBY_SIZE, 200).with(TvKey.DOLBY_GAIN, 20);
        assertThat(picture.reset()).isTrue();
        assertThat(tv.writes).containsExactly("RESET 9", "DOLBY_SIZE 100", "DOLBY_GAIN 8", "PICTURE_MODE 9", "wait 100").inOrder();
    }

    @Test
    void aResetThatIsNotTakenIsNone() {
        for (TvKey no : new TvKey[] {TvKey.RESET, TvKey.DOLBY_SIZE, TvKey.DOLBY_GAIN, TvKey.PICTURE_MODE}) {
            tv.no = no;
            assertWithMessage("%s", no).that(picture.reset()).isFalse();
            assertThat(tv.log).contains(no + " refused");
        }
        tv.no = null;
        tv.dead = true;
        assertThat(picture.reset()).isFalse();
    }

    @Test
    void theScreenForDolbyVisionIsAPair() {
        assertThat(picture.screen(120, 11)).isTrue();
        assertThat(tv.writes).containsExactly("DOLBY_SIZE 120", "DOLBY_GAIN 11").inOrder();
        tv.no = TvKey.DOLBY_SIZE;
        assertThat(picture.screen(130, 12)).isFalse();
        assertWithMessage("the stock sends the second one all the same").that(tv.has(TvKey.DOLBY_GAIN)).isEqualTo(12);
        tv.no = TvKey.DOLBY_GAIN;
        assertThat(picture.screen(130, 13)).isFalse();
    }

    @Test
    void dolbyVisionHasFourModesOfItsOwn() {
        for (int mode = 0; mode < 20; mode++) assertWithMessage("%s", mode).that(TvPicture.dolby(mode)).isEqualTo(mode == BRIGHT || mode == DARK || mode == 13 || mode == 14);
    }
}
