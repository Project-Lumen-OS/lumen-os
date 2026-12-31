// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/** Released: which day is shown at all, how long a version is a new one, and when the year is said. */
public final class ReleasedTest {
    private static final ZoneId UTC = ZoneId.of("UTC");

    private static long at(String time) { return Instant.parse(time).toEpochMilli(); }

    private static Released on(String time, String now) { return Released.of(at(time), at(now), UTC); }

    @Test
    public void aVersionIsNewForTwoWeeks() {
        assertThat(on("2026-12-17T12:00:01Z", "2026-12-31T12:00:00Z").recent()).isTrue();
        assertThat(on("2026-12-17T12:00:00Z", "2026-12-31T12:00:00Z").recent()).isFalse();
        assertThat(on("2026-12-31T12:00:00Z", "2026-12-31T12:00:00Z")).isEqualTo(new Released(at("2026-12-31T12:00:00Z"), true, false));
    }

    @Test
    public void theYearIsSaidWhenItIsAnotherOne() {
        assertThat(on("2026-02-01T00:00:00Z", "2026-12-31T23:59:59Z").withYear()).isFalse();
        assertThat(on("2026-02-01T00:00:00Z", "2027-01-01T00:00:00Z").withYear()).isTrue();
        // in the first days of a year the last weeks need none
        assertThat(on("2026-12-31T12:00:00Z", "2027-01-14T11:59:59Z").withYear()).isFalse();
        assertThat(on("2026-12-31T12:00:00Z", "2027-01-14T12:00:00Z").withYear()).isTrue();
        // it is the year where the projector stands
        assertThat(Released.of(at("2026-12-31T22:00:00Z"), at("2027-02-01T00:00:00Z"), ZoneId.of("Europe/Moscow")).withYear()).isFalse();
    }

    /** Nobody has said it, the server has no time for the file, or one of the clocks is wrong. */
    @Test
    public void aDayThatCannotBeTrueIsNone() {
        String now = "2026-12-31T12:00:00Z";
        assertThat(Released.of(0, at(now), UTC)).isNull();
        assertThat(on("2025-12-31T23:59:59Z", now)).isNull();
        assertThat(on("2026-01-01T00:00:00Z", now)).isNotNull();
        assertThat(on("2027-01-01T12:00:00Z", now)).isNotNull();
        assertThat(on("2027-01-01T12:00:01Z", now)).isNull();
    }
}
