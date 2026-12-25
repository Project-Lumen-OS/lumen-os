// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.projector.audio.EqWrite.Reason;

/** What the equalizer sends for a flat curve and for one that is not, and for whom. */
public final class EqWriteTest {
    @Test
    void aFlatCurveCostsNoCallThatStockDoesNotMake() {
        for (Reason why : new Reason[] {Reason.AGAIN, Reason.VENDOR_CALL}) {
            assertThat(EqWrite.of(why, true, false, false)).isEqualTo(EqWrite.NOTHING);
            assertThat(EqWrite.of(why, true, true, false)).isEqualTo(EqWrite.OFF);
        }
        assertThat(EqWrite.of(Reason.USER, true, false, false)).isEqualTo(EqWrite.OFF);
    }

    @Test
    void aCurveIsWrittenTwiceInARowOnlyWhenSomebodyChangedSomething() {
        assertThat(EqWrite.of(Reason.AGAIN, false, true, true)).isEqualTo(EqWrite.NOTHING);
        assertThat(EqWrite.of(Reason.AGAIN, false, true, false)).isEqualTo(EqWrite.CURVE);
        assertThat(EqWrite.of(Reason.AGAIN, false, false, true)).isEqualTo(EqWrite.CURVE);
        assertThat(EqWrite.of(Reason.VENDOR_CALL, false, true, true)).isEqualTo(EqWrite.CURVE);
        assertThat(EqWrite.of(Reason.USER, false, true, true)).isEqualTo(EqWrite.CURVE);
    }
}
