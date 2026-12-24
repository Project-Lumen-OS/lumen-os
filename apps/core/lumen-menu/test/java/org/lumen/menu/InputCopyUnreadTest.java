// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** InputCopy with a picture mode the device did not answer: no entry of its own, and nothing to copy into Game. */
public final class InputCopyUnreadTest {
    private static MenuState state(String mode) {
        return MenuState.builder().put(FeatureId.PICTURE_MODE, mode).put(FeatureId.GAME_MODE, "off").format(HdrFormat.SDR).build();
    }

    @Test
    public void aModeThatWasNotReadIsCopiedNowhere() {
        assertThat(InputCopy.key(state(null))).isNull();
        assertThat(InputCopy.canGame(state(null))).isFalse();
        assertThat(InputCopy.key(state("standard"))).isEqualTo("standard|SDR");
        assertThat(InputCopy.canGame(state("standard"))).isTrue();
    }
}
