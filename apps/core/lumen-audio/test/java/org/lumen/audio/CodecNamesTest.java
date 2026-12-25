// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The names of audio formats are what the cards and the diagnostic app show: a rename here is a visible change. */
final class CodecNamesTest {
    @Test
    void namesOnTheScreen() {
        assertThat(List.of(CodecNames.PCM, CodecNames.DOLBY_DIGITAL, CodecNames.DOLBY_DIGITAL_PLUS, CodecNames.DOLBY_TRUEHD, CodecNames.DTS, CodecNames.DTS_HD))
                .containsExactly("PCM", "Dolby Digital", "Dolby Digital Plus", "Dolby TrueHD", "DTS", "DTS-HD").inOrder();
        assertThat(CodecNames.DOLBY_TRUEHD + CodecNames.ATMOS).isEqualTo("Dolby TrueHD + Atmos");
    }
}
