// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Random;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The curves of the equalizer of the Z9X and the RS 20 line in numbers: what goes out for each preset, and what a user may draw. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PeqProfileTest {
    private static final PeqProfile EQ = HidlPeq.PROFILE;

    @Test
    public void thePresetsGoOutWithRoomAboveThem() {
        assertThat(EQ.sent(EQ.preset(PeqProfile.BASS))).isEqualTo(new int[] {0, 25, -5, -20, -20, -20, -15});
        assertThat(EQ.sent(EQ.preset(PeqProfile.VOICE))).isEqualTo(new int[] {-25, -25, -10, 10, 25, 10, -5});
        assertThat(EQ.sent(EQ.preset(PeqProfile.NIGHT))).isEqualTo(new int[] {-40, -30, -10, 0, 15, 10, 0});
    }

    @Test
    public void sevenBandsAtTheirTopAreTooMuchTogether() {
        int[] all = EQ.highest();
        assertThat(EQ.allowed(all)).isFalse();
        assertThat(EQ.allowed(new int[] {0, 0, 0, 12, 0, 0, 0})).isTrue();
        assertThat(EQ.allowed(new int[] {0, 0, 0, 12, 2, 0, 0})).isFalse();
        for (int p = PeqProfile.FLAT; p < EQ.custom(); p++) assertThat(EQ.allowed(EQ.preset(p))).isTrue();
    }

    /** What the vendor takes (GmpfBase): -12 to +6 dB, and never more lift than the preamp leaves. */
    @Test
    public void whateverTheUserDrawsTheVendorCanTake() {
        Random r = new Random(1);
        for (int n = 0; n < 500; n++) {
            int[] c = new int[EQ.bands()];
            for (int b = 0; b < c.length; b++) c[b] = r.nextInt(80) - 40;
            for (int gain : EQ.sent(EQ.within(c))) assertThat(gain).isIn(com.google.common.collect.Range.closed(-120, 60));
        }
    }

    @Test
    public void aBrokenStoreStaysWithinTheBands() {
        assertThat(EQ.within(new int[] {99, -99, 3})).isEqualTo(new int[] {6, -12, 3, 0, 0, 0, 0});
        assertThat(EQ.within(new int[] {1, 1, 1, 1, 1, 1, 1, 1, 1})).hasLength(EQ.bands());
    }

    @Test
    public void aCurveThatEqualsAPresetIsThatPreset() {
        for (int i = PeqProfile.FLAT; i < EQ.custom(); i++) assertWithMessage("preset " + i).that(EQ.match(EQ.preset(i))).isEqualTo(i);
        assertThat(EQ.match(new int[] {1, 0, 0, 0, 0, 0, 0})).isEqualTo(EQ.custom());
        assertThat(PeqProfile.flat(EQ.preset(PeqProfile.FLAT))).isTrue();
    }

    @Test
    public void everySoundModeWithASoundOfItsOwnHasACurve() {
        assertThat(EQ.hasMode(20)).isFalse();                 // Standard has no amplifier table
        for (int mode : new int[] {1, 2, 3, 4, 12}) assertThat(EQ.hasMode(mode)).isTrue();
    }

    @Test
    public void peopleReadGainsAndBands() {
        assertThat(PeqProfile.label(3)).isEqualTo("+1.5");
        assertThat(PeqProfile.label(-1)).isEqualTo("−0.5");
        assertThat(PeqProfile.label(-4)).isEqualTo("−2");
        assertThat(PeqProfile.label(0)).isEqualTo("0");
        StringBuilder bands = new StringBuilder();
        for (int b = 0; b < EQ.bands(); b++) bands.append(EQ.bandLabel(b)).append(' ');
        assertThat(bands.toString()).isEqualTo("60 150 400 1k 2.4k 6k 15k ");
    }
}
