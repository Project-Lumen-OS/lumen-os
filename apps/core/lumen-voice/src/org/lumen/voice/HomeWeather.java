// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.util.Locale;

/** The weather that Lumen Home shows in its corner (apps/home WeatherDoor), in words. */
final class HomeWeather {
    static final String AUTHORITY = "org.lumen.home.weather", NOW = "now", LINE = "line";

    private HomeWeather() {}

    /** "12°, cloudy"; null: Home has none, or the user has turned it off there. It may ask the network, so never on the main thread. */
    static String now(Context c, Locale language) {
        try {
            Bundle b = c.getContentResolver().call(AUTHORITY, NOW, language.toLanguageTag(), null);
            return b == null ? null : b.getString(LINE);
        } catch (RuntimeException e) {                                 // an older Home without it
            Log.i("LumenAssistant", "weather: " + e);
            return null;
        }
    }
}
