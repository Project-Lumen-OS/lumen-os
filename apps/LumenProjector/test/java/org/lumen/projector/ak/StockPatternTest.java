// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

final class StockPatternTest {
    @Test void theFeatureListOfTheUnitNamesThePattern() {
        assertWithMessage("feature keys")
                .that(StockPattern.KEY_ADAPTIVE + "|" + StockPattern.KEY_IMAGE)
                .isEqualTo("support_Adaptived_AK|obstacle_ak_image_type");
        assertWithMessage("RS 20 (5, no type): the board, ak4_bg").that(StockPattern.board("5", null)).isTrue();
        assertWithMessage("type 0: the board, ak4_bg").that(StockPattern.board("5", "0")).isTrue();
        assertWithMessage("adaptive 4: the board").that(StockPattern.board("4", null)).isTrue();
        assertWithMessage("Z9X G0082 (5, 1): the lattice, ak4_30w").that(StockPattern.board("5", "1")).isFalse();
        assertWithMessage("Z9X HB G0130 (5, 2): the lattice, ak4_30w_one_key is not measured").that(StockPattern.board("5", "2")).isFalse();
        assertWithMessage("adaptive 3: no supportAk4, the lattice").that(StockPattern.board("3", null)).isFalse();
        assertWithMessage("no feature list: the lattice (stock default 3)").that(StockPattern.board(null, null)).isFalse();
        assertWithMessage("adaptive 0: the lattice").that(StockPattern.board("0", "0")).isFalse();
        assertWithMessage("values are trimmed").that(StockPattern.board(" 5 ", " 1 ")).isFalse();
    }
}
