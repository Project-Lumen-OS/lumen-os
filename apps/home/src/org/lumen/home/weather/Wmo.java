// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

import org.lumen.home.R;

/** WMO weather code to our two-tone icons (day and night variants) and condition words. */
public final class Wmo {
    /** The codes {@code from} to {@code to} and how Home shows them; a code of none of them is cloudy. */
    private enum Group {
        CLEAR(0, 0, R.drawable.wx_clear_day, R.drawable.wx_clear_night, R.string.wx_clear),
        PARTLY(1, 2, R.drawable.wx_partly_day, R.drawable.wx_partly_night, R.string.wx_partly),
        CLOUDY(3, 3, R.drawable.wx_cloudy, R.drawable.wx_cloudy, R.string.wx_cloudy),
        FOG(45, 48, R.drawable.wx_fog, R.drawable.wx_fog, R.string.wx_fog),
        DRIZZLE(51, 57, R.drawable.wx_drizzle, R.drawable.wx_drizzle, R.string.wx_drizzle),
        RAIN(61, 67, R.drawable.wx_rain, R.drawable.wx_rain, R.string.wx_rain),
        SNOW(71, 77, R.drawable.wx_snow, R.drawable.wx_snow, R.string.wx_snow),
        SHOWERS(80, 82, R.drawable.wx_showers, R.drawable.wx_rain, R.string.wx_showers),
        SNOW_SHOWERS(85, 86, R.drawable.wx_snow, R.drawable.wx_snow, R.string.wx_snow),
        THUNDER(95, 99, R.drawable.wx_thunder, R.drawable.wx_thunder, R.string.wx_thunder);

        final int from, to, day, night, words;

        Group(int from, int to, int day, int night, int words) {
            this.from = from;
            this.to = to;
            this.day = day;
            this.night = night;
            this.words = words;
        }

        static Group of(int code) {
            for (Group g : values()) if (code >= g.from && code <= g.to) return g;
            return CLOUDY;
        }
    }

    private Wmo() {}

    public static int icon(int code, boolean day) {
        Group g = Group.of(code);
        return day ? g.day : g.night;
    }

    /** Short condition for the calm Home's weather line ("cloudy"), same groups as the icons. */
    public static int label(int code) { return Group.of(code).words; }
}
