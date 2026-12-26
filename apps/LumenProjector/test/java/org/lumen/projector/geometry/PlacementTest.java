// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** How the projector stands: what the rows show and what each choice changes, from all four put modes. */
public final class PlacementTest {
    /** put mode now, what table and ceiling make of it, the rear switch on and off */
    @ParameterizedTest
    @CsvSource({"0, 0, 1, 2, 0", "1, 0, 1, 3, 1", "2, 2, 3, 2, 0", "3, 2, 3, 3, 1"})
    public void aChoiceKeepsTheOtherHalf(int now, int table, int ceiling, int rearOn, int rearOff) {
        assertThat(Placement.DESK.putMode(now)).isEqualTo(table);
        assertThat(Placement.CEILING.putMode(now)).isEqualTo(ceiling);
        assertThat(Placement.rearPutMode(now, true)).isEqualTo(rearOn);
        assertThat(Placement.rearPutMode(now, false)).isEqualTo(rearOff);
    }

    @ParameterizedTest
    @CsvSource({"0, table, false", "1, ceiling, false", "2, table, true", "3, ceiling, true"})
    public void theRowsShowThePutModeUnlessTheFlipIsAutomatic(int now, String word, boolean rear) {
        assertThat(Placement.token(now, false)).isEqualTo(word);
        assertThat(Placement.token(now, true)).isEqualTo("auto");
        assertThat(Placement.rearShown(now)).isEqualTo(rear);
        assertThat(Placement.of(word).token).isEqualTo(word);
        assertThat(Placement.of("auto")).isEqualTo(Placement.AUTO);
    }

    @Test
    public void whatWasNotReadIsShownAsNothing() {
        assertThat(Placement.token(null, false)).isNull();
        assertThat(Placement.token(0, null)).isNull();
        assertThat(Placement.token(7, false)).isNull();
        assertThat(Placement.rearShown(null)).isNull();
        assertThat(Placement.rearShown(-1)).isNull();
        assertThat(Placement.of("rear")).isNull();
        assertThat(Placement.of(null)).isNull();
    }

    @Test
    public void autoSendsTheFlipAloneAndOnlyOnce() {
        Placement.Move on = Placement.AUTO.from(2, false);
        assertThat(on.autoFlip).isTrue();
        assertThat(on.putMode).isEqualTo(Placement.STAYS);
        assertThat(on.flips()).isTrue();
        assertThat(Placement.AUTO.from(2, true).nothing()).isTrue();
        assertThrows(IllegalStateException.class, () -> Placement.AUTO.putMode(0));
    }

    @Test
    public void theSamePutModeOnlyEndsTheAutoFlip() {
        Placement.Move end = Placement.DESK.from(2, true);
        assertThat(end.autoFlip).isFalse();
        assertThat(end.putMode).isEqualTo(Placement.STAYS);
        assertThat(end.flips()).isFalse();                             // nothing to ask
        assertThat(Placement.CEILING.from(3, false).nothing()).isTrue();
    }

    @Test
    public void anotherPutModeEndsTheAutoFlipToo() {
        Placement.Move up = Placement.CEILING.from(0, false);
        assertThat(up.putMode).isEqualTo(1);
        assertThat(up.autoFlip).isFalse();
        assertThat(up.flips()).isTrue();
        assertThat(up.toCeiling()).isTrue();
        assertThat(up.nothing()).isFalse();
        assertThat(Placement.DESK.from(1, true).toCeiling()).isFalse();
        assertThat(Placement.CEILING.from(1, true).toCeiling()).isFalse();   // it already hangs there
    }

    @Test
    public void theRearSwitchIsNeverAMoveToTheCeiling() {
        for (int now = 0; now <= 3; now++) assertThat(Placement.rear(now, true, true).toCeiling()).isFalse();
        assertThat(Placement.rear(1, true, false).autoFlip).isNull();
        assertThat(Placement.rear(1, true, true).autoFlip).isFalse();
        assertThat(Placement.rear(2, true, true).nothing()).isTrue();
    }

    /** A report of a user is read by these words. */
    @Test
    public void theLogSaysWhatWasSent() {
        assertThat(Placement.CEILING.from(0, true).toString()).isEqualTo("put mode 0 -> 1, auto flip off");
        assertThat(Placement.AUTO.from(2, false).toString()).isEqualTo("put mode 2, auto flip on");
        assertThat(Placement.rear(1, true, false).toString()).isEqualTo("put mode 1 -> 3");
    }
}
