// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.aipq.FormatIris.CHECK_MS;
import static org.lumen.aipq.FormatIris.NEVER;
import static org.lumen.aipq.FormatIris.PREVIEW_MS;
import static org.lumen.aipq.FormatIris.SDR_STAYS_MS;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.aipq.FormatIris.Group;

/** Separate iris for SDR and HDR. The iris is a motor, so the test counts every move of it. */
final class FormatIrisTest {
    private static final int SDR = 0, HDR10 = 1, DOLBY = 2, HLG = 4, HDR10_PLUS = 5, F2 = 20, F4 = 40, F5_5 = 55, F7 = 70, DYNAMIC = 0, STRANGE = 33;

    private final Kept kept = new Kept();
    private FormatIris option = new FormatIris(kept);
    private long clock = 1_000_000;

    /** The projector: what is on screen, where the iris stands, and what was asked and sent. */
    private int screen = SDR, stands = F4, asked;
    private boolean mute, silent, stuck, lost, held, closed;
    private final List<Integer> sent = new ArrayList<>();
    private final FormatIris.Iris iris = new FormatIris.Iris() {
        @Override public int hdrType() {
            asked++;
            if (mute) throw new IllegalStateException("no answer");
            return screen;
        }

        @Override public int stop() {
            asked++;
            if (silent) throw new IllegalStateException("no answer");
            return stands;
        }

        @Override public int send(int stop) {
            sent.add(stop);
            if (lost) throw new IllegalStateException("lost");
            if (!stuck) stands = stop;
            return stands;
        }

        @Override public boolean known(int stop) { return stop != STRANGE; }

        @Override public boolean held(int stop) { return held; }

        @Override public boolean closed() { return closed; }
    };

    private long look() throws Exception { return option.look(iris, clock); }

    /** The looks that are due, one after the other, for {@code ms}. */
    private void time(long ms) throws Exception {
        long end = clock + ms;
        for (long next = look(); next != NEVER && clock + next <= end; next = look()) clock += next;
        clock = end;
    }

    /** A picture that stays, so no preview. */
    private void film(int type) throws Exception {
        screen = type;
        time(2 * PREVIEW_MS);
    }

    private void moved(Integer... stops) {
        assertThat(sent).containsExactlyElementsIn(stops).inOrder();
        sent.clear();
    }

    /** The option is on, with {@code sdr} for SDR and {@code hdr} for HDR, and SDR is on screen. */
    private void on(int sdr, int hdr) throws Exception {
        assertThat(option.option(iris, true)).isTrue();
        film(HDR10);
        option.pick(iris, hdr);
        film(SDR);
        option.pick(iris, sdr);
        sent.clear();
    }

    // ------------------------------------------------------------------ the switch
    @Test
    void offIsTheStock() throws Exception {
        for (FormatIris o : new FormatIris[] {option, new FormatIris(null)}) {
            option = o;
            assertThat(o.on()).isFalse();
            film(HDR10);
            o.placed(iris, F7);
            assertWithMessage("nobody is asked").that(asked).isEqualTo(0);
            assertThat(o.pick(iris, F7)).isEqualTo(F7);
            assertThat(o.waits()).isFalse();
            assertThat(asked).isEqualTo(0);
            moved(F7);
        }
        assertThat(kept.values).isEmpty();
        assertWithMessage("no place to keep it").that(option.option(iris, true)).isFalse();
    }

    @Test
    void switchingItOnOrOffMovesNothing() throws Exception {
        assertThat(option.option(iris, true)).isTrue();
        assertThat(option.on()).isTrue();
        for (Group g : Group.values()) assertThat(option.stop(g)).isEqualTo(F4);
        for (int type : new int[] {SDR, HDR10, SDR, DOLBY}) film(type);
        option.pick(iris, F7);
        sent.clear();
        assertThat(option.option(iris, false)).isTrue();
        assertThat(option.on()).isFalse();
        film(SDR);
        moved();
        assertThat(stands).isEqualTo(F7);
        option.option(iris, true);
        assertWithMessage("on again begins with the iris of now").that(option.stop(Group.SDR)).isEqualTo(F7);
    }

    /** Off and on again in the pause after a film: the iris of that film is the one of both now, and it has nowhere to go. */
    @Test
    void onAgainWaitsForNothing() throws Exception {
        on(F2, F7);
        film(HDR10);
        screen = SDR;
        look();
        option.option(iris, false);
        option.option(iris, true);
        assertThat(option.waits()).isFalse();
        film(SDR);
        moved(F7);
    }

    /** The network can say on to a switch that is on. */
    @Test
    void onTwiceForgetsNothing() throws Exception {
        on(F2, F7);
        assertThat(option.option(iris, true)).isTrue();
        assertThat(option.stop(Group.HDR)).isEqualTo(F7);
    }

    @Test
    void itStaysOffWhenTheProjectorOrTheDiskSaysNothing() throws Exception {
        mute = true;
        assertThat(option.option(iris, true)).isFalse();
        mute = false;
        screen = -1;
        assertThat(option.option(iris, true)).isFalse();
        screen = SDR;
        stands = STRANGE;
        assertThat(option.option(iris, true)).isFalse();
        stands = F4;
        silent = true;
        assertThrows(IllegalStateException.class, () -> option.option(iris, true));
        silent = false;
        for (String key : new String[] {Group.SDR.key, Group.HDR.key, FormatIris.OPTION}) {
            kept.refuses = key;
            assertWithMessage(key).that(option.option(iris, true)).isFalse();
            assertThat(option.on()).isFalse();
        }
        kept.refuses = null;
        assertThat(option.option(iris, true)).isTrue();
    }

    // ------------------------------------------------------------------ the two stops
    @Test
    void eachGroupComesBackWithItsOwnStop() throws Exception {
        on(F2, F7);
        for (int type : new int[] {HDR10, DOLBY, HLG, HDR10_PLUS}) {
            film(type);
            moved(F7);
            film(SDR);
            moved(F2);
        }
        film(HDR10);
        sent.clear();
        for (int type : new int[] {HDR10_PLUS, DOLBY, HLG}) film(type);
        moved();
        assertThat(option.waits()).isFalse();
    }

    /** The number of the dynamic iris is 0. */
    @Test
    void theDynamicIrisIsAStopToo() throws Exception {
        on(DYNAMIC, F7);
        film(HDR10);
        film(SDR);
        moved(F7, DYNAMIC);
    }

    @Test
    void whatThePictureIsCalled() {
        assertThat(Group.of(-1)).isNull();
        assertThat(Group.of(SDR)).isEqualTo(Group.SDR);
        for (int type = 1; type < 8; type++) assertThat(Group.of(type)).isEqualTo(Group.HDR);
        assertThat(Group.SDR.other()).isEqualTo(Group.HDR);
        assertThat(Group.HDR.other()).isEqualTo(Group.SDR);
    }

    @Test
    void aPickThatTheVendorDidNotTakeIsNotKept() throws Exception {
        on(F2, F7);
        stuck = true;
        assertThat(option.pick(iris, F4)).isEqualTo(F2);
        assertThat(option.stop(Group.SDR)).isEqualTo(F2);
        stuck = false;
        mute = true;
        assertThat(option.pick(iris, F4)).isEqualTo(F4);
        for (Group g : Group.values()) assertWithMessage("nobody knows whose it is").that(option.stop(g)).isNotEqualTo(F4);
        mute = false;
        kept.refuses = Group.SDR.key;
        option.pick(iris, F5_5);
        assertWithMessage("a full disk").that(option.stop(Group.SDR)).isEqualTo(F2);
    }

    @Test
    void aStoredLensPositionBringsTheStopOfThePictureOnScreen() throws Exception {
        on(F2, F7);
        stands = F5_5;
        option.placed(iris, F5_5);
        film(HDR10);
        moved(F7);
        stands = F4;
        option.placed(iris, null);
        film(SDR);
        film(HDR10);
        moved(F5_5, F4);
        stands = STRANGE;
        option.placed(iris, STRANGE);
        assertThat(option.stop(Group.HDR)).isEqualTo(F4);
    }

    /** A picture mode can force a stop, and then the iris does not stand where the position wants it. */
    @Test
    void aStopThatThePositionDidNotBringIsNotTheOneOfTheUser() throws Exception {
        on(F7, F5_5);
        stands = F2;
        closed = true;
        option.placed(iris, F7);
        option.placed(iris, null);
        assertThat(option.stop(Group.SDR)).isEqualTo(F7);
        option.placed(iris, F2);
        assertWithMessage("this one was saved so").that(option.stop(Group.SDR)).isEqualTo(F2);
    }

    /** In the pause after a film its iris still stands. Only a position that is known to have the same one brings it. */
    @Test
    void aPositionInThePauseAfterAFilmDoesNotTakeTheIrisOfTheFilm() throws Exception {
        on(F2, F7);
        film(HDR10);
        screen = SDR;
        option.placed(iris, null);
        assertWithMessage("before the first look").that(option.stop(Group.SDR)).isEqualTo(F2);
        look();
        option.placed(iris, null);
        assertThat(option.stop(Group.SDR)).isEqualTo(F2);
        mute = true;
        option.placed(iris, null);
        mute = false;
        assertThat(option.waits()).isTrue();
        stands = F4;
        option.placed(iris, null);
        assertThat(option.stop(Group.SDR)).isEqualTo(F4);
        assertThat(option.waits()).isFalse();
        stands = F7;
        option.placed(iris, null);
        assertWithMessage("nothing was due").that(option.stop(Group.SDR)).isEqualTo(F7);
        on(F2, F7);
        film(HDR10);
        screen = SDR;
        look();
        option.placed(iris, F7);
        assertThat(option.stop(Group.SDR)).isEqualTo(F7);
    }

    // ------------------------------------------------------------------ when it moves
    @Test
    void sdrHasToStayBeforeTheMotorRuns() throws Exception {
        on(F2, F7);
        screen = HDR10;
        assertThat(look()).isEqualTo(CHECK_MS);
        moved(F7);
        assertThat(option.waits()).isTrue();
        clock += CHECK_MS;
        assertThat(look()).isEqualTo(NEVER);
        assertThat(option.waits()).isFalse();
        screen = SDR;
        assertThat(look()).isEqualTo(SDR_STAYS_MS);
        assertThat(option.waits()).isTrue();
        clock += SDR_STAYS_MS - 1;
        assertThat(look()).isEqualTo(1);
        moved();
        clock++;
        assertThat(look()).isEqualTo(CHECK_MS);
        moved(F2);
    }

    /** The page of an app between two films. */
    @Test
    void aShortPauseBetweenTwoFilmsMovesNothing() throws Exception {
        on(F2, F7);
        film(HDR10);
        sent.clear();
        for (int pause = 0; pause < 5; pause++) {
            screen = SDR;
            time(SDR_STAYS_MS - 1);
            screen = DOLBY;
            time(1_000);
            assertThat(option.waits()).isFalse();
        }
        moved();
        film(SDR);
        moved(F2);
    }

    /** The page of an app whose tiles play in HDR while the user looks through it. */
    @Test
    void previewsInHdrMoveItThereAndBackOnce() throws Exception {
        on(F2, F7);
        for (int preview = 0; preview < 5; preview++) {
            screen = HDR10;
            time(5_000);
            screen = SDR;
            time(20_000);
        }
        moved(F7, F2);
        screen = HDR10;
        assertWithMessage("the film that was chosen then").that(look()).isEqualTo(PREVIEW_MS);
        clock += PREVIEW_MS - 1;
        assertThat(look()).isEqualTo(1);
        moved();
        clock++;
        assertThat(look()).isEqualTo(CHECK_MS);
        film(SDR);
        screen = HDR10;
        assertWithMessage("it was no preview, so the next film waits for nothing").that(look()).isEqualTo(CHECK_MS);
        moved(F7, F2, F7);
    }

    /** What counts is how long the last picture in HDR was, and not the pauses. */
    @Test
    void whatAPreviewIs() throws Exception {
        for (long length : new long[] {PREVIEW_MS - 1, PREVIEW_MS}) {
            for (long pause : new long[] {SDR_STAYS_MS + CHECK_MS, 10 * PREVIEW_MS}) {
                on(F2, F7);
                film(HDR10);
                film(SDR);
                screen = HDR10;
                time(length);
                screen = SDR;
                time(pause);
                screen = HDR10;
                assertWithMessage(length + ", " + pause).that(look()).isEqualTo(length < PREVIEW_MS ? PREVIEW_MS : CHECK_MS);
                film(HDR10);
                option.option(iris, false);
            }
        }
    }

    /** A picture mode of a film can force a stop of its own. The iris of the user is due again behind it, though that of the film never came. */
    @Test
    void anIrisThatTheVendorMovedMeanwhileComesBack() throws Exception {
        on(F5_5, F7);
        held = true;
        screen = HDR10;
        look();
        stands = F2;
        film(HDR10);
        moved();
        held = false;
        screen = SDR;
        assertThat(look()).isEqualTo(SDR_STAYS_MS);
        film(SDR);
        moved(F5_5);
    }

    /** The user cannot move the iris there, so that of HDR may not come, and may not stay. */
    @Test
    void whereTheRowIsClosedOnlyTheIrisOfSdrComes() throws Exception {
        on(F2, F7);
        closed = true;
        film(HDR10);
        moved();
        assertThat(option.waits()).isTrue();
        closed = false;
        film(HDR10);
        moved(F7);
        closed = true;
        film(SDR);
        moved(F2);
    }

    @Test
    void theUserIsFasterThanThePause() throws Exception {
        on(F2, F7);
        film(HDR10);
        screen = SDR;
        time(5_000);
        option.pick(iris, F4);
        assertThat(option.waits()).isFalse();
        time(2 * SDR_STAYS_MS);
        moved(F7, F4);
        assertThat(option.stop(Group.HDR)).isEqualTo(F7);
    }

    @Test
    void anIrisThatStandsThereAlreadyIsNotSent() throws Exception {
        on(F2, F7);
        stands = F7;
        film(HDR10);
        moved();
    }

    /** What a page, a game or 3D has kept from moving goes when that is over, and SDR has not to wait anew. */
    @Test
    void whatIsHeldWaits() throws Exception {
        on(F2, F7);
        film(HDR10);
        moved(F7);
        held = true;
        film(SDR);
        moved();
        assertThat(option.waits()).isTrue();
        assertThat(look()).isEqualTo(NEVER);
        held = false;
        assertThat(look()).isEqualTo(CHECK_MS);
        moved(F2);
        stands = F7;                                                       // and the vendor takes it back while it is held again
        held = true;
        clock += CHECK_MS;
        assertThat(look()).isEqualTo(NEVER);
        assertThat(option.waits()).isTrue();
        held = false;
        time(SDR_STAYS_MS);
        moved(F2);
    }

    /** After a start of the app nobody knows which of the two stands. */
    @Test
    void theFirstLookOfTheAppComparesTheIris() throws Exception {
        on(F2, F7);
        stands = F7;                                                       // the power went in a film
        option = new FormatIris(kept);
        assertThat(look()).isEqualTo(SDR_STAYS_MS);
        film(SDR);
        moved(F2);
        option = new FormatIris(kept);
        film(SDR);
        moved();
        option = new FormatIris(kept);
        screen = HDR10;
        assertThat(look()).isEqualTo(CHECK_MS);
        moved(F7);
    }

    // ------------------------------------------------------------------ a vendor that does not do it
    @Test
    void aStopThatIsRefusedGoesOutTwiceAndNoMore() throws Exception {
        on(F2, F7);
        stuck = true;
        film(HDR10);
        moved(F7, F7);
        for (int event = 0; event < 5; event++) film(HDR10);
        moved();
        assertThat(option.waits()).isFalse();
        assertWithMessage("the stop of the user stays").that(option.stop(Group.HDR)).isEqualTo(F7);
        film(SDR);
        assertWithMessage("it never left").that(sent).isEmpty();
        stuck = false;
        film(HDR10);
        moved(F7);
    }

    /** A pause in SDR that is too short for the motor makes no new film of it. */
    @Test
    void aRefusedStopIsNotSentAgainAfterAShortPause() throws Exception {
        on(F2, F7);
        stuck = true;
        film(HDR10);
        moved(F7, F7);
        for (int pause = 0; pause < 3; pause++) {
            screen = SDR;
            time(5_000);
            film(HDR10);
            assertThat(option.waits()).isFalse();
        }
        screen = SDR;
        time(SDR_STAYS_MS - 1);
        film(HDR10);
        moved();
        screen = SDR;
        time(SDR_STAYS_MS);
        film(HDR10);
        assertWithMessage("another film").that(sent).containsExactly(F7, F7);
    }

    @Test
    void aStopThatIsTakenBackGoesOutOnceMore() throws Exception {
        on(F2, F7);
        screen = HDR10;
        look();
        stands = F2;
        clock += CHECK_MS;
        assertThat(look()).isEqualTo(CHECK_MS);
        moved(F7, F7);
        stands = F2;
        film(HDR10);
        moved();
    }

    @Test
    void aCallThatGetsLostGoesOutOnceMore() throws Exception {
        on(F2, F7);
        lost = true;
        screen = HDR10;
        assertThrows(IllegalStateException.class, this::look);
        assertThat(option.waits()).isTrue();
        assertThrows(IllegalStateException.class, this::look);
        assertThat(look()).isEqualTo(NEVER);
        moved(F7, F7);
        lost = false;
        film(SDR);
        moved();
    }

    /** The film ends before anybody has seen whether its stop stands. */
    @Test
    void aFilmThatEndsAtOnceLeavesTheIrisOfSdr() throws Exception {
        on(F2, F7);
        screen = HDR10;
        look();
        moved(F7);
        stuck = true;
        film(SDR);
        assertWithMessage("the two tries of SDR are its own").that(sent).containsExactly(F2, F2);
    }

    /** Whoever looks hears of it, and looks again. */
    @Test
    void aPictureThatWasNotReadMovesNothing() throws Exception {
        on(F2, F7);
        screen = -1;
        assertThrows(IllegalStateException.class, this::look);
        mute = true;
        assertThrows(IllegalStateException.class, this::look);
        mute = false;
        screen = HDR10;
        silent = true;
        assertThrows(IllegalStateException.class, this::look);
        moved();
        silent = false;
        film(HDR10);
        moved(F7);
    }
}
