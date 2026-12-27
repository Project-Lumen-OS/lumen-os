// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.qr;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** What Lumen asks of the library: the code grows with the text, up to version 10, and a longer text is refused. */
final class QrCodesTest {
    private static String text(int n) { return "https://lumen-os.net/" + "a".repeat(n - 21); }

    @Test void theVersionGrowsWithTheText() {
        assertThat(QrCodes.of("G0082").version).isEqualTo(1);
        assertThat(QrCodes.of("G0082").size).isEqualTo(21);
        assertThat(QrCodes.of(text(120)).version).isEqualTo(7);
        assertThat(QrCodes.of(text(213)).version).isEqualTo(10);
    }

    @Test void aTextThatDoesNotFitVersion10IsRefused() {
        assertThrows(IllegalArgumentException.class, () -> QrCodes.of(text(214)));
    }

    /** A letter of Russian is two bytes. */
    @Test void theBytesOfTheTextCount() {
        assertThat(QrCodes.of("Прошивка").version).isEqualTo(QrCodes.of("a".repeat(16)).version);
    }
}
