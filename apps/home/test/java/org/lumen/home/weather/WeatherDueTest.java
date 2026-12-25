// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * WeatherDue: the minute tick of a Home that stays on screen asks for a new reading once the
 * stored forecast is 30 min old, after a night of sleep at once, never twice within the half hour. The RS30 report
 * (beta14): after a wake the corner kept the old reading until the weather switch went off and on.
 */
public final class WeatherDueTest {
    @Test
    void everyHalfHour() {
        long t = 1_796_800_000_000L, min = 60_000L;
        assertWithMessage("the forecast max age is 30 min").that(WeatherDue.FC_MAX_AGE == 30 * min).isTrue();
        assertWithMessage("no stored forecast: due").that(WeatherDue.tick(0, t)).isTrue();
        assertWithMessage("a forecast of this minute: not due").that(WeatherDue.tick(t, t)).isFalse();
        assertWithMessage("29 min old: not due").that(WeatherDue.tick(t, t + 29 * min)).isFalse();
        assertWithMessage("30 min old: due").that(WeatherDue.tick(t, t + 30 * min)).isTrue();
        assertWithMessage("after a night of sleep (9 h): due at the first tick").that(WeatherDue.tick(t, t + 9 * 60 * min)).isTrue();
        assertWithMessage("a forecast from the future (clock moved back): due").that(WeatherDue.tick(t, t - min)).isTrue();
    }
}
