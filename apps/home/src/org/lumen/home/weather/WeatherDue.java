// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

/**
 * When Lumen Home asks for a new weather reading by itself, with no user action: besides its start and a new network,
 * the clock's minute tick while Home is shown, and a wake. A unit that sleeps and wakes with Home on screen got no
 * start and no new network, so the corner kept the reading of the evening until the weather switch was turned off and
 * on (RS30 report, beta14). Plain Java.
 */
public final class WeatherDue {
    private WeatherDue() {}

    /** A stored forecast is used this long before a new one is fetched. */
    public static final long FC_MAX_AGE = 30 * 60_000L;

    /**
     * The minute tick: older than {@link #FC_MAX_AGE} or from the future (the clock moved back) = due; none stored
     * (time 0) is always older.
     */
    public static boolean tick(long forecastTime, long now) {
        return now < forecastTime || now - forecastTime >= FC_MAX_AGE;
    }
}
