// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.ui.SolarCalc;

/**
 * The astronomy of the live sky.
 * Moscow 55.75 N 37.62 E, UTC+3: solstice sunrise / sunset / highest sun within 3 min / 0.3 deg of the
 * reference values (SolarCalc's own result, within a minute of the published tables), the moon's phase
 * at known new / full / quarter moons, and the daily scene
 * rotation of SkyLook (deterministic, no two equal days in a row).
 */
public final class SolarCalcTest {
    private static final double LAT = 55.75, LON = 37.62;
    private static final long TZ_MS = 3 * 3_600_000L;

    @Test
    void solstices() {
        solstice(2025, 12, 21, 8 * 60 + 57, 15 * 60 + 58, 10.8);
        solstice(2025, 6, 21, 3 * 60 + 44, 21 * 60 + 18, 57.7);
        solstice(2026, 12, 21, 8 * 60 + 57, 15 * 60 + 58, 10.8);
        solstice(2026, 6, 21, 3 * 60 + 44, 21 * 60 + 18, 57.7);
    }

    private static void solstice(int y, int m, int d, double riseMin, double setMin, double maxEl) {
        long midnight = SolarCalc.daysFromCivil(y, m, d) * 86_400_000L - TZ_MS;
        double[] o = new double[4];
        SolarCalc.daylight(midnight, LAT, LON, o);
        String day = y + "-" + m + "-" + d;
        near(o[0], riseMin, 3, day + " sunrise " + hm(o[0]));
        near(o[1], setMin, 3, day + " sunset " + hm(o[1]));
        near(o[2], maxEl, 0.3, day + " max elevation " + String.format("%.2f", o[2]));
    }

    /** 21 Dec, 16:30 local: the sun is down (the sky must be dusk, not day). */
    @Test
    void winterAfternoonDark() {
        long t = SolarCalc.daysFromCivil(2025, 12, 21) * 86_400_000L - TZ_MS + 16 * 3_600_000L + 30 * 60_000L;
        double[] o = new double[2];
        SolarCalc.sun(t, LAT, LON, o);
        assertWithMessage("Dec 21 16:30 elevation " + o[0]).that(o[0] < -2 && o[0] > -8).isTrue();
        // azimuth at solar noon (12:27 local at 37.62 E) close to south
        long noon = SolarCalc.daysFromCivil(2025, 12, 21) * 86_400_000L - TZ_MS + 12 * 3_600_000L + 27 * 60_000L;
        SolarCalc.sun(noon, LAT, LON, o);
        near(o[1], 180, 3, "Dec 21 12:27 azimuth " + o[1]);
        // summer night stays light: around local midnight on 21 Jun the sun is only ~11 degrees down
        long mid = SolarCalc.daysFromCivil(2025, 6, 22) * 86_400_000L - TZ_MS + 30 * 60_000L;
        SolarCalc.sun(mid, LAT, LON, o);
        assertWithMessage("Jun 22 00:30 elevation " + o[0]).that(o[0] > -12 && o[0] < -8).isTrue();
    }

    @Test
    void moonPhases() {
        double[] o = new double[4];
        SolarCalc.moon(utc(2025, 10, 7, 3, 48), LAT, LON, o);
        assertWithMessage("full moon 2025-10-07 k=" + o[2]).that(o[2] > 0.985).isTrue();
        SolarCalc.moon(utc(2025, 10, 21, 12, 25), LAT, LON, o);
        assertWithMessage("new moon 2025-10-21 k=" + o[2]).that(o[2] < 0.015).isTrue();
        SolarCalc.moon(utc(2025, 10, 29, 16, 21), LAT, LON, o);
        near(o[2], 0.5, 0.05, "first quarter 2025-10-29 k=" + o[2]);
        assertWithMessage("first quarter is waxing").that(o[3] > 0).isTrue();
        SolarCalc.moon(utc(2025, 11, 12, 5, 28), LAT, LON, o);
        near(o[2], 0.5, 0.05, "last quarter 2025-11-12 k=" + o[2]);
        assertWithMessage("last quarter is waning").that(o[3] < 0).isTrue();
        // full moon of 7 Oct 2025 seen from Moscow: low in the western sky before dawn
        SolarCalc.moon(utc(2025, 10, 7, 3, 0), LAT, LON, o);
        assertWithMessage("full moon 06:00 local el=" + o[0] + " az=" + o[1]).that(o[0] > 0 && o[0] < 30 && o[1] > 200 && o[1] < 280).isTrue();
    }

    @Test
    void polar() {
        double[] o = new double[4];
        long midnight = SolarCalc.daysFromCivil(2025, 6, 21) * 86_400_000L - TZ_MS;
        SolarCalc.daylight(midnight, 70.0, 30.0, o);
        assertWithMessage("polar day at 70N: no rise/set").that(Double.isNaN(o[0]) && Double.isNaN(o[1]) && o[2] > 40).isTrue();
    }

    @Test
    void dailyScene() {
        int n = SkyLook.SCENE_COUNT;
        int[] seen = new int[n];
        int prev = -1;
        boolean repeats = false;
        long d0 = SolarCalc.daysFromCivil(2026, 1, 1);
        for (long d = d0; d < d0 + 730; d++) {
            int s = SkyLook.autoScene(d);
            assertWithMessage("auto scene in range").that(s >= 0 && s < n).isTrue();
            if (s == prev) repeats = true;
            if (SkyLook.autoScene(d) != s) repeats = true;
            seen[s]++;
            prev = s;
        }
        assertWithMessage("auto scene: deterministic, never the same two days in a row").that(repeats).isFalse();
        for (int i = 0; i < n; i++) assertWithMessage("auto scene " + i + " used " + seen[i] + " days of 730").that(seen[i] > 100).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private static long utc(int y, int m, int d, int hh, int mm) {
        return SolarCalc.daysFromCivil(y, m, d) * 86_400_000L + hh * 3_600_000L + mm * 60_000L;
    }

    private static String hm(double min) {
        if (Double.isNaN(min)) return "--:--";
        int t = (int) Math.round(min);
        return String.format("%02d:%02d", t / 60, t % 60);
    }

    /**
     * Overcast (WMO 3): a bright grey day, no sun disc, no moon, no stars; dark at night. Mid-October
     * early afternoon at SkyView's default place (a thin moon is up, as in the screensaver report).
     */
    @Test
    void overcast() {
        long noon = java.time.ZonedDateTime.of(2026, 10, 13, 11, 13, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
        SkyLook d = new SkyLook();
        d.compute(noon, TZ_MS, LAT, LON, SkyLook.MOUNTAINS, SkyLook.OVERCAST);
        assertWithMessage("overcast day: no sun disc, no moon, no stars").that(!d.sunShow && !d.moonShow && d.starA == 0f).isTrue();
        assertWithMessage("overcast day: a light sky (top " + lum(d.skyTop) + ")").that(lum(d.skyTop) > 0.45 && lum(d.skyLow) > 0.45).isTrue();
        assertWithMessage("overcast day: grey, not blue (saturation " + sat(d.skyTop) + ")").that(sat(d.skyTop) < 0.2).isTrue();
        SkyLook c = new SkyLook();
        c.compute(noon, TZ_MS, LAT, LON, SkyLook.MOUNTAINS, SkyLook.CLOUDS);
        assertWithMessage("partly cloudy day: the sun shows").that(c.sunShow).isTrue();
        SkyLook n = new SkyLook();
        n.compute(noon + 12 * 3600_000L, TZ_MS, LAT, LON, SkyLook.MOUNTAINS, SkyLook.OVERCAST);
        assertWithMessage("overcast night: dark (top " + lum(n.skyTop) + ")").that(n.el < -12 && lum(n.skyTop) < 0.1).isTrue();
    }

    private static double lum(int c) {
        return (0.2126 * ((c >> 16) & 0xFF) + 0.7152 * ((c >> 8) & 0xFF) + 0.0722 * (c & 0xFF)) / 255.0;
    }

    private static double sat(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        return mx == 0 ? 0 : (mx - mn) / (double) mx;
    }

    private static void near(double got, double want, double tol, String what) {
        assertWithMessage(what + " (want " + want + " +- " + tol + ")").that(Math.abs(got - want) <= tol).isTrue();
    }
}
