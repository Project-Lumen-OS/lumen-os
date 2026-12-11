// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

/**
 * WeatherDue (test/weather/run.sh): the minute tick of a Home that stays on screen asks for a new reading once the
 * stored forecast is 30 min old, after a night of sleep at once, never twice within the half hour. The RS30 report
 * (beta14): after a wake the corner kept the old reading until the weather switch went off and on.
 */
public final class WeatherDueTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        long t = 1_796_800_000_000L, min = 60_000L;
        check(WeatherDue.FC_MAX_AGE == 30 * min, "the forecast max age is 30 min");
        check(WeatherDue.tick(0, t), "no stored forecast: due");
        check(!WeatherDue.tick(t, t), "a forecast of this minute: not due");
        check(!WeatherDue.tick(t, t + 29 * min), "29 min old: not due");
        check(WeatherDue.tick(t, t + 30 * min), "30 min old: due");
        check(WeatherDue.tick(t, t + 9 * 60 * min), "after a night of sleep (9 h): due at the first tick");
        check(WeatherDue.tick(t, t - min), "a forecast from the future (clock moved back): due");
        System.out.println("WeatherDueTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
