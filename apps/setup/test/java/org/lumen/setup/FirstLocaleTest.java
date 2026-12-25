// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The language of the first screen on data that may have come from the stock, and the user's language once a step was shown. */
public final class FirstLocaleTest {
    private static final String IMAGE = "en-US";

    @Test
    public void theFirstScreenIsInTheLanguageOfTheImage() {
        for (String left : new String[] {"ru-RU", "zh-CN", "", null}) assertThat(FirstLocale.toApply(null, left, IMAGE)).isEqualTo(IMAGE);
        assertThat(FirstLocale.toApply("", "ru-RU", IMAGE)).isEqualTo(IMAGE);
        assertThat(FirstLocale.toApply(null, "de-DE", " en_US ")).isEqualTo(IMAGE);
    }

    @Test
    public void theSameLanguageIsNotAppliedAgain() {
        assertThat(FirstLocale.toApply(null, IMAGE, IMAGE)).isNull();
        assertThat(FirstLocale.toApply(null, "en_us", IMAGE)).isNull();
    }

    @Test
    public void behindTheFirstStepTheLanguageIsTheUsers() {
        assertThat(FirstLocale.toApply("remote", "ru-RU", IMAGE)).isNull();
        assertThat(FirstLocale.toApply("network", "zh-CN", IMAGE)).isNull();
    }

    @Test
    public void anImageWithoutALanguageChangesNothing() {
        assertThat(FirstLocale.toApply(null, "ru-RU", "")).isNull();
        assertThat(FirstLocale.toApply(null, "ru-RU", null)).isNull();
    }
}
