// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** Bytes and texts as Android writes them into a parcel: a length, then the content in 32-bit words, the first byte lowest, zeros behind it. */
public final class ParcelWordsTest {
    @Test
    void bytesFillWholeWords() {
        byte[] five = {1, 2, 3, (byte) 200, 5};
        int[] words = ParcelWords.byteArray(five);
        assertThat(words).isEqualTo(new int[] {5, 0xc8030201, 5});
        for (int n = 0; n <= 9; n++) {
            byte[] b = Arrays.copyOf(new byte[] {-1, 2, 3, 4, 5, 6, 7, 8, 9}, n);
            assertThat(ParcelWords.byteArray(b)).hasLength(ParcelWords.byteArrayWords(n));
            assertThat(ParcelWords.bytes(ParcelWords.byteArray(b), 0)).isEqualTo(b);
        }
        assertThat(ParcelWords.byteArray(null)).isEqualTo(new int[] {-1});
        assertWithMessage("behind another word").that(ParcelWords.bytes(new int[] {9, 1, 0x7f}, 1)).isEqualTo(new byte[] {0x7f});
    }

    @Test
    void whatIsCutOrMissingIsNoArray() {
        for (int[] w : new int[][] {null, {}, {5, 1}, {-1}}) assertThat(ParcelWords.bytes(w, 0)).isNull();
        assertThat(ParcelWords.bytes(new int[] {1, 1}, -1)).isNull();
        assertThat(ParcelWords.bytes(new int[] {1, 1}, 2)).isNull();
    }

    @Test
    void aTextHasAZeroAtItsEnd() {
        assertThat(ParcelWords.string16("ab")).isEqualTo(new int[] {2, 0x00620061, 0});
        assertThat(ParcelWords.string16("abc")).isEqualTo(new int[] {3, 0x00620061, 0x63});
        assertThat(ParcelWords.string16("")).isEqualTo(new int[] {0, 0});
        assertThat(ParcelWords.string16(null)).isEqualTo(new int[] {-1});
    }

    @Test
    void partsStandBehindEachOther() {
        assertThat(ParcelWords.concat(new int[] {1}, new int[0], new int[] {2, 3})).isEqualTo(new int[] {1, 2, 3});
        assertThat(ParcelWords.concat()).isEmpty();
    }
}
