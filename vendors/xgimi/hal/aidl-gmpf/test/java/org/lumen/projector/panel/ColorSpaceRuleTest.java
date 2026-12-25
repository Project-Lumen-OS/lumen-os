// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** When the Z9X HB takes a colour space, and when it says that HDR does not let it. */
public final class ColorSpaceRuleTest {
    @Test
    void onlyTheAiPictureModesHaveNone() {
        for (int mode = 0; mode <= 40; mode++) assertWithMessage("picture mode " + mode).that(ColorSpaceRule.aiMode(mode)).isEqualTo(mode >= 10 && mode <= 17);
        assertThat(ColorSpaceRule.aiMode(null)).isFalse();
    }

    @Test
    void theNoteIsForAnotherValueUnderHdr() {
        assertThat(ColorSpaceRule.hdrRefused(true, 1, 4)).isTrue();
        assertThat(ColorSpaceRule.hdrRefused(true, 1, 1)).isFalse();
        assertThat(ColorSpaceRule.hdrRefused(false, 1, 4)).isFalse();
        assertThat(ColorSpaceRule.hdrRefused(true, 1, null)).isFalse();
    }
}
