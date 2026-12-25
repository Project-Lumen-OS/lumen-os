// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** What the Sound page says for the answers of the vendor: 26, the sound process, and 43, the old DTS switch. */
public final class SoundStateTest {
    private static final int HARMAN = 2, DTS = 5, SPEAKER = 0, ARC = 2;

    @Test
    void theRowShowsWhatIsStoredAsStockDoes() {
        assertThat(SoundState.enhancementRow(DTS, false)).isEqualTo(SoundState.ROW_DTS);
        assertThat(SoundState.enhancementRow(HARMAN, false)).isEqualTo(SoundState.ROW_HARMAN);
        assertThat(SoundState.enhancementRow(DTS, true)).isEqualTo(-1);
        assertThat(SoundState.enhancementRow(HARMAN, true)).isEqualTo(-1);
        assertThat(SoundState.enhancementRow(0, false)).isEqualTo(-1);
        assertThat(SoundState.enhancementRow(null, false)).isEqualTo(-1);
        assertThat(SoundState.enhancementRow(DTS, null)).isEqualTo(-1);
    }

    /** A user chose DTS while the output was never reported: the row said Harman Kardon, and choosing it changed nothing. */
    @Test
    void whatIsNotStoredCanAlwaysBeChosen() {
        for (Integer process : new Integer[] {null, 0, 1, HARMAN, 3, DTS, 100}) {
            for (Boolean dts43 : new Boolean[] {null, true, false}) {
                for (int row : new int[] {SoundState.ROW_HARMAN, SoundState.ROW_DTS}) {
                    assertWithMessage(process + " " + dts43 + " " + row).that(SoundState.canChoose(process, dts43, row))
                            .isEqualTo(row != SoundState.enhancementRow(process, dts43));
                }
            }
        }
    }

    @Test
    void aHintSaysWhyDtsIsNotHeard() {
        assertThat(SoundState.hint(DTS, false, false, -1, SPEAKER)).isEqualTo(SoundState.HINT_NOT_READY);
        assertThat(SoundState.hint(DTS, false, true, ARC, SPEAKER)).isEqualTo(SoundState.HINT_SPEAKER_ONLY);
        assertThat(SoundState.hint(DTS, false, true, SPEAKER, SPEAKER)).isEqualTo(SoundState.HINT_NONE);
        assertThat(SoundState.hint(HARMAN, false, false, -1, SPEAKER)).isEqualTo(SoundState.HINT_NONE);
        assertThat(SoundState.hint(0, false, true, SPEAKER, SPEAKER)).isEqualTo(SoundState.HINT_UNKNOWN);
        assertThat(SoundState.hint(DTS, true, true, SPEAKER, SPEAKER)).isEqualTo(SoundState.HINT_UNKNOWN);
        assertThat(SoundState.hint(null, false, true, SPEAKER, SPEAKER)).isEqualTo(SoundState.HINT_NONE);
    }

    @Test
    void theEqualizerWorksInTheHarmanProcessOnly() {
        assertThat(SoundState.eqUsable(HARMAN, false)).isTrue();
        assertThat(SoundState.eqUsable(HARMAN, true)).isFalse();
        assertThat(SoundState.eqUsable(DTS, false)).isFalse();
        assertThat(SoundState.eqUsable(null, false)).isFalse();
        assertThat(SoundState.eqUsable(HARMAN, null)).isFalse();
        assertThat(SoundState.dtsStored(DTS, false)).isTrue();
        assertThat(SoundState.dtsStored(DTS, true)).isFalse();
        assertThat(SoundState.dtsStored(HARMAN, false)).isFalse();
    }

    @Test
    void aReadBackLeavesAloneWhatTheUserIsChanging() {
        assertThat(SoundState.eqKeepRows(3, 3, false, true)).isTrue();
        assertThat(SoundState.eqKeepRows(3, 3, true, false)).isTrue();
        assertThat(SoundState.eqKeepRows(3, 3, false, false)).isFalse();
        assertThat(SoundState.eqKeepRows(1, 3, true, true)).isFalse();
    }
}
