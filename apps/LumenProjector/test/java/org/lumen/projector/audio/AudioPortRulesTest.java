// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** How often a projector without an audio policy is asked, and when Lumen OS Live says that there is no sound. */
public final class AudioPortRulesTest {
    @Test
    void theProbesGetRarerUpToFiveMinutes() {
        assertThat(AudioPortRules.backoffMs(0)).isEqualTo(2_000);
        assertThat(AudioPortRules.backoffMs(-3)).isEqualTo(2_000);
        assertThat(AudioPortRules.backoffMs(3)).isEqualTo(16_000);
        assertThat(AudioPortRules.backoffMs(8)).isEqualTo(300_000);
        assertThat(AudioPortRules.backoffMs(1_000)).isEqualTo(300_000);
    }

    @Test
    void thePolicyAnswersOnceTheSpeakerIsListed() {
        assertThat(AudioPortRules.policyUp(0)).isFalse();
        assertThat(AudioPortRules.policyUp(1)).isTrue();
    }

    @Test
    void theNoticeIsForLumenOsLiveWithoutTheSoundFilesOfTheProjector() {
        assertThat(AudioPortRules.trialNoSound("1", "missing", false)).isTrue();
        assertThat(AudioPortRules.trialNoSound("1", "", false)).isTrue();
        assertThat(AudioPortRules.trialNoSound("1", "ok", false)).isFalse();
        assertThat(AudioPortRules.trialNoSound("1", "missing", true)).isFalse();
        assertThat(AudioPortRules.trialNoSound("", "missing", false)).isFalse();
        assertThat(AudioPortRules.trialNoSound("0", "missing", false)).isFalse();
    }
}
