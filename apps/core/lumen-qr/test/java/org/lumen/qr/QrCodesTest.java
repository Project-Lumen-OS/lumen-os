// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.qr;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import io.nayuki.qrcodegen.QrCode;

import org.junit.jupiter.api.Test;

/**
 * The version grows with the text, a text past version 10-M is refused, and the matrices of 58 texts are pinned by their SHA-256
 * (recorded from the encoder that Lumen Setup had before, which drew the same), so the guide, the update screen, About and the
 * setup keep drawing the same codes.
 */
final class QrCodesTest {
    private static final String MATRICES = "6aae24d94b43202163f1e62db07409a198d633bde4a654207a2cc0805776df50";

    private static String text(int n, int seed) {
        StringBuilder b = new StringBuilder("https://product-library.static.xgimi.com/firmware/release/");
        for (int i = 0; b.length() < n; i++) b.append((char) ('a' + (i * 7 + seed) % 26));
        return b.substring(0, n);
    }

    @Test void theVersionGrowsWithTheText() {
        assertThat(QrCodes.of("G0082").version).isEqualTo(1);
        assertThat(QrCodes.of("G0082").size).isEqualTo(21);
        assertThat(QrCodes.of(text(120, 1)).version).isEqualTo(7);
        assertThat(QrCodes.of(text(213, 2)).version).isEqualTo(10);
    }

    @Test void aTextThatDoesNotFitVersion10IsRefused() {
        assertThrows(IllegalArgumentException.class, () -> QrCodes.of(text(214, 3)));
    }

    @Test void theMatricesStay() throws Exception {
        List<String> texts = new ArrayList<>(List.of("", "https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/ru.md#stock",
                "https://product-library.static.xgimi.com/firmware/release/MTK9681/dapengend/MTK9681_LEO_6.15.62_20260325-154151/XGIMI_HORSEPOPULAR_XR03D.bin",
                "\u041f\u0440\u043e\u0448\u0438\u0432\u043a\u0430 XGIMI"));
        for (int n = 1; n <= 213; n += 4) texts.add(text(n, n));
        MessageDigest all = MessageDigest.getInstance("SHA-256");
        for (String t : texts) {
            QrCode q = QrCodes.of(t);
            all.update((byte) q.size);
            for (int y = 0; y < q.size; y++) for (int x = 0; x < q.size; x++) all.update((byte) (q.getModule(x, y) ? 1 : 0));
        }
        assertWithMessage(texts.size() + " texts").that(HexFormat.of().formatHex(all.digest())).isEqualTo(MATRICES);
    }
}
