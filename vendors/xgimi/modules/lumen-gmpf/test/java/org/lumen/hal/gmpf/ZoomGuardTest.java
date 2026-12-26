// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The last word before a step of the zoom motor: one place from where the vendor has just said that the lens stands, inside the range that it has just
 * given, within a session that it was told of. The vendor itself drives to whatever number it gets, against the end of the lens too.
 */
public final class ZoomGuardTest {
    private static final int LAST = 10;

    /** A session with the lens at {@code optical} and at no limit position; there is one behind the first step. */
    @BeforeEach
    void aSession() { opened(5, 0); }

    @AfterEach
    void closed() {
        ZoomGuard.sessionClosed();
        ZoomGuard.prepare(false);
    }

    private static void opened(int optical, int limit) {
        ZoomGuard.prepare(true);
        ZoomGuard.clearReads();
        ZoomGuard.sessionOpened();
        ZoomGuard.noteLimitTotal(1);
        ZoomGuard.noteRange(0, LAST);
        stands(optical, limit);
    }

    private static void stands(int optical, int limit) {
        ZoomGuard.noteStep(optical);
        ZoomGuard.noteLimitRead(limit);
    }

    private static boolean goes(Runnable check) {
        try {
            check.run();
            return true;
        } catch (IllegalStateException | IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean optical(int step) { return goes(() -> ZoomGuard.checkOpticalStep("95", step, true)); }

    /** As the clients ask that do not read the limit position. */
    private static boolean loose(int step) { return goes(() -> ZoomGuard.checkOpticalStep("95", step, false)); }

    private static boolean limit(int step) { return goes(() -> ZoomGuard.checkLimitStep("189", step)); }

    // ------------------------------------------------------------------ the steps of the lens
    @Test
    void onlyTheTwoPlacesBesideTheLensAreSteps() {
        List<Integer> good = new ArrayList<>();
        for (int step = -2; step <= LAST + 2; step++) {
            stands(5, 0);
            if (optical(step)) good.add(step);
        }
        assertThat(good).containsExactly(4, 6).inOrder();
        stands(0, 0);
        assertWithMessage("below the first").that(optical(-1)).isFalse();
        assertThat(optical(1)).isTrue();
        stands(LAST, 0);
        assertWithMessage("past the last").that(optical(LAST + 1)).isFalse();
        assertThat(optical(LAST - 1)).isTrue();
    }

    /** The same step twice without a look in between would be two steps to the vendor when the first one got lost or was late. */
    @Test
    void eachStepNeedsANewReading() {
        assertThat(optical(6)).isTrue();
        assertThat(optical(7)).isFalse();
        assertThat(optical(6)).isFalse();
        ZoomGuard.noteStep(6);
        assertThat(optical(7)).isTrue();
        stands(5, 0);
        assertThat(optical(9)).isFalse();
        assertWithMessage("a refused step has used up nothing").that(optical(6)).isTrue();
    }

    @Test
    void withoutASessionOrItsReadingsNothingMoves() {
        ZoomGuard.sessionClosed();
        assertThat(optical(6)).isFalse();
        stands(5, 0);
        ZoomGuard.noteRange(0, LAST);
        ZoomGuard.noteLimitTotal(1);
        ZoomGuard.sessionOpened();
        assertWithMessage("read outside of the session").that(optical(6)).isFalse();
        opened(5, 0);
        ZoomGuard.sessionClosed();
        ZoomGuard.sessionOpened();
        assertWithMessage("read in the session before").that(optical(6)).isFalse();
        opened(5, 0);
        ZoomGuard.prepare(false);
        assertWithMessage("the vendor does not show its preview").that(optical(6)).isFalse();
        ZoomGuard.prepare(true);
        assertWithMessage("its end took the readings along").that(optical(6)).isFalse();
        opened(5, 0);
        ZoomGuard.clearReads();
        ZoomGuard.noteStep(5);
        ZoomGuard.noteLimitRead(0);
        assertWithMessage("no range").that(optical(6)).isFalse();
        ZoomGuard.noteRange(0, LAST);
        assertThat(optical(6)).isTrue();
        opened(5, 0);
        ZoomGuard.noteHome();
        assertWithMessage("the lens has run home since").that(optical(6)).isFalse();
        assertThat(loose(6)).isFalse();
    }

    /** The screen reads first and prepares with the first key. */
    @Test
    void thePreparationKeepsWhatWasRead() {
        ZoomGuard.prepare(true);
        assertThat(optical(6)).isTrue();
    }

    @Test
    void aSessionWithoutThePreparationIsNone() {
        closed();
        ZoomGuard.sessionOpened();
        ZoomGuard.noteRange(0, LAST);
        stands(5, 0);
        assertThat(optical(6)).isFalse();
        ZoomGuard.noteLimitTotal(1);
        stands(0, 0);
        assertThat(limit(-1)).isFalse();
    }

    /** What the vendor says of its range is believed only where a lens can have it. */
    @Test
    void aRangeThatNoLensHasIsNone() {
        for (int[] bad : new int[][] {{-1, LAST}, {5, 5}, {6, 5}, {0, ZoomGuard.MAX_OPTICAL_STEP + 1}}) {
            ZoomGuard.noteRange(bad[0], bad[1]);
            stands(5, 0);
            assertWithMessage(bad[0] + " to " + bad[1]).that(optical(6)).isFalse();
        }
        ZoomGuard.noteRange(0, ZoomGuard.MAX_OPTICAL_STEP);
        stands(ZoomGuard.MAX_OPTICAL_STEP - 1, 0);
        assertThat(optical(ZoomGuard.MAX_OPTICAL_STEP)).isTrue();
        ZoomGuard.noteRange(4, 6);
        stands(4, 0);
        assertThat(optical(3)).isFalse();
        assertThat(optical(5)).isTrue();
        ZoomGuard.noteRange(0, 1);
        stands(0, 0);
        assertThat(optical(1)).isTrue();
        ZoomGuard.noteRange(5, 5);
        stands(4, 0);
        assertWithMessage("a range of one place has no step").that(optical(5)).isFalse();
    }

    // ------------------------------------------------------------------ the positions behind the first step
    /** Out there the lens is held by its limit position, and a step of the zoom would pull against it. */
    @Test
    void noStepOfTheLensFromALimitPosition() {
        stands(0, -1);
        assertThat(optical(1)).isFalse();
        assertThat(loose(1)).isFalse();
        ZoomGuard.clearReads();
        ZoomGuard.noteRange(0, LAST);
        ZoomGuard.noteStep(5);
        assertWithMessage("nobody has looked").that(optical(6)).isFalse();
        assertWithMessage("a client that never looks, and no such position is known").that(loose(6)).isTrue();
        ZoomGuard.noteStep(5);
        ZoomGuard.noteLimitTotal(1);
        assertWithMessage("the same where there is one").that(loose(6)).isFalse();
        ZoomGuard.noteLimitTotal(0);
        assertThat(loose(6)).isTrue();
        stands(5, 0);
        ZoomGuard.noteLimitTotal(1);
        assertThat(loose(6)).isTrue();
    }

    @Test
    void theLimitIsEnteredAndLeftStepByStepAtTheFirstPlaceOfTheLens() {
        ZoomGuard.noteLimitTotal(3);
        for (int from = -3; from <= 0; from++) {
            List<Integer> good = new ArrayList<>(), want = new ArrayList<>();
            for (int step = -6; step <= 2; step++) {
                stands(0, from);
                if (limit(step)) good.add(step);
                if (Math.abs(step - from) == 1 && step >= -3 && step <= 0) want.add(step);
            }
            assertWithMessage("from " + from).that(good).isEqualTo(want);
        }
        stands(1, 0);
        assertWithMessage("the lens is not there yet").that(limit(-1)).isFalse();
    }

    @Test
    void aStepOfTheLimitNeedsBothReadingsAnew() {
        stands(0, 0);
        assertThat(limit(-1)).isTrue();
        ZoomGuard.noteStep(0);
        assertThat(limit(-1)).isFalse();
        stands(0, -1);
        assertThat(limit(0)).isTrue();
        ZoomGuard.noteLimitRead(0);
        assertWithMessage("where the lens itself stands").that(limit(-1)).isFalse();
        ZoomGuard.sessionClosed();
        ZoomGuard.noteLimitTotal(1);
        stands(0, 0);
        assertThat(limit(-1)).isFalse();
        ZoomGuard.sessionOpened();
        assertThat(limit(-1)).isFalse();
    }

    @Test
    void aCountThatNoLensHasIsNone() {
        for (int bad : new int[] {-1, 0, ZoomGuard.MAX_LIMIT_STEPS + 1}) {
            ZoomGuard.noteLimitTotal(bad);
            stands(0, 0);
            assertWithMessage("" + bad).that(limit(-1)).isFalse();
            stands(0, -1);
            assertWithMessage("" + bad).that(limit(0)).isFalse();
        }
        ZoomGuard.noteLimitTotal(ZoomGuard.MAX_LIMIT_STEPS);
        stands(0, -3);
        assertThat(limit(-ZoomGuard.MAX_LIMIT_STEPS)).isTrue();
    }

    /** What goes into the log of a refusal: a bug report has nothing else of it. */
    @Test
    void aRefusalNamesTheCallAndTheReading() {
        stands(0, -1);
        assertThat(assertThrows(IllegalStateException.class, () -> ZoomGuard.checkOpticalStep("95", 1, true))).hasMessageThat().contains("limit read -1, count 1");
        ZoomGuard.noteHome();
        ZoomGuard.noteStep(5);
        assertThat(assertThrows(IllegalStateException.class, () -> ZoomGuard.checkOpticalStep("95", 6, true))).hasMessageThat().contains("limit read none");
        ZoomGuard.noteLimitTotal(0);
        stands(0, -1);
        assertThat(assertThrows(IllegalStateException.class, () -> ZoomGuard.checkOpticalStep("95", 1, true))).hasMessageThat().contains("count 0");
    }
}
