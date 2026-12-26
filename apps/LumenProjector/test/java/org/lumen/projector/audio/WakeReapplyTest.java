// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** After a wake a setting of the built-in speaker is written once, as stock restores once, and a second time only after a refusal. */
public final class WakeReapplyTest {
    @Test
    void oneTimerWithoutAWatchAndNoneWithIt() {
        assertThat(WakeReapply.screenOn(false)).hasLength(1);
        assertThat(WakeReapply.screenOn(true)).isEmpty();
    }

    @Test
    void onlyTheFirstRefusalIsAnswered() {
        assertThat(WakeReapply.retry(WakeReapply.REFUSED, 0)).isTrue();
        assertThat(WakeReapply.retry(WakeReapply.REFUSED, 1)).isFalse();
        assertThat(WakeReapply.retry(WakeReapply.WRITTEN, 0)).isFalse();
        assertThat(WakeReapply.retry(WakeReapply.NOTHING, 0)).isFalse();
    }
}
