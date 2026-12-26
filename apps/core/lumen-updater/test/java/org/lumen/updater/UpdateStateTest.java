// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/** The words that Lumen Home and the projector app compare. They are the same in every language, also in Turkish, where a small I has no dot. */
public final class UpdateStateTest {
    @Test
    public void theWordsOfTheStates() {
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr"));
        try {
            assertThat(Arrays.stream(UpdateState.values()).map(UpdateState::word))
                    .containsExactly("idle", "checking", "available", "downloading", "paused", "downloaded", "installing", "ready", "error").inOrder();
        } finally {
            Locale.setDefault(before);
        }
    }
}
